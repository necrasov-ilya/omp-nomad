package dev.nksv.omp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

fun json(vararg entries: Pair<String,Any?>) = JSONObject().apply { entries.forEach { put(it.first,it.second) } }
fun JSONArray?.texts()=this?.let { a -> List(a.length()){a.optString(it)} } ?: emptyList()
fun <T> JSONArray?.objects(read:(JSONObject)->T):List<T> = this?.let { a -> (0 until a.length()).mapNotNull{ a.optJSONObject(it)?.let(read) } } ?: emptyList()
fun uuid() = UUID.randomUUID().toString()
internal const val CustomContextWindow=65_536
internal const val DraftLimit=70_000
internal const val AttachmentLimit=8
internal const val VisionAttachmentLimit=3
internal const val MaxFileMiB=25
internal const val MaxFileBytes=MaxFileMiB*1024*1024

data class Attachment(val name:String,val image:Boolean=false)
private fun validAttachmentName(name:String)=name.isNotBlank()&&name!="."&&name!=".."&&name.none{it=='/'||it=='\\'||it.isISOControl()}
internal fun List<Attachment>.asFiles()=JSONArray(map{json("name" to it.name,"image" to it.image)})
internal fun JSONArray.readFiles()=objects{Attachment(it.optString("name"),it.optBoolean("image"))}
 .filter{validAttachmentName(it.name)}.distinctBy{it.name}.take(AttachmentLimit)
internal fun requestBody(text:String,files:List<Attachment>)=
 (listOf(text)+files.map{"⌁ "+it.name}).filter{it.isNotBlank()}.joinToString("\n")

// A marker in prose must never turn into a file read during replay.
internal fun Line.requestParts():Pair<String,List<Attachment>>{
 val files=attachments.orEmpty()
 if(files.isEmpty())return body to emptyList()
 val suffix=requestBody("",files)
 return (if(body==suffix)"" else body.removeSuffix("\n"+suffix)) to files
}

data class Vendor(val id:String,private val title:String,val env:String,val icon:Int,val tint:Color,val sub:String,val keyPage:String?=null){
 val name get()=if(id=="pocket-local")bi("Свой сервер",title) else title
}
val customVendor=Vendor("pocket-local","Custom server","POCKET_API_KEY",R.drawable.ic_server,Color(0xFF80E4C0),"OpenAI API")
val vendors=listOf(
 Vendor("opencode-go","OpenCode Go","OPENCODE_API_KEY",R.drawable.logo_opencode,Color(0xFF9AB8FF),"Go"),
 Vendor("openai","OpenAI","OPENAI_API_KEY",R.drawable.logo_openai,Color(0xFFB3E5D9),"GPT"),
 Vendor("anthropic","Anthropic","ANTHROPIC_API_KEY",R.drawable.logo_claude,Color(0xFFFF9876),"Claude"),
 Vendor("google","Google","GEMINI_API_KEY",R.drawable.logo_gemini,Color(0xFF89AEFF),"Gemini"),
 Vendor("deepseek","DeepSeek","DEEPSEEK_API_KEY",R.drawable.logo_deepseek,Color(0xFF6195FF),"DeepSeek"),
 Vendor("openrouter","OpenRouter","OPENROUTER_API_KEY",R.drawable.logo_openrouter,Color(0xFFCAB6FF),"Router"),
 Vendor("moonshot","Moonshot","MOONSHOT_API_KEY",R.drawable.logo_kimi,Color(0xFF93C9FF),"Kimi"),
 Vendor("zai","Z.ai","ZAI_API_KEY",R.drawable.logo_zai,Color(0xFFE2E3FF),"GLM"),
 Vendor("mistral","Mistral","MISTRAL_API_KEY",R.drawable.logo_mistral,Color(0xFFFFB258),"Mistral"),
 Vendor("xai","xAI","XAI_API_KEY",R.drawable.logo_xai,Color(0xFFE6E2F8),"Grok"),
 // Use OMP's native provider IDs and environment names, including its spelling of NANO_GPT.
 Vendor("nanogpt","NanoGPT","NANO_GPT_API_KEY",R.drawable.logo_nanogpt,Color(0xFF54CFFC),"Nano-GPT Pro","https://nano-gpt.com/api"),
 Vendor("chutes","Chutes","CHUTES_API_KEY",R.drawable.logo_chutes,Color(0xFF99EE85),"Chutes AI","https://chutes.ai/account/access/"),
 Vendor("venice","Venice","VENICE_API_KEY",R.drawable.logo_venice,Color(0xFFFFA18C),"Venice AI","https://venice.ai/settings/api"),
 Vendor("deepinfra","DeepInfra","DEEPINFRA_API_KEY",R.drawable.logo_deepinfra,Color(0xFF899BFF),"Deep Infra","https://deepinfra.com/dash/keys"),
 Vendor("together","Together AI","TOGETHER_API_KEY",R.drawable.logo_together,Color(0xFFFFB966),"Together","https://api.together.ai/settings/projects/~current/api-keys"),
 Vendor("opencode-zen","OpenCode Zen","OPENCODE_API_KEY",R.drawable.logo_opencode,Color(0xFFBFA6FF),"Zen"),
 customVendor)
