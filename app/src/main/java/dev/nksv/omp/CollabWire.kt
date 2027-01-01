package dev.nksv.omp

import org.json.JSONObject
import java.net.URI
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Wire v3. Only the public room id is sent to the relay in the HTTP upgrade.
// Deliberately not a data class: generated toString/copy would expose the capability.
internal class CollabLink private constructor(val endpoint:String,secret:ByteArray){
 private val key=SecretKeySpec(secret,0,32,"AES")
 private val token=if(secret.size==48)Base64.getUrlEncoder().withoutPadding()
  .encodeToString(secret.copyOfRange(32,48)) else null
 val writable get()=token!=null
 fun hello()=json("t" to "hello","proto" to 3,"name" to "Bivak","writeToken" to token)

 fun seal(frame:JSONObject):ByteArray{
  val cipher=Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(Cipher.ENCRYPT_MODE,key)
  check(cipher.iv.size==12)
  // Guests always address the host (peer 0). The relay rewrites the prefix.
  return ByteArray(4)+cipher.iv+cipher.doFinal(frame.toString().toByteArray())
 }
 fun open(bytes:ByteArray):JSONObject{
  require(bytes.size in 32..MaxFrame)
  val cipher=Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,4,12))
  return JSONObject(String(cipher.doFinal(bytes,16,bytes.size-16),Charsets.UTF_8))
 }
 companion object{
  const val MaxFrame=8*1024*1024
  private val compact=Regex("""([A-Za-z0-9_-]{10,64})[.#]([A-Za-z0-9_-]{43}|[A-Za-z0-9_-]{64})""")
  fun parse(raw:String):CollabLink?{
   if(raw.length !in 54..4096)return null
   val text=raw.trim().replace("%23","#")
   return parse(text,0)
  }
  private fun parse(text:String,depth:Int):CollabLink?{
   if(depth>4||text.isBlank())return null
   val bare=compact.matchEntire(text)
   if(bare!=null)return create("my.omp.sh",bare)
   val address=if("://" in text)text else "wss://"+text
   val inner=address.substringAfter('#',"")
   // The web client can reside on a different host. A complete fragment
   // has precedence and the wrapper URL is never used for the connection.
   if(inner.isNotEmpty())parse(inner,depth+1)?.let{return it}
   val public=runCatching{URI(address.substringBefore('#'))}.getOrNull()?:return null
   if(public.scheme !in setOf("wss","https")||public.host==null||public.userInfo!=null||
     public.rawQuery!=null||public.port !in -1..65535||public.port==0)return null
   val path=public.rawPath.takeIf{it.startsWith("/r/")}?.drop(3)?:return null
   val match=compact.matchEntire(if(inner.isEmpty())path else "$path#$inner")?:return null
   return create(public.rawAuthority,match)
  }
  private fun create(authority:String,match:MatchResult):CollabLink?{
   val (room,encoded)=match.destructured
   val secret=runCatching{Base64.getUrlDecoder().decode(encoded)}.getOrNull()?:return null
   if(secret.size!=32&&secret.size!=48)return null
   return CollabLink("wss://$authority/r/$room?role=guest",secret)
  }
 }
}

internal data class RemoteAgent(val id:String,val name:String,val status:String,val detail:String,val transcript:Boolean)
private fun JSONObject.messageText():String{
 val blocks=optJSONArray("content")?:return optString("content").take(150000)
 return blocks.objects{if(it.optString("type")=="image")"▧" else it.optString("text")}
  .joinToString("\n").take(150000)
}

