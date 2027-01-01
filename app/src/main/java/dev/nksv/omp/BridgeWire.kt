package dev.nksv.omp

import android.util.JsonReader
import android.util.JsonToken
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import org.json.JSONObject

internal class BridgeFailure(val code:String):Exception(code)

private const val prefix="bivak://pair/v1#"
private const val maxAnswer=96*1024
private val random=SecureRandom()
private val instanceId=Regex("[a-z0-9][a-z0-9-]{7,63}")
private val modes=setOf("view","control")
internal fun encoded(bytes:ByteArray)=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
internal fun decoded(value:String):ByteArray{
 val bytes=Base64.getUrlDecoder().decode(value)
 require(encoded(bytes)==value)
 return bytes
}
private fun digest(bytes:ByteArray)=encoded(MessageDigest.getInstance("SHA-256").digest(bytes))
internal fun String.label(limit:Int):String{
 require(codePointCount(0,length)<=limit&&none{it.isISOControl()||it in '\u202a'..'\u202e'||it in '\u2066'..'\u2069'})
 return this
}

// Never expose the bearer token as an identifier in history or settings. The
// device identity stays stable across label changes but changes on re-pairing.
internal class BridgePair private constructor(val host:String,val name:String,private val code:String,raw:ByteArray){
 // The original preview subdomain was released. Never send even the
 // channel identifier to a new owner or forward it to a different relay.
 val retired=host.substringBefore(':').trimEnd('.').equals("bivak-relay.evart2006.workers.dev",ignoreCase=true)
 val id=digest("bivak:device:1:$host:".toByteArray()+raw)
 private val key=SecretKeySpec(raw,"AES")
 internal fun secret()=key.encoded.copyOf()
 internal fun forVault()=code
 internal fun request()=Request.Builder().url("wss://$host/v1/phone")
  .header("Authorization","Bearer "+digest(key.encoded)).build()

 internal fun seal(nonce:String,body:JSONObject):String{
  val cipher=Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(Cipher.ENCRYPT_MODE,key)
  check(cipher.iv.size==12)
  cipher.updateAAD("bivak:1:q:$nonce".toByteArray())
  val payload=cipher.iv+cipher.doFinal(body.toString().toByteArray())
  return "$nonce."+encoded(payload)
 }

 internal fun open(nonce:String,frame:String):JSONObject{
  require(frame.length<=maxAnswer&&frame.startsWith("$nonce."))
  val bytes=decoded(frame.substring(nonce.length+1))
  require(bytes.size>28)
  val cipher=Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
  cipher.updateAAD("bivak:1:a:$nonce".toByteArray())
  val clear=cipher.doFinal(bytes,12,bytes.size-12)
  return JSONObject(clear.decodeToString(throwOnInvalidSequence=true))
 }

 companion object{
  fun local(host:String,name:String,key:ByteArray):BridgePair{
   val data=json("v" to 1,"url" to "https://$host","name" to name,"key" to encoded(key))
   return requireNotNull(parse(prefix+encoded(data.toString().toByteArray())))
  }
  fun parse(raw:String):BridgePair?{
   if(raw.length !in 1..458||!raw.startsWith(prefix))return null
   return try{
    val data=decoded(raw.substring(prefix.length)).decodeToString(throwOnInvalidSequence=true)
    val fields=mutableMapOf<String,String>()
    // Pairing QR codes come from outside the application. Reject duplicate
    // names, ambiguous coercions, nested values, and trailing data.
    JsonReader(data.reader()).use{reader->
     reader.beginObject()
     while(reader.hasNext()){
      val field=reader.nextName()
      require(field in setOf("v","url","name","key")&&field !in fields)
      require(reader.peek()==if(field=="v")JsonToken.NUMBER else JsonToken.STRING)
      fields[field]=reader.nextString()
     }
     reader.endObject()
     require(reader.peek()==JsonToken.END_DOCUMENT&&fields["v"]=="1")
    }
    val url=fields.getValue("url")
    val origin=URI(url)
    val authority=requireNotNull(origin.rawAuthority)
    require(origin.host!=null&&origin.rawUserInfo==null&&url=="https://$authority")
    require(origin.port==-1||origin.port in 1..65535)
    require(authority.none{it.code>127||it=='%'}&&!authority.endsWith(':'))
    val key=decoded(fields.getValue("key"))
    val name=fields.getValue("name").label(48)
    require(name.isNotBlank()&&key.size==32)
    BridgePair(authority,name,raw,key)
   }catch(_:Exception){null}
  }
 }
}

