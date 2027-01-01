package dev.nksv.omp

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal val ThreadData.remote get()=id.startsWith("collab-")
private val guestClient by lazy{
 OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).pingInterval(25,TimeUnit.SECONDS)
  .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
}

internal class CollabSessions(private val vm:Pocket){
 private val prefs=vm.prefs
 private val sessions=mutableStateMapOf<String,CollabSession>()
 private val saved=prefs.getStringSet("collab.ids",null).orEmpty().filter{
  it.matches(Regex("collab-[a-f0-9-]{36}"))&&vm.vault.has(it)
 }.toMutableSet()
 private val io=Dispatchers.IO.limitedParallelism(1)
 var showInChat by mutableStateOf(prefs.getBoolean("collab.chat",true))
  private set
 fun toggle(){showInChat=!showInChat;prefs.edit().putBoolean("collab.chat",showInChat).apply()}
 val current get()=sessions[vm.active.id]
 val all get()=sessions.values.sortedByDescending{it.chat.time}
 init{
  saved.forEach{id->
   sessions[id]=CollabSession(vm,ThreadData(id=id,title=prefs.getString("$id.alias",null)?:"OMP Collab",
    pinned=prefs.getBoolean("$id.pin",false),time=prefs.getLong("$id.time",0)))
  }
 }
 fun savedChats()=all.map{it.chat}
 fun create(raw:String,factory:WebSocket.Factory=guestClient):CollabSession?{
  val parsed=CollabLink.parse(raw)?:return null
  val session=CollabSession(vm,ThreadData(id="collab-"+uuid(),title="OMP Collab"),factory)
  sessions[session.chat.id]=session
  session.connect(parsed)
  return session
 }
 fun remember(session:CollabSession,raw:String){
  val id=session.chat.id
  vm.scope.launch{
   val ok=withContext(io){runCatching{vm.vault.write(id,raw)}.isSuccess}
   if(sessions[id]!==session)return@launch
   if(!ok){vm.toast(bi("Не удалось сохранить ссылку","Could not save this link"));return@launch}
   saved.add(id)
   prefs.edit().putStringSet("collab.ids",saved.toSet()).putLong("$id.time",session.chat.time).apply()
  }
 }
 fun ensure(id:String){
  val s=sessions[id]?:return
  if(s.phase!=RemotePhase.Offline)return
  if(s.reconnect())return
  s.phase=RemotePhase.Joining
  vm.scope.launch{
   val link=withContext(io){runCatching{CollabLink.parse(vm.vault.read(id))}.getOrNull()}
   if(sessions[id]!==s||s.phase!=RemotePhase.Joining)return@launch
   if(link==null)s.fail(bi("Добавьте ссылку заново","Add the link again")) else s.connect(link)
  }
 }
 fun renameOrPin(chat:ThreadData){
  val session=sessions[chat.id]?:return
  val e=prefs.edit().putBoolean("${chat.id}.pin",chat.pinned)
  if(chat.title!=session.chat.title)e.putString("${chat.id}.alias",chat.title)
  e.apply()
  session.publish(session.chat.copy(title=chat.title,pinned=chat.pinned))
 }
 fun forget(id:String){
  sessions.remove(id)?.disconnect()
  saved.remove(id)
  prefs.edit().putStringSet("collab.ids",saved.toSet()).remove("$id.alias").remove("$id.pin")
   .remove("$id.time").remove("draft.$id").remove("draftFiles.$id").apply()
  vm.scope.launch(io){
   runCatching{vm.vault.write(id,"")}.onFailure{
    vm.scope.launch{vm.toast(bi("Не удалось удалить ключ","Could not delete the key"))}
   }
   erase(java.io.File(vm.engine.workspace,id))
  }
 }
 // Cross-chat delivery is explicitly text-only. Check both endpoints again at
 // tap time. In particular, never overwrite a private draft in the destination.
 fun forward(id:String,original:String,target:CollabSession,epoch:Long):Boolean{
  if(!showInChat||vm.active.id!=id||vm.draft!=original||original.isBlank()||vm.attachments.isNotEmpty()||
    vm.importing||vm.composingInProject||target.chat.id==id||sessions[target.chat.id]!==target||
    target.generation!=epoch||!target.writable)return false
  if(!target.sendPrompt(json("t" to "prompt","text" to original.trim(),"followUp" to target.running),original,emptyList()))return false
  vm.updateDraft("");vm.flushDraft()
  vm.open(target.chat)
  return true
 }
 fun submit(mode:Delivery){
  val session=current?:return
  if(vm.importing||session.submitting)return
  if(!session.writable){vm.toast(session.label);return}
  val text=vm.draft
  val files=vm.attachments
  val dir=vm.engine.workspace.resolve(vm.active.workspaceId)
  if(text.isBlank()&&files.isEmpty())return
  if(files.any{!it.image}||files.size>VisionAttachmentLimit){
   vm.toast(bi("Collab принимает до трёх изображений","Collab accepts up to three images"));return
  }
  val send=session.generation
  session.submitting=true
  vm.scope.launch{
   try{
    val prompt=json("t" to "prompt","text" to text.trim())
    if(mode==Delivery.Queue)prompt.put("followUp",true)
    if(files.isNotEmpty()){
     withContext(Dispatchers.IO){prompt.addPreviews(dir,files)}
     if(prompt.optJSONArray("images")?.length()!=files.size){
      vm.toast(bi("Не удалось подготовить фото","Could not prepare the photos"));return@launch
     }
    }
    // Never hand the message to a different guest or a restarted connection.
    if(current!==session||send!=session.generation||text!=vm.draft||files!=vm.attachments)return@launch
    if(session.sendPrompt(prompt,text,files)){
     vm.updateDraft("");vm.attachments=emptyList();vm.flushDraft();vm.goBottom++
    }
   }catch(_:Exception){vm.toast(bi("Сообщение осталось в черновике","Message kept as a draft"))}
   finally{session.submitting=false}
  }
 }
}