// Snapshot fragments and durable entries never mutate the published conversation.
// A stream is a temporary projection of the FULL assistant message in each update.
internal class CollabReplica(private val canWrite:Boolean){
 private val rows=LinkedHashMap<String,Line>()
 private val toolOwners=mutableMapOf<String,String>()
 private val early=mutableListOf<JSONObject>()
 private val tools=mutableMapOf<String,Step>()
 private var materialized:List<Line> = emptyList()
 private var changed=false
 private var partial:Line?=null
 private var expected=-1
 private var received=0
 private var header=""
 private var usage:ContextUsage?=null
 private val roster=linkedMapOf<String,RemoteAgent>()
 private val details=mutableMapOf<String,String>()
 private val dialogs=linkedMapOf<Int,JSONObject>()
 private var snapshotBytes=0L
 var live=false;private set
 var sessionId:String?=null;private set
 var running=false;private set
 var writable=false;private set
 var title="";private set
 var model="";private set
 var notice="";private set
 val agents get()=roster.values.map{it.copy(detail=details[it.id].orEmpty())}
 val pending get()=if(writable&&live)dialogs.values.firstOrNull() else null
 val progress get()=if(expected>0)"$received / $expected" else ""
 fun rows():List<Line>{
  if(changed){
   materialized=rows.values.toList()
   changed=false
  }
  val stream=partial
  val all=if(stream!=null)materialized+stream else materialized
  if(all.isEmpty())return all
  val last=all.last()
  if(last.who!="agent")return all
  if(tools.isEmpty()&&usage==last.usage)return all
  val projected=last.copy(usage=usage,steps=last.steps.map{tools[it.id]?:it})
  return all.dropLast(1)+projected
 }
 fun apply(f:JSONObject,bytes:Int=0){
  val type=f.optString("t")
  if(type=="welcome"){
   require(f.getInt("proto")==3)
   expected=f.getInt("entryCount").also{require(it in 0..100_000)}
   received=0;snapshotBytes=0
   rows.clear();changed=true;partial=null;early.clear();toolOwners.clear();tools.clear()
   details.clear();dialogs.clear();notice=""
   writable=canWrite&&!f.optBoolean("readOnly")
   val info=f.getJSONObject("header")
   sessionId=(info.opt("id") as? String)?.takeIf{it.isNotBlank()&&it.length<=256&&it.none(Char::isISOControl)}
   header=info.optString("title").take(80)
   updateState(f.getJSONObject("state"))
   updateAgents(f)
   live=expected==0
   return
  }
  if(expected<0)return
  when(type){
   "snapshot-chunk"->{
    if(live)return
    snapshotBytes+=bytes
    require(snapshotBytes<=96L*1024*1024)
    val entries=f.getJSONArray("entries")
    for(i in 0 until entries.length())entry(entries.getJSONObject(i))
    received+=entries.length()
    require(received<=expected)
    if(f.optBoolean("final")||received==expected){
     require(received==expected)
     early.forEach(::entry);early.clear()
     live=true
    }
   }
   "entry"->{
    val e=f.getJSONObject("entry")
    if(live)entry(e) else {require(early.size<2048);early+=e}
   }
   "state"->updateState(f.getJSONObject("state"))
   "event"->event(f.getJSONObject("event"))
   "agents"->updateAgents(f)
   "bus"->{
    val data=f.optJSONObject("data")?:return
    val p=data.optJSONObject("progress")?:data
    val id=p.optString("id")
    if(id.isEmpty()||details.size>=1024&&!details.containsKey(id))return
    details[id]=listOf("task","currentTool","lastIntent","resolvedModel").map{p.optString(it)}
     .filter{it.isNotBlank()}.joinToString(" · ").take(600)
   }
   "ui-request"->if(writable&&dialogs.size<64){
    val q=f.getJSONObject("request")
    if(q.optString("kind") in setOf("select","editor"))dialogs[q.getInt("reqId")]=q
   }
   "ui-request-end"->dialogs.remove(f.optInt("reqId"))
   "error"->notice=f.optString("message").take(300)
  }
 }
 private fun updateState(state:JSONObject){
  running=state.optBoolean("isStreaming")
  if(!running)tools.clear()
  val host=state.optJSONArray("participants").objects{it}.firstOrNull{it.optString("role")=="host"}?.optString("name")
  val work=state.optString("sessionName").ifBlank{header}.ifBlank{state.optString("cwd").trimEnd('/','\\').substringAfterLast('/').substringAfterLast('\\')}
  title=listOfNotNull(host,work).filter{it.isNotBlank()}.joinToString(" · ").take(100)
  model=state.optJSONObject("model")?.let{it.optString("name").ifBlank{it.optString("id")}}.orEmpty().take(100)
  usage=state.optJSONObject("contextUsage")?.let(ContextUsage::read)
 }
 private fun updateAgents(frame:JSONObject){
  roster.clear()
  frame.optJSONArray("agents").objects{it}.filter{it.optString("kind")=="sub"}.forEach{
   val id=it.getString("id")
   roster[id]=RemoteAgent(id,it.optString("displayName").ifBlank{id},it.optString("status"),"",it.optBoolean("hasSessionFile"))
  }
 }
 private fun event(e:JSONObject){
  when(e.optString("type")){
   "agent_start"->{running=true;notice=""}
   "agent_end"->{running=false;tools.clear()}
   "message_start","message_update","message_end"->{
    val msg=e.optJSONObject("message")?:return
    if(msg.optString("role")=="assistant"){
     running=true
     partial=assistant(msg,"remote-stream")
    }
   }
   "tool_execution_start","tool_execution_update","tool_execution_end"->{
    val id=e.optString("toolCallId")
    val owner=rows[toolOwners[id]]?.steps?.find{it.id==id}
    val step=tools[id]?:owner?:Step(id,e.optString("toolName"),e.optString("args"))
    val done=e.optString("type")=="tool_execution_end"
    val result=e.optJSONObject(if(done)"result" else "partialResult")
    tools[id]=step.copy(output=result?.messageText().orEmpty().take(20000),
      phase=if(!done)"run" else if(e.optBoolean("isError"))"error" else "done")
   }
   "notice"->notice=e.optString("message").take(300)
  }
 }
 private fun assistant(msg:JSONObject,id:String):Line{
  val thoughts=mutableListOf<Thought>()
  val steps=mutableListOf<Step>()
  val text=StringBuilder()
  msg.optJSONArray("content").objects{it}.forEach{b->
   when(b.optString("type")){
    "text"->text.append(b.optString("text"))
    "thinking"->thoughts+=Thought(b.optString("thinking").take(32000),steps.size)
    "toolCall"->steps+=Step(b.optString("id"),b.optString("name"),b.optString("arguments").take(12000))
   }
  }
  return Line("agent",body=text.toString().take(150000),id=id,steps=steps,thoughts=thoughts,
   model=msg.optString("model").ifBlank{model},tokens=msg.optJSONObject("usage")?.optInt("output")?:0,
   note=msg.optString("errorMessage").take(500))
 }
 private fun entry(e:JSONObject){
  val id="collab."+e.optString("id")
  if(id in rows)return
  val msg=e.optJSONObject("message")
  val line=when{
   e.optString("type")=="custom_message"&&e.optString("customType")=="collab-prompt"->Line("user",e.messageText(),id=id,attachments=emptyList())
   msg==null->return
   msg.optString("role")=="user"->Line("user",msg.messageText(),id=id,attachments=emptyList())
   msg.optString("role")=="assistant"->{
    if(live)partial=null
    assistant(msg,id).also{line->line.steps.forEach{toolOwners[it.id]=id}}
   }
   msg.optString("role")=="toolResult"->{
    val call=msg.optString("toolCallId")
    tools.remove(call)
    val from=toolOwners[call]?:return
    val prev=rows[from]?:return
    rows[from]=prev.copy(steps=prev.steps.map{
     if(it.id!=call)it else it.copy(output=msg.messageText().take(20000),
      phase=if(msg.optBoolean("isError"))"error" else "done",
      plan=msg.optJSONObject("details")?.optJSONArray("phases").objects(PlanPhase::read))
    })
    changed=true
    return
   }
   else->return
  }
  rows[id]=line
  changed=true
 }
}