internal data class BridgeRoom(
 val id:String,val generation:Long,val sessionId:String,val title:String,
 val project:String,val model:String,val busy:Boolean,val access:String
){
 init{
  require(instanceId.matches(id)&&generation>0&&sessionId.isNotBlank()&&access in modes)
 }
 internal fun request()=json("op" to "link","id" to id,"generation" to generation,"sessionId" to sessionId,"access" to access)
}

private fun JSONObject.string(key:String)=get(key) as String
internal fun bridgeRooms(answer:JSONObject):List<BridgeRoom>{
 answer.string("name").label(48)
 val rows=answer.getJSONArray("sessions")
 return List(rows.length()){i->
  val row=rows.getJSONObject(i)
  val generation=row.get("generation")
  require(generation is Int||generation is Long)
  val busy=row.get("busy")
  require(busy is Boolean||busy===JSONObject.NULL)
  BridgeRoom(row.string("id"),(generation as Number).toLong(),row.string("sessionId"),
   row.string("title").label(128),row.string("project").label(128),row.string("model").label(128),
   busy==true,row.string("access"))
 }
}

internal fun bridgeLink(answer:JSONObject,room:BridgeRoom):String{
 val url=answer.string("url")
 require(url.startsWith("https://"))
 val link=CollabLink.parse(url)?:throw BridgeFailure("invalid")
 // A view-only request must never silently yield a controller capability.
 if(link.writable!=(room.access=="control"))throw BridgeFailure("denied")
 return url
}

internal object BridgeClient {
 private val client by lazy{
  OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).followRedirects(false)
   .followSslRedirects(false).retryOnConnectionFailure(false).build()
 }
 suspend fun list(pair:BridgePair)=exchange(pair,json("op" to "list"),read=::bridgeRooms)
 suspend fun link(pair:BridgePair,room:BridgeRoom)=exchange(pair,room.request()){bridgeLink(it,room)}

 // One socket and one fresh correlation nonce per action. A closed socket,
 // timeout or cancellation never replays a link request.
 internal suspend fun <T> exchange(pair:BridgePair,query:JSONObject,factory:WebSocket.Factory=client,
   timeout:Long=25_000,read:(JSONObject)->T):T=withContext(Dispatchers.IO){
  try{
   if(pair.retired)throw BridgeFailure("retired")
   val nonce=encoded(ByteArray(16).also{random.nextBytes(it)})
   val message=pair.seal(nonce,query)
   require(message.length<=4096)
   val reply=CompletableDeferred<String>()
   val socket=factory.newWebSocket(pair.request(),object:WebSocketListener(){
    private fun fail(code:String){reply.completeExceptionally(BridgeFailure(code))}
    override fun onOpen(webSocket:WebSocket,response:Response){
     if(!webSocket.send(message))fail("offline")
    }
    override fun onMessage(webSocket:WebSocket,text:String){
     if(text.length>maxAnswer)fail("invalid") else reply.complete(text)
    }
    override fun onMessage(webSocket:WebSocket,bytes:ByteString)=fail("invalid")
    override fun onClosing(webSocket:WebSocket,code:Int,reason:String)=fail("offline")
    override fun onClosed(webSocket:WebSocket,code:Int,reason:String)=fail("offline")
    override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?)=fail(when(response?.code){
     401,403->"denied";429->"busy";else->"offline"
    })
   })
   val text=try{
    withTimeoutOrNull(timeout){reply.await()}?:throw BridgeFailure("offline")
   }finally{
    if(!reply.isCompleted||reply.isCancelled)socket.cancel() else socket.close(1000,null)
   }
   val answer=pair.open(nonce,text)
   if(answer.has("error"))throw BridgeFailure(when(val code=answer.string("error")){
    "stale","denied","offline","busy","expired","unavailable","occupied"->code
    else->"invalid"
   })
   read(answer)
  }catch(e:CancellationException){throw e}
   catch(e:BridgeFailure){throw e}
   catch(_:Exception){throw BridgeFailure("invalid")}
 }
}