// API keys and OMP logins can address the same provider. Keep their saved choices distinct.
data class LoginRoute(val baseId:String,val providerId:String,val title:String,val hosts:Set<String>,val loginId:String=providerId){
 val id get()="oauth-$providerId"
 val label get()=when(providerId){
  "openrouter"->bi("В браузере","Browser")
  "kimi-code-global"->"Global"
  "kimi-code"->bi("Китай","China")
  "xai-oauth"->"SuperGrok"
  else->title
 }
}
val loginBySource=loginRoutes.associateBy{it.id}
val connectionVendors=vendors+loginRoutes.map{route->
 val v=vendors.first{it.id==route.baseId}
 v.copy(id=route.id,title=if(v.name==route.title)"${route.title} · OAuth" else route.title,env="",sub="OAuth")
}
fun vendor(id:String)=connectionVendors.firstOrNull{it.id==id}?:customVendor
private val levelNames=listOf(
 "inherit" to ("Авто" to "Auto"),
 "off" to ("Выкл." to "Off"),
 "minimal" to ("Минимум" to "Minimal"),
 "low" to ("Низкий" to "Low"),
 "medium" to ("Средний" to "Medium"),
 "high" to ("Высокий" to "High"),
 "xhigh" to ("Очень высокий" to "Extra high"),
 "max" to ("Максимум" to "Maximum"),
 "persistent" to ("Постоянный" to "Persistent")
)
private val levelsRu=levelNames.associate{it.first to it.second.first}
private val levelsEn=levelNames.associate{it.first to it.second.second}
val levels get()=if(Language.english)levelsEn else levelsRu
data class Model(val source:String,val id:String,val name:String,val context:Int=0,val thinking:List<String> = emptyList(),val vision:Boolean=false){
 val key="$source/$id"
 val runtimeKey get()="${loginBySource[source]?.providerId?:source}/$id"
 val efforts get()=if(thinking.isEmpty()) listOf("inherit") else (listOf("inherit","off")+thinking.filter{it in levels}).distinct()
 val contextLabel get()=when{
  context<=0->null
  source==customVendor.id||context<1000->context.toString()
  else->"${context/1000}k"
 }
 val detail get()=listOfNotNull(contextLabel,if(vision)bi("Изображения","Images") else null,if(thinking.isNotEmpty()) bi("Рассуждение","Reasoning") else null).joinToString("  ·  ")
}
// Persist only the six public fields used by the picker, never headers, credentials or URLs.
internal fun modelRows(models:List<Model>)=JSONArray(models.map{m->
 JSONArray(listOf(m.source,m.id,m.name,m.context,JSONArray(m.thinking),m.vision))
}).toString()
private fun JSONArray.model()=Model(getString(0),getString(1),getString(2),optInt(3),optJSONArray(4).texts(),optBoolean(5))
internal fun JSONArray.readModels()=List(length()){i->getJSONArray(i).model()}

