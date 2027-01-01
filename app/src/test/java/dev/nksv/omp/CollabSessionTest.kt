package dev.nksv.omp

import android.os.Looper
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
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
class CollabSessionTest{
 private val url="test_room_1122."+Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(48){it.toByte()})
 private val codec=CollabLink.parse(url)!!
 private inner class Relay:WebSocket.Factory{
  val frames=mutableListOf<JSONObject>()
  lateinit var listen:WebSocketListener
  lateinit var open:WebSocket
  override fun newWebSocket(request:Request,listener:WebSocketListener):WebSocket{
   listen=listener
   check(request.url.toString()=="https://my.omp.sh/r/test_room_1122?role=guest")
   open=object:WebSocket{
    override fun cancel(){}
    override fun close(code:Int,reason:String?)=true
    override fun queueSize()=0L
    override fun request()=request
    override fun send(text:String)=error("No plaintext frames")
    override fun send(bytes:ByteString):Boolean{frames+=codec.open(bytes.toByteArray());return true}
   }
   return open
  }
  fun deliver(frame:JSONObject)=listen.onMessage(open,codec.seal(frame).toByteString())
  fun welcome(read:Boolean=false){
   val frame=json("t" to "welcome","proto" to 3,"state" to json("isStreaming" to false),
    "header" to json("title" to "Desktop"),"entryCount" to 0,"readOnly" to read)
   listen.onMessage(open,codec.seal(frame).toByteString())
  }
 }
 private fun drain(done:()->Boolean){
  val main=shadowOf(Looper.getMainLooper())
  repeat(500){main.idle();if(done())return;Thread.sleep(4)}
  error("Timed out waiting for Collab")
 }
 @Test fun reconnectOnlyResendsHelloAndRechecksPermissions(){
  val vm=Pocket(RuntimeEnvironment.getApplication())
  val relay=Relay()
  val session=vm.collab.create(url,relay)!!
  try{
   relay.welcome()
   drain{session.writable}
   vm.open(session.chat)
   vm.updateDraft("once")
   vm.send()
   check(vm.runs.isEmpty()&&vm.draft.isEmpty()&&relay.frames.last().getString("text")=="once")
   relay.listen.onFailure(relay.open,IOException("link lost"),null)
   drain{session.phase==RemotePhase.Retry}
   vm.updateDraft("keep this")
   vm.send()
   check(vm.draft=="keep this")
   shadowOf(Looper.getMainLooper()).idleFor(1010,TimeUnit.MILLISECONDS)
   drain{relay.frames.size==3}
   relay.welcome(true)
   drain{session.phase==RemotePhase.Live}
   vm.stop();vm.send()
   check(vm.draft=="keep this"&&!session.writable)
   val saved=checkNotNull(session.recoverable)
   check(!session.recover(saved)&&vm.draft=="keep this")
   vm.updateDraft("")
   check(session.recover(saved)&&vm.draft=="once"&&session.recoverable==null)
   check(relay.frames.map{it.getString("t")}==listOf("hello","prompt","hello"))
  }finally{session.disconnect()}
 }
 @Test fun targetingGuardsTheSourceAndNeverCombinesTwoDrafts(){
  val vm=Pocket(RuntimeEnvironment.getApplication())
  val relay=Relay()
  val session=vm.collab.create(url,relay)!!
  try{
   relay.welcome();drain{session.writable}
   val source=vm.active
   val original=source.id
   vm.open(session.chat)
   vm.updateDraft("unrelated")
   vm.open(source)
   val epoch=session.generation
   vm.updateDraft("local")
   check(!vm.collab.forward(original,"outdated",session,epoch))
   check(!vm.collab.forward(original,"local",session,epoch-1))
   vm.attachments=listOf(Attachment("local.txt"))
   check(!vm.collab.forward(original,"local",session,epoch))
   vm.attachments=emptyList()
   check(vm.collab.forward(original,"local",session,epoch))
   check(vm.draft=="unrelated"&&vm.active.id==session.chat.id)
   check(relay.frames.size==2&&relay.frames.last().getString("text")=="local")
   check(!vm.collab.forward(original,"local",session,epoch))
   relay.deliver(json("t" to "error","message" to "prompt rejected"))
   drain{session.recoverable!=null}
   val failed=checkNotNull(session.recoverable)
   check(!session.recover(failed)&&vm.draft=="unrelated")
   vm.newChat()
   check(!session.recover(failed)&&vm.draft.isEmpty())
   vm.open(session.chat)
   vm.updateDraft("")
   check(session.recover(failed)&&vm.draft=="local")
   check(relay.frames.size==2)
  }finally{session.disconnect()}
 }

 @Test fun onlyThisGuestsLiveEchoConfirmsDelivery(){
  val vm=Pocket(RuntimeEnvironment.getApplication())
  val relay=Relay()
  val session=vm.collab.create(url,relay)!!
  try{
   relay.welcome();drain{session.writable}
   val name=relay.frames.first().getString("name")
   vm.open(session.chat)
   vm.updateDraft("delivered")
   vm.send()
   vm.updateDraft("uncertain")
   vm.send()
   fun echo(author:String,body:String)=relay.deliver(json("t" to "entry","entry" to json(
    "type" to "custom_message","customType" to "collab-prompt","id" to uuid(),
    "details" to json("from" to author),"content" to body)))
   echo(name,"delivered")
   echo("someone else","uncertain")
   relay.deliver(json("t" to "error","message" to "delivery failure"))
   drain{session.notice=="delivery failure"}
   val saved=checkNotNull(session.recoverable)
   check(saved.text=="uncertain")
   session.dismiss(saved)
   check(session.recoverable==null&&vm.draft.isEmpty()&&relay.frames.size==3)
  }finally{session.disconnect()}
 }

 @Test fun remoteTextPhotosAndLateDictationStayInTheirOwnInMemoryDraft(){
  val vm=Pocket(RuntimeEnvironment.getApplication())
  val relay=Relay()
  val session=vm.collab.create(url,relay)!!
  try{
   relay.welcome();drain{session.writable}
   vm.collab.finishJoin(session,url,false,false,null,null)
   val local=vm.active
   val id=session.chat.id
   vm.updateDraft("local")
   vm.open(session.chat)
   vm.updateDraft("private")
   val image=Attachment("private.jpeg",true)
   vm.attachments=listOf(image)
   vm.open(local)
   check(vm.draft=="local"&&vm.attachments.isEmpty())
   check(vm.appendDictation(id,"voice"))
   check(vm.prefs.getString("draft."+local.id,null)=="local")
   check(!vm.prefs.contains("draft.$id")&&!vm.prefs.contains("draftFiles.$id"))
   vm.open(session.chat)
   check("private" in vm.draft&&"voice" in vm.draft&&vm.attachments==listOf(image))
   vm.open(local)
   vm.remove(session.chat)
   vm.open(session.chat)
   check(vm.draft.isEmpty()&&vm.attachments.isEmpty())
  }finally{session.disconnect()}
 }
}
