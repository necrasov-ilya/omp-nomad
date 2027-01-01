package dev.nksv.omp

import java.io.IOException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class BridgeWireTest {
 private val raw=ByteArray(32){it.toByte()}
 private val aes=SecretKeySpec(raw,"AES")
 private val token="Yw3NKWbEM2aRElRIu7JbT_QSpJxzLbLIq8G4WBvXEN0"
 private val nonce="EBESExQVFhcYGRobHB0eHw"
 private val original=BridgeRoom("a1234567",1L,"s","Привет","","",false,"view")
 private fun encode(b:ByteArray)=Base64.getUrlEncoder().withoutPadding().encodeToString(b)
 private fun code(json:String)="bivak://pair/v1#"+encode(json.toByteArray())
 private fun pairing(url:String="https://relay.example",key:String=encode(raw),name:String="Илья")=
  code(json("v" to 1,"url" to url,"key" to key,"name" to name).toString())
 private val device get()=checkNotNull(BridgePair.parse(pairing()))

 @Test fun retiredPreviewIsReadableButNeverContactsTheOldAddress()=runBlocking{
  for(url in listOf("https://bivak-relay.evart2006.workers.dev","https://BIVAK-RELAY.evart2006.workers.dev:443")){
   val old=checkNotNull(BridgePair.parse(pairing(url)))
   check(old.retired)
   val factory=WebSocket.Factory{_,_->throw AssertionError("Should not connect")}
   val err=runCatching{BridgeClient.exchange(old,json("op" to "list"),factory){it}}.exceptionOrNull()
   check(err is BridgeFailure&&err.code=="retired")
  }
  check(!checkNotNull(BridgePair.parse(pairing("https://relay.bivak.workers.dev"))).retired)
 }

 @Test fun exactCodeOnlyAndNoCredentialsInUrlOrDeviceId(){
  val pair=device
  check(pair.host=="relay.example"&&pair.name=="Илья")
  val request=pair.request()
  check(request.url.toString()=="https://relay.example/v1/phone")
  check(request.header("Authorization")=="Bearer $token")
  check(pair.id!=token&&pair.id!=encode(raw)&&token !in pair.toString()&&encode(raw) !in pair.toString())
  check(BridgePair.parse(pairing(name="PC"))?.id==pair.id)
  check(BridgePair.parse(pairing("https://relay.example:8888"))!!.id!=pair.id)
  check(BridgePair.parse(pairing(key=encode(ByteArray(32))))!!.id!=pair.id)
  for(url in listOf("http://x","https://","https://x/","https://x/path","https://x?auth=y","https://name@x",
    "https://x#fragment","https://x:0","https://x:65536","https://x:","https://x\\y")){
   check(BridgePair.parse(pairing(url))==null)
  }
  val obj=String(Base64.getUrlDecoder().decode(pairing().substringAfter('#')))
  for(code in listOf(pairing()+"=",pairing()+" ",pairing().replace("pair/v1","pair/v2"),code(obj+"[]"),
    code("{\"v\":1,"+obj.drop(1)),code(obj.replace("\"v\":1","\"v\":\"1\"")),
    pairing(key=encode(raw)+"="),pairing(key=encode(ByteArray(31))),pairing(name="a".repeat(49)),
    pairing(name=" "),pairing(name="a\nb"),pairing(name="\u202eabc"))){
   check(BridgePair.parse(code)==null)
  }
 }

 @Test fun goV1AnswerIsBoundToDirectionAndPhoneNonce(){
  val reply="$nonce.ODk6Ozw9Pj9AQUJDB17MEeWFpLnFxsSq2VlMkOsAWjdVS06g80VTJeUqHcLvr9-t1Np3F40jn_BZT3izUjEEGa4jGeDzfVdcdOpN0nEA-fG9ygh_D2M_UwtYmdfzHWtR9ARzGxWbrVF4MWCkHPdiz-lbZM7R8HM6d_5cg1RcYWt_DKE0VrxW3wuRW8Pt4UcV9kCtrZZBDtYvDRb-zLbXhN7twfmWvTTMUMXclb2LXFUtmSxqZci3VQ"
  val pair=device
  val answer=pair.open(nonce,reply)
  check(answer.getString("name")=="Илья"&&bridgeRooms(answer)==listOf(original))
  val empty=pair.open(nonce,"$nonce.LC0uLzAxMjM0NTY3Kd9Ldw_0xvYUhfyFeYwFc_cmCr8DFlTGOgbhviH-xf9xtiwyjhixnl7XUtb4YIYz")
  check(bridgeRooms(empty).isEmpty())
  val wrongDirection="$nonce.ICEiIyQlJicoKSorqRjJAE6iOGJzDzbsvOLr6teemU6RCDRbd8k3_9E"
  for(frame in listOf(reply.replaceFirst(nonce,"A".repeat(22)),reply.dropLast(4)+"AAAA",wrongDirection)){
   check(runCatching{pair.open(nonce,frame)}.isFailure)
  }
  check(runCatching{pair.open("A".repeat(22),reply.replaceFirst(nonce,"A".repeat(22)))}.isFailure)
  for((key,value) in listOf("busy" to "true","id" to "-invalid","generation" to 0,"generation" to 1.5,
    "sessionId" to "","access" to "owner")){
   val copy=JSONObject(answer.toString())
   copy.getJSONArray("sessions").getJSONObject(0).put(key,value)
   check(runCatching{bridgeRooms(copy)}.isFailure)
  }
 }

 private inner class Relay(private val reply:(JSONObject)->JSONObject?):WebSocket.Factory{
  var cancelled=false
  var closed=false
  val sent=CompletableDeferred<Unit>()
  val nonces=mutableListOf<String>()
  var httpError:Int?=null
  override fun newWebSocket(request:Request,listener:WebSocketListener):WebSocket{
   val ws=object:WebSocket{
    override fun cancel(){cancelled=true}
    override fun close(code:Int,reason:String?):Boolean{closed=true;return true}
    override fun queueSize()=0L
    override fun request()=request
    override fun send(bytes:ByteString)=error("Unexpected binary message")
    override fun send(text:String):Boolean{
     val n=text.substringBefore('.')
     check(n.length==22&&Base64.getUrlDecoder().decode(n).size==16&&n !in nonces)
     nonces+=n
     val frame=Base64.getUrlDecoder().decode(text.substringAfter('.'))
     val cipher=Cipher.getInstance("AES/GCM/NoPadding")
     cipher.init(Cipher.DECRYPT_MODE,aes,GCMParameterSpec(128,frame,0,12))
     cipher.updateAAD("bivak:1:q:$n".toByteArray())
     val query=JSONObject(String(cipher.doFinal(frame,12,frame.size-12)))
     sent.complete(Unit)
     val answer=reply(query)?:return true
     cipher.init(Cipher.ENCRYPT_MODE,aes)
     cipher.updateAAD("bivak:1:a:$n".toByteArray())
     listener.onMessage(this,"$n."+encode(cipher.iv+cipher.doFinal(answer.toString().toByteArray())))
     listener.onClosing(this,1000,"Done")
     return true
    }
   }
   val response=Response.Builder().protocol(Protocol.HTTP_1_1).code(httpError?:101).message("").request(request).build()
   if(httpError==null)listener.onOpen(ws,response) else listener.onFailure(ws,IOException("Private relay failure"),response)
   return ws
  }
 }

 @Test fun roomLinksCheckSessionGenerationAndPermission()=runBlocking{
  val prefix="https://my.omp.sh/#test_room_1122."
  val view=prefix+encode(raw)
  val control=prefix+encode(ByteArray(48))
  val relay=Relay{q->
   check(q.length()==5&&q.getString("op")=="link"&&q.getString("id")==original.id)
   check(q.getLong("generation")==1L&&q.getString("sessionId")=="s"&&q.getString("access")=="view")
   json("url" to view)
  }
  repeat(2){check(BridgeClient.exchange(device,original.request(),relay){bridgeLink(it,original)}==view)}
  check(relay.nonces.size==2&&relay.closed&&!relay.cancelled)
  for(room in listOf(original,original.copy(access="control"))){
   val wrong=if(room.access=="view")control else view
   val result=runCatching{BridgeClient.exchange(device,room.request(),Relay{json("url" to wrong)}){bridgeLink(it,room)}}
   check((result.exceptionOrNull() as BridgeFailure).code=="denied")
  }
 }

 @Test fun cancellationTimeoutAndOfflineNeverReplay()=runBlocking{
  val query=json("op" to "list")
  val silent=Relay{null}
  val job=launch{BridgeClient.exchange(device,query,silent,read=::bridgeRooms)}
  withTimeout(3000){silent.sent.await()}
  job.cancelAndJoin()
  check(silent.cancelled&&silent.nonces.size==1)
  suspend fun failure(relay:Relay,expected:String){
   val caught=runCatching{BridgeClient.exchange(device,query,relay,timeout=200,read=::bridgeRooms)}.exceptionOrNull()
   check(caught is BridgeFailure&&caught.code==expected&&caught.cause==null)
  }
  val slow=Relay{null}
  failure(slow,"offline")
  check(slow.cancelled&&slow.nonces.size==1)
  for((status,expected) in listOf(401 to "denied",429 to "busy",503 to "offline")){
   failure(Relay{null}.also{it.httpError=status},expected)
  }
  for(code in listOf("offline","busy","denied","stale"))failure(Relay{json("error" to code)},code)
  failure(Relay{json("error" to "private server message")},"invalid")
  failure(Relay{json("error" to "a".repeat(96*1024))},"invalid")
 }

 @Test fun pairingsStayInVaultAndFailedWritesDoNotPublishOrLoseThem(){
  val keys=mutableMapOf<String,String>()
  var locked=false
  var readonly=false
  fun open()=BridgeDevices({check(!locked);keys[it].orEmpty()},{id,data->
   check(!readonly)
   if(data.isBlank())keys.remove(id) else keys[id]=data
  })
  val stored=open()
  stored.save(device)
  stored.save(BridgePair.parse(pairing(name="Laptop"))!!)
  check(keys.size==1&&open().all.single().name=="Laptop")
  val extra=BridgePair.parse(pairing(key=encode(ByteArray(32))))!!
  readonly=true
  check(runCatching{stored.save(extra)}.exceptionOrNull() is BridgeFailure)
  check(stored.all.size==1)
  readonly=false
  locked=true
  val lockedView=open()
  check(lockedView.all.isEmpty()&&runCatching{lockedView.save(extra)}.exceptionOrNull() is BridgeFailure)
  locked=false
  lockedView.save(extra)
  check(open().all.map{it.id}==listOf(extra.id,device.id))
  lockedView.remove(extra.id)
  check(open().all.single().id==device.id)
  lockedView.remove(device.id)
  check(keys.isEmpty())
 }
}