// A damaged cached row should not keep the app from opening or hide unrelated accounts.
private fun <T> savedRows(raw:String?,read:(JSONArray,Int)->T):List<T>{
 val rows=raw?.let{runCatching{JSONArray(it)}.getOrNull()}?:return emptyList()
 return (0 until rows.length()).mapNotNull{index->runCatching{read(rows,index)}.getOrNull()}
}
internal fun savedModels(raw:String?,source:String)=savedRows(raw){rows,i->rows.getJSONArray(i).model()}
 .filter{it.source==source&&it.id.isNotBlank()}.distinctBy{it.key}
internal fun savedProjects(raw:String?)=savedRows(raw){rows,i->Project.read(rows.getJSONObject(i))}.distinctBy{it.id}
fun catalog(ctx:Context):List<Model>{
 val all=JSONArray(ctx.assets.open("catalog.json").bufferedReader().use{it.readText()})
 val preferred=listOf("kimi-k3.1-pro","deepseek-v4-pro","glm-5.3","qwen4-max","deepseek-v4.1-flash","gpt-6.3-astra","gpt-6.2-sol",
  "nanogpt/z-ai/glm-5.3","nanogpt/deepseek/deepseek-v4.1-flash","nanogpt/minimax/minimax-m3.1-flash",
  "chutes/zai-org/GLM-5.3","venice/z-ai-glm-5-3","deepinfra/deepseek-ai/DeepSeek-V4-Pro","together/MiniMaxAI/MiniMax-M3.1-Flash")
  .withIndex().associate{it.value to it.index}
 val order=vendors.withIndex().associate{it.value.id to it.index}
 return all.readModels()
  .distinctBy{it.key}.sortedWith(compareBy<Model>{order[it.source]}.thenBy{preferred[it.id]?:preferred[it.key]?:Int.MAX_VALUE}.thenByDescending{it.name})
}

class Vault(ctx:Context){
 private val sp=ctx.getSharedPreferences("access",Context.MODE_PRIVATE)
 private fun key():SecretKey{
  val alias="omp.pocket.api.v1"
  val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
  (ks.getKey(alias,null) as? SecretKey)?.let{return it}
  return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
    init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
  }.generateKey()
 }
 @Synchronized internal fun seal(id:String,plain:ByteArray)=vaultSeal(key(),id,plain)
 @Synchronized internal fun open(id:String,raw:ByteArray)=vaultOpen(key(),id,raw)
 @Synchronized fun write(id:String,secret:String){
  if(secret.isBlank()){check(sp.edit().remove(id).commit());return}
  val payload=seal(id,secret.toByteArray())
  check(sp.edit().putString(id,Base64.encodeToString(payload,Base64.NO_WRAP)).commit())
 }
 @Synchronized fun read(id:String):String{
  val blob=sp.getString(id,null)?:return ""
  return String(open(id,Base64.decode(blob,Base64.NO_WRAP)),Charsets.UTF_8)
 }
 fun has(id:String)=sp.contains(id)
}

internal fun vaultSeal(key:SecretKey,id:String,plain:ByteArray):ByteArray{
 val cipher=Cipher.getInstance("AES/GCM/NoPadding")
 cipher.init(Cipher.ENCRYPT_MODE,key)
 check(cipher.iv.size==12)
 cipher.updateAAD(id.toByteArray())
 return cipher.iv+cipher.doFinal(plain)
}