internal enum class RemotePhase{Offline,Joining,Live,Retry,Ended}

// WebSocket.send only admits a frame to the outgoing queue. Keep a recoverable
// copy scoped to the destination until a live entry from this guest arrives.
// No prompt, image data or delivery state is written to the connection vault.
internal class UnconfirmedPrompt(val text:String,val files:List<Attachment>,val epoch:Long){
 var uncertain by mutableStateOf(false)
 var timeout:Job?=null
}

private class Terminal(val explanation:String):Exception()
private class Dropped(val code:Int):Exception()
private class Receiver:WebSocketListener(){
 // Back-pressure on the OkHttp reader thread avoids unbounded queues during a large snapshot.
 val inbox=Channel<ByteString>(4)
 override fun onMessage(webSocket:WebSocket,bytes:ByteString){
  if(bytes.size>CollabLink.MaxFrame||!inbox.trySendBlocking(bytes).isSuccess){
   inbox.close(Terminal(bi("Слишком большой поток данных","Too much incoming data")))
   webSocket.cancel()
  }
 }
 override fun onClosing(webSocket:WebSocket,code:Int,reason:String){inbox.close(Dropped(code))}
 override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){inbox.close(Dropped(0))}
}

internal class CollabSession(private val vm:Pocket,initial:ThreadData,
 private val socketFactory:WebSocket.Factory=guestClient){
 var chat by mutableStateOf(initial);private set
 var phase by mutableStateOf(RemotePhase.Offline)
 private var access by mutableStateOf(false)
 val writable get()=phase==RemotePhase.Live&&access
 val running get()=phase==RemotePhase.Live&&chat.running
 var model by mutableStateOf("");private set
 var notice by mutableStateOf("");private set
 var agents by mutableStateOf<List<RemoteAgent>>(emptyList());private set
 var pending by mutableStateOf<JSONObject?>(null);private set
 var submitting by mutableStateOf(false)
 var generation=0L;private set
 private var attempt:Job?=null
 private var link:CollabLink?=null
 private var socket:WebSocket?=null
 private val guestName="Bivak "+uuid().take(8)
 private val outgoing=mutableStateListOf<UnconfirmedPrompt>()
 val recoverable get()=outgoing.firstOrNull{it.uncertain}
 private var responded:Int?=null
 private var progress by mutableStateOf("")
 val label get()=when(phase){
  RemotePhase.Offline->bi("Отключено","Offline")
  RemotePhase.Joining->bi("Подключение","Connecting")+progress
  RemotePhase.Live->if(!writable)bi("Только чтение","Read only") else if(running)bi("Работает","Working") else bi("Подключено","Connected")
  RemotePhase.Retry->bi("Восстановление связи…","Reconnecting…")
  RemotePhase.Ended->bi("Сеанс завершён","Session ended")
 }
 fun publish(next:ThreadData){
  chat=next
  if(vm.active.id==chat.id)vm.active=chat
  // The host owns history. Keep a stable pointer in the drawer; don't write
  // remote paths, credentials, requests or live transcripts to the local archive.
  val i=vm.chats.indexOfFirst{it.id==chat.id}
  if(i<0)vm.chats=listOf(chat)+vm.chats
  else vm.chats=vm.chats.toMutableList().apply{set(i,chat)}
 }
 fun disconnect(){
  markUncertain()
  generation++;attempt?.cancel();attempt=null
  socket?.cancel();socket=null
  pending=null;phase=RemotePhase.Offline
 }
 fun fail(reason:String){notice=reason;phase=RemotePhase.Ended;pending=null}
 fun reconnect():Boolean{
  val target=link?:return false
  connect(target);return true
 }
 fun connect(target:CollabLink){
  disconnect()
  link=target
  phase=RemotePhase.Joining;progress="";notice=""
  attempt=vm.scope.launch{
   var tries=0
   val failures=ArrayDeque<Long>()
   while(isActive){
    val epoch=++generation
    val receiver=Receiver()
    val replica=CollabReplica(target.writable)
    val ws=runCatching{socketFactory.newWebSocket(Request.Builder().url(target.endpoint).build(),receiver)}
     .getOrElse{fail(bi("Некорректный адрес","Invalid address"));return@launch}
    socket=ws
    responded=null
    try{
     check(ws.send(target.seal(target.hello().put("name",guestName)).toByteString()))
     while(isActive){
      val payload=if(replica.live)receiver.inbox.receive()
       else withTimeoutOrNull(30_000){receiver.inbox.receive()}?:throw Dropped(0)
      val frame=withContext(Dispatchers.Default){
       try{target.open(payload.toByteArray()).also{replica.apply(it,payload.size)}}
       catch(_:Exception){throw Terminal(bi("Проверьте ссылку и версию OMP","Check the link and OMP version"))}
      }
      if(generation!=epoch)return@launch
      val t=frame.optString("t")
      if(t=="bye")throw Terminal(frame.optString("reason").take(260))
      if(t=="entry"&&phase==RemotePhase.Live)confirm(frame.optJSONObject("entry"))
      if(t=="error"){
       markUncertain()
       if(frame.optBoolean("resync"))throw Dropped(0)
       if(!replica.live)throw Terminal(frame.optString("message").take(260))
      }
      if(t=="transcript"){transcriptFrame(frame);continue}
      if(!replica.live){
       phase=RemotePhase.Joining
       progress=replica.progress.takeIf{it.isNotEmpty()}?.let{" · $it"}.orEmpty()
       continue
      }
      tries=0
      access=replica.writable
      phase=RemotePhase.Live
      notice=replica.notice
      model=replica.model
      agents=replica.agents
      pending=replica.pending?.takeUnless{it.optInt("reqId")==responded}
      val title=vm.prefs.getString("${chat.id}.alias",null)?:replica.title.ifBlank{chat.title}
      publish(chat.copy(title=title,lines=replica.rows(),running=replica.running))
     }
    }catch(end:Terminal){fail(end.explanation);return@launch}
    catch(c:CancellationException){throw c}
    catch(e:Exception){
     if(generation!=epoch)return@launch
     if(e is Dropped&&e.code in setOf(4004,4009,4029)&&!replica.live&&tries==0){
      fail(bi("Комната недоступна","Room unavailable"));return@launch
     }
     val now=android.os.SystemClock.elapsedRealtime()
     while(failures.isNotEmpty()&&now-failures.first()>=300000L)failures.removeFirst()
     if(failures.size>=3){fail(bi("Не удалось восстановить связь","Could not reconnect"));return@launch}
     failures.add(now)
     pending=null;phase=RemotePhase.Retry
    }finally{
     if(socket===ws){markUncertain();socket=null}
     receiver.inbox.cancel()
     ws.cancel()
    }
    delay(1000L shl tries.coerceAtMost(5));tries++
   }
  }
 }

 fun sendPrompt(frame:JSONObject,text:String,files:List<Attachment>):Boolean{
  if(outgoing.size>=32){
   markUncertain()
   vm.toast(bi("Проверьте доставку предыдущих сообщений","Check delivery of earlier messages"))
   return false
  }
  if(!send(frame))return false
  val saved=UnconfirmedPrompt(text,files.toList(),generation)
  outgoing+=saved
  saved.timeout=vm.scope.launch{delay(45_000);saved.uncertain=true}
  return true
 }
 private fun markUncertain(){
  outgoing.forEach{it.timeout?.cancel();it.uncertain=true}
 }
 private fun confirm(entry:JSONObject?){
  if(entry==null||entry.optString("type")!="custom_message"||entry.optString("customType")!="collab-prompt"||
    entry.optJSONObject("details")?.optString("from")!=guestName)return
  val blocks=entry.optJSONArray("content")
  val body=blocks?.optJSONObject(0)?.optString("text")?:entry.optString("content")
  val images=blocks.objects{it}.count{it.optString("type")=="image"}
  // A reconnect snapshot or an identically worded prompt from another
  // participant must never acknowledge a new submission.
  outgoing.firstOrNull{it.epoch==generation&&it.text.trim()==body&&it.files.size==images}?.let(::dismiss)
 }
 fun dismiss(saved:UnconfirmedPrompt){
  if(outgoing.remove(saved))saved.timeout?.cancel()
 }
 fun recover(saved:UnconfirmedPrompt):Boolean{
  if(vm.collab.current!==this||saved!==recoverable||vm.importing||submitting)return false
  if(vm.draft.isNotEmpty()||vm.attachments.isNotEmpty()){
   vm.toast(bi("Сначала освободите черновик этого чата","Clear this chat’s draft first"))
   return false
  }
  vm.updateDraft(saved.text)
  vm.attachments=saved.files
  vm.flushDraft()
  dismiss(saved)
  return true
 }

 // Nothing is queued on a dead socket. Only the hello is replayed on reconnect.
 fun send(frame:JSONObject):Boolean{
  val read=frame.optString("t")=="fetch-transcript"
  if(phase!=RemotePhase.Live||(!read&&!writable))return false
  val sent=runCatching{socket?.send(requireNotNull(link).seal(frame).toByteString())==true}.getOrDefault(false)
  if(!sent)vm.toast(bi("Связь потеряна. Проверьте историю перед повтором.","Link lost. Check history before retrying."))
  return sent
 }
 fun abort(){send(json("t" to "abort"))}
 fun answer(request:JSONObject,value:String?){
  if(pending!==request)return
  val id=request.optInt("reqId")
  if(send(json("t" to "ui-response","reqId" to id,"value" to value))){
   responded=id;pending=null
  }
 }
 fun agentCommand(agent:RemoteAgent,action:String,text:String?=null):Boolean{
  return agents.any{it.id==agent.id}&&action in setOf("chat","kill","revive")&&
   send(json("t" to "agent-cmd","cmd" to action,"agentId" to agent.id,"text" to text))
 }
 private var transcriptId=0
 private var transcriptFor=""
 private var offset=0L
 private var identity:JSONObject?=null
 var transcript by mutableStateOf<String?>(null);private set
 var reading by mutableStateOf(false);private set
 fun fetch(agent:RemoteAgent,reset:Boolean=false){
  if(reset||transcriptFor!=agent.id){offset=0;identity=null;transcript=null;transcriptFor=agent.id}
  val id=++transcriptId
  reading=send(json("t" to "fetch-transcript","reqId" to id,"agentId" to agent.id,
   "fromByte" to offset,"file" to identity,"atRecordStart" to (offset>0)))
  if(reading)vm.scope.launch{delay(10_000);if(id==transcriptId)reading=false}
 }
 private suspend fun transcriptFrame(frame:JSONObject){
  if(frame.optInt("reqId")!=transcriptId)return
  reading=false
  if(frame.has("error")){transcript=frame.optString("error").take(200);return}
  offset=frame.optLong("newSize")
  identity=frame.optJSONObject("file")
  if(offset==0L&&identity==null)transcript=null
  val rows=withContext(Dispatchers.Default){
   frame.optString("text").lineSequence().mapNotNull{row->
    runCatching{JSONObject(row).optJSONObject("message")}.getOrNull()?.let{m->
     val body=m.optJSONArray("content")?.objects{it.optString("text").ifBlank{it.optString("name")}}?.joinToString("\n")?:m.optString("content")
     if(body.isBlank())null else m.optString("role")+" · "+body.take(2000)
    }
   }.joinToString("\n\n")
  }
  if(frame.optInt("reqId")==transcriptId)transcript=(transcript.orEmpty()+"\n\n"+rows).trim().takeLast(60_000)
 }
}
