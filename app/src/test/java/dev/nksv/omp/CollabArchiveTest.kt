package dev.nksv.omp

import android.os.Looper
import java.io.File
import java.util.Base64
import javax.crypto.KeyGenerator
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@LooperMode(LooperMode.Mode.PAUSED)
class CollabArchiveTest {
 private val vm by lazy{Pocket(RuntimeEnvironment.getApplication())}
 private val folder by lazy{File(vm.ctx.noBackupFilesDir,"collab")}
 private val key by lazy{KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()}
 private val archive by lazy{CollabArchive(folder,{id,b->vaultSeal(key,id,b)},{id,b->vaultOpen(key,id,b)})}
 private val url="test_room_1122."+Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(48){it.toByte()})
 private val codec=CollabLink.parse(url)!!
 private fun drain(done:()->Boolean){
  val main=shadowOf(Looper.getMainLooper())
  repeat(800){main.idle();if(done())return;Thread.sleep(4)}
  error("Timed out waiting for Collab")
 }
 private inner class Relay:WebSocket.Factory{
  lateinit var listen:WebSocketListener
  lateinit var socket:WebSocket
  override fun newWebSocket(request:Request,listener:WebSocketListener):WebSocket{
   listen=listener
   socket=object:WebSocket{
    override fun cancel(){}
    override fun close(code:Int,reason:String?)=true
    override fun queueSize()=0L
    override fun request()=request
    override fun send(text:String)=error("No plaintext frames")
    override fun send(bytes:ByteString)=true
   }
   return socket
  }
  fun send(frame:JSONObject)=listen.onMessage(socket,codec.seal(frame).toByteString())
  fun welcome(id:String?){
   send(json("t" to "welcome","proto" to 3,"state" to json("isStreaming" to false),
    "header" to json("id" to id,"title" to "Desktop"),"entryCount" to 0,"readOnly" to false))
  }
  fun entry(text:String)=send(json("t" to "entry","entry" to json(
   "type" to "custom_message","customType" to "collab-prompt","id" to uuid(),"content" to text)))
 }
 private fun join(hub:CollabSessions,sessionId:String?,relay:Relay=Relay(),old:String?=null,
   pc:String?=null,history:Boolean=true):CollabSession{
  val session=checkNotNull(hub.create(url,relay))
  relay.welcome(sessionId)
  drain{session.writable}
  return hub.finishJoin(session,url,false,history,old,pc)
 }
 @Test fun encryptedFilesAreBoundToTheirPurposeAndLocalThread(){
  val id="collab-"+uuid()
  val header=RemoteHeader("Private title","Model",423,"device-session","pc")
  archive.writeHeader(id,header)
  val lines=listOf(Line("user","first\nsecond"),Line("agent","Private text",steps=listOf(Step("id","read","file"))))
  archive.writeRows(id,lines)
  check(archive.header(id)==header)
  check(archive.rows(id).map{it.body}==lines.map{it.body})
  check(archive.rows(id).last().steps.single().phase!="run")
  val encrypted=File(folder,"$id.messages").readBytes()
  check(runCatching{vaultOpen(key,"collab/$id/index",encrypted)}.isFailure)
  check(runCatching{vaultOpen(key,"collab/collab-${uuid()}/messages",encrypted)}.isFailure)
  encrypted[encrypted.lastIndex]=(0x5a xor encrypted.last().toInt()).toByte()
  File(folder,"$id.messages").writeBytes(encrypted)
  check(runCatching{archive.rows(id)}.isFailure)
  archive.delete(id)
  check(folder.list().orEmpty().isEmpty())
 }
 @Test fun onlyExplicitMatchingRejoinReusesTheRow(){
  val hub=CollabSessions(vm,archive)
  val old=join(hub,"stable-id",history=false)
  val id=old.chat.id
  hub.renameOrPin(old.chat.copy(title="My desk",pinned=true))
  old.archive()
  check(!old.hasLink&&old.archived&&!old.writable)
  val same=join(hub,"stable-id",old=id,history=false)
  check(same.chat.id==id&&same.chat.pinned&&same.chat.title=="My desk")
  check(hub.all.single()===same&&vm.chats.single().id==id)
  val other=join(hub,"different",old=id,history=false)
  check(other.chat.id!=id&&hub.all.size==2&&vm.chats.size==2)
  val absent=join(hub,null,old=id,history=false)
  check(absent.chat.id!=id&&vm.chats.size==3)
  check(join(hub,"stable-id",history=false).chat.id!=id)
  check(CollabSessions(vm,archive).all.isEmpty())
  hub.all.forEach{it.disconnect()}
 }
 @Test fun openingTheSavedChatResolvesTheCurrentRoomWithoutAnotherPicker(){
  val pc=BridgePair.local("relay.bivak.workers.dev","MacBook",ByteArray(32))
  val initial=CollabSessions(vm,archive)
  val s=join(initial,"stable-id",pc=pc.id)
  val id=s.chat.id
  initial.renameOrPin(s.chat.copy(title="My history",pinned=true))
  initial.checkpoint(s,true)
  drain{runCatching{archive.header(id).computer==pc.id}.getOrDefault(false)}
  s.disconnect()
  val requests=mutableListOf<String>()
  val connections=Relay()
  val directory=BridgeDirectory{_,q->
   val op=q.getString("op")
   requests+=op
   if(op=="list"){
    val room=json("id" to "computer01","generation" to 19,"sessionId" to "stable-id","access" to "control",
     "title" to "Renamed","project" to "Demo","model" to "OMP","busy" to false)
    json("name" to "Computer","sessions" to org.json.JSONArray().put(room))
   }else{
    check(op=="link"&&q.getLong("generation")==19L)
    json("url" to "https://my.omp.sh/#$url")
   }
  }
  val restored=CollabSessions(vm,archive,directory,{if(it==pc.id)pc else null},connections)
  restored.ensure(id)
  restored.ensure(id)
  drain{requests.size==2}
  connections.welcome("stable-id")
  drain{restored.all.single().writable}
  restored.ensure(id)
  check(requests==listOf("list","link"))
  val active=restored.all.single()
  check(active.chat.pinned&&active.chat.title=="My history"&&active.chat.id==id)
  active.disconnect()
 }
 @Test fun reopeningFromTheComputerListReusesTheLocalChat(){
  val hub=CollabSessions(vm,archive)
  val old=join(hub,"stable",pc="desk")
  val id=old.chat.id
  hub.renameOrPin(old.chat.copy(title="Project",pinned=true))
  old.disconnect()
  val next=join(hub,"stable",pc="desk")
  check(next.chat.id==id&&next.chat.pinned&&next.chat.title=="Project")
  check(hub.all.size==1&&vm.chats.size==1)
  check(join(hub,"stable",pc="different").chat.id!=id)
  hub.all.forEach{it.disconnect()}
 }
 @Test fun temporaryOrDifferentComputerCannotReplaceSavedHistory(){
  val hub=CollabSessions(vm,archive)
  val old=join(hub,"shared",pc="desk")
  old.archive()
  val id=old.chat.id
  check(join(hub,"shared",old=id,pc="desk",history=false).chat.id!=id)
  check(join(hub,"shared",old=id,pc="laptop").chat.id!=id)
  check(join(hub,"shared",old=id).chat.id!=id)
  check(old.history&&old.archived&&hub.all.contains(old))
  check(join(hub,"shared",old=id,pc="desk").chat.id==id)
  hub.all.forEach{it.disconnect()}
 }
 @Test fun bridgeChecksHeaderBeforePublishingOrAcceptingCommands(){
  val hub=CollabSessions(vm,archive)
  val relay=Relay()
  val session=checkNotNull(hub.create(url,relay,expectedSession="expected"))
  relay.welcome("other")
  drain{session.phase==RemotePhase.Ended}
  check(!session.writable&&vm.chats.isEmpty())
 }
 @Test fun backgroundFlushAndMissingRoomPreserveHistoryWithoutExpiringTheLink(){
  val hub=CollabSessions(vm,archive)
  val relay=Relay()
  val s=join(hub,"stable",relay)
  val id=s.chat.id
  relay.entry("first");relay.entry("second")
  drain{s.chat.lines.size==2}
  hub.flushHistory()
  drain{runCatching{archive.rows(id).size==2}.getOrDefault(false)}
  check(s.reconnect())
  relay.listen.onClosing(relay.socket,4004,"missing")
  drain{s.phase==RemotePhase.Ended}
  check(!s.writable&&!s.archived&&s.hasLink)
  check(s.chat.lines.map{it.body}==listOf("first","second"))
  hub.forget(id)
  drain{folder.list().orEmpty().isEmpty()}
 }
 @Test fun byeRetainsOfflineCopyWithoutRoomLinkAndForgetDeletesIt(){
  val hub=CollabSessions(vm,archive)
  val relay=Relay()
  val s=join(hub,"stable",relay,pc="desktop")
  val id=s.chat.id
  relay.entry("private transcript")
  relay.send(json("t" to "bye","reason" to "done"))
  drain{s.archived}
  drain{runCatching{archive.rows(id).single().body=="private transcript"}.getOrDefault(false)}
  check(s.history&&!s.hasLink&&!vm.vault.has(id))
  check(vm.prefs.all.values.none{it.toString().contains("private transcript")})
  val restored=CollabSessions(vm,archive)
  val cached=restored.all.single()
  drain{cached.computer=="desktop"}
  check(cached.sessionId=="stable"&&cached.archived&&cached.chat.lines.isEmpty())
  restored.ensure(id)
  drain{cached.chat.lines.size==1}
  check(cached.chat.lines.single().body=="private transcript"&&!cached.writable)
  check(!cached.reconnect()&&vm.runs.isEmpty())
  restored.forgetComputer("desktop")
  drain{cached.computer==null&&runCatching{archive.header(id).computer==null}.getOrDefault(false)}
  check(archive.rows(id).single().body=="private transcript")
  restored.forget(id)
  drain{folder.list().orEmpty().isEmpty()}
  check(CollabSessions(vm,archive).all.isEmpty())
 }
}