internal fun vaultOpen(key:SecretKey,id:String,raw:ByteArray):ByteArray{
 require(raw.size>=28)
 val cipher=Cipher.getInstance("AES/GCM/NoPadding")
 cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,raw,0,12))
 cipher.updateAAD(id.toByteArray())
 return cipher.doFinal(raw,12,raw.size-12)
}

data class PlanTask(val text:String,val status:String)
data class PlanPhase(val name:String,val tasks:List<PlanTask>){
 fun asJson()=json("name" to name,"tasks" to JSONArray(tasks.map{json("content" to it.text,"status" to it.status)}))
 companion object{
  fun read(j:JSONObject)=PlanPhase(j.optString("name"),j.optJSONArray("tasks").objects{PlanTask(it.optString("content"),it.optString("status"))})
 }
}
data class Step(val id:String,val name:String,val args:String,val output:String="",val phase:String="run",val provider:String="",val plan:List<PlanPhase> = emptyList(),val elapsed:Long=0,val agents:List<AgentStatus> = emptyList()){
 fun asJson()=json("id" to id,"n" to name,"a" to args,"o" to output,"p" to phase,"provider" to provider.ifEmpty{null},
  "ms" to elapsed.takeIf{it>0},"agents" to agents.takeIf{it.isNotEmpty()}?.let{JSONArray(it.map(AgentStatus::asJson))},
  "plan" to if(plan.isEmpty())null else JSONArray(plan.map{it.asJson()}))
 companion object {fun read(j:JSONObject,live:Boolean=false)=Step(j.optString("id"),j.optString("n"),j.optString("a"),j.optString("o"),j.optString("p").let{if(it=="run"&&!live)"interrupted" else it},j.optString("provider"),j.optJSONArray("plan").objects(PlanPhase::read),j.optLong("ms"),j.optJSONArray("agents").objects{AgentStatus.read(it,live)})}
}
// Number of tool starts before this provider block. Older archives have no ordering information.
data class Thought(val text:String,val after:Int,val narration:Boolean=false)

private const val InterruptedRu="Сессия прервалась. Проверьте файлы перед повтором."
private const val InterruptedEn="Session interrupted. Check your files before trying again."
private val InterruptedTurn get()=bi(InterruptedRu,InterruptedEn)
internal val Line.interruptedTurn get()=note==InterruptedRu||note==InterruptedEn

// Usage is a snapshot of the session, not the sum of each assistant turn's billable tokens.
data class ContextUsage(val tokens:Int,val contextWindow:Int){
 companion object {
  fun read(j:JSONObject):ContextUsage?{
   val tokens=j.optInt("tokens",-1)
   val window=j.optInt("contextWindow")
   return if(tokens>=0&&window>0)ContextUsage(tokens,window) else null
  }
 }
}
data class Line(val who:String,val body:String="",val steps:List<Step> = emptyList(),val tokens:Int=0,val took:Long=0,val model:String="",val note:String="",val id:String=uuid(),val thoughts:List<Thought> = emptyList(),val usage:ContextUsage?=null,val attachments:List<Attachment>?=null,
 val orchestrated:Boolean=false){
 fun asJson()=json("r" to who,"b" to body,"s" to JSONArray(steps.map{it.asJson()}),"t" to tokens,"d" to took,"m" to model,"e" to note,"id" to id,
  "contextUsage" to usage?.let{json("tokens" to it.tokens,"contextWindow" to it.contextWindow)},"attachments" to attachments?.asFiles(),
  "orchestrated" to orchestrated.takeIf{it},
  "thoughts" to if(thoughts.isEmpty())null else JSONArray(thoughts.map{json("text" to it.text,"after" to it.after,"narration" to it.narration.takeIf{v->v})}))
 companion object {
  fun read(j:JSONObject,live:Boolean=false):Line{
   val thoughts=if(j.has("thoughts"))j.optJSONArray("thoughts").objects{Thought(it.optString("text"),it.optInt("after",-1),it.optBoolean("narration"))}
    else listOfNotNull(j.optString("thinking").takeIf{it.isNotBlank()}?.let{Thought(it,-1)})
   return Line(j.optString("r"),j.optString("b"),j.optJSONArray("s").objects{Step.read(it,live)},j.optInt("t"),j.optLong("d"),j.optString("m"),j.optString("e"),j.optString("id").ifBlank(::uuid),thoughts,j.optJSONObject("contextUsage")?.let(ContextUsage::read),j.optJSONArray("attachments")?.readFiles(),j.optBoolean("orchestrated"))
  }
 }
}
data class Project(
 val name:String,val id:String=uuid(),val pinned:Boolean=false,
 val icon:String="folder",val color:String="neutral",val created:Long=System.currentTimeMillis()
){
 fun asJson()=json("name" to name,"id" to id,"pinned" to pinned,"icon" to icon,"color" to color,"created" to created)
 companion object{
  // Existing projects have neither a creation date nor a pin preference.
  fun read(j:JSONObject)=Project(j.getString("name"),UUID.fromString(j.getString("id")).toString(),
   j.optBoolean("pinned",false),j.optString("icon","folder"),j.optString("color","neutral"),j.optLong("created",0))
 }
}

data class ThreadData(val id:String=uuid(),val title:String="",val lines:List<Line> = emptyList(),val pinned:Boolean=false,val time:Long=System.currentTimeMillis(),val projectId:String?=null,val running:Boolean=false,val model:String="",val level:String="inherit",
 val parentId:String?=null,val forkAt:String?=null,val inherited:Int=0,val sharedFolder:String?=null){
 // Keep workspace ownership independent of parent links, even after deleting a middle branch.
 val workspaceId get()=projectId?:sharedFolder?:id
 fun asJson()=json("id" to id,"title" to title,"lines" to JSONArray(lines.map{it.asJson()}),"pin" to pinned,"time" to time,"project" to projectId,"running" to running,"model" to model,"level" to level,
  "parent" to parentId,"forkAt" to forkAt,"inherited" to inherited.takeIf{parentId!=null},"folder" to sharedFolder)
 val pretty get()=title.ifBlank{bi("Новый чат","New chat")}
 companion object {
  fun read(j:JSONObject):ThreadData {
   val id=UUID.fromString(j.getString("id")).toString()
   val rows=j.optJSONArray("lines").objects(Line::read).toMutableList()
   if(j.optBoolean("running")&&rows.lastOrNull()?.who=="agent") rows[rows.lastIndex]=rows.last().copy(note=InterruptedTurn)
   fun uuidField(key:String)=if(j.isNull(key))null else UUID.fromString(j.getString(key)).toString()
   return ThreadData(id,j.optString("title"),rows,j.optBoolean("pin"),j.optLong("time"),uuidField("project"),false,j.optString("model"),j.optString("level","inherit"),
    uuidField("parent"),j.optString("forkAt").ifBlank{null},j.optInt("inherited").coerceIn(0,rows.size),uuidField("folder"))
  }
 }
}
class Archive(private val dir:File){
 @Synchronized fun read():List<ThreadData>{
  dir.mkdirs()
  return dir.listFiles().orEmpty().filter{it.extension=="json"}.mapNotNull{ f ->
   runCatching {
    val data=JSONObject(String(AtomicFile(f).readFully()))
    if(data.optBoolean("demo"))null else ThreadData.read(data)
   }.getOrNull()
  }.sortedByDescending{it.time}
 }
 @Synchronized fun put(thread:ThreadData){
  val file=AtomicFile(File(dir,thread.id+".json"))
  val s=file.startWrite()
  try { s.write(thread.asJson().toString().toByteArray()); file.finishWrite(s) }
  catch(e:Exception){ file.failWrite(s); throw e }
 }
 @Synchronized fun delete(id:String){AtomicFile(File(dir,"$id.json")).delete()}
}
