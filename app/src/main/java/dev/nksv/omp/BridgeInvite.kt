package dev.nksv.omp

import android.util.JsonReader
import android.util.JsonToken
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

private const val invitePrefix="bivak://pair/v2#"
private fun mac(key:ByteArray,body:ByteArray):ByteArray=Mac.getInstance("HmacSHA256").run{
 init(SecretKeySpec(key,"HmacSHA256"))
 doFinal(body)
}

private fun BigInteger.coordinate()=toByteArray().let{
 require(signum()>=0&&bitLength()<=256)
 ByteArray(maxOf(0,32-it.size))+it.copyOfRange(maxOf(0,it.size-32),it.size)
}

internal class BridgeInvite private constructor(
 val channel:BridgePair,private val point:ByteArray,val expires:Long
){
 val name get()=channel.name
 val host get()=channel.host
 fun start(label:String,now:Long=System.currentTimeMillis()/1000,keys:KeyPair?=null):BridgeClaim{
  if(expires<=now||expires>now+150)throw BridgeFailure("expired")
  try{
   val generated=keys?:KeyPairGenerator.getInstance("EC").run{initialize(ECGenParameterSpec("secp256r1"));generateKeyPair()}
   val pub=generated.public as ECPublicKey
   val other=ECPoint(BigInteger(1,point.copyOfRange(1,33)),BigInteger(1,point.copyOfRange(33,65)))
   val peer=KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(other,pub.params))
   val shared=KeyAgreement.getInstance("ECDH").run{init(generated.private);doPhase(peer,true);generateSecret()}
   // The two HKDF-SHA256 blocks match crypto/hkdf on the desktop.
   val prk=mac(channel.secret(),shared)
   val info="bivak:pair:v2".toByteArray()
   val key=mac(prk,info+1.toByte())
   val pinBlock=mac(prk,key+info+2.toByte())
   val pin=((ByteBuffer.wrap(pinBlock).int.toLong() and 0xffffffffL)%1000000).toString().padStart(6,'0')
   val public=encoded(byteArrayOf(4)+pub.w.affineX.coordinate()+pub.w.affineY.coordinate())
   val safe=label.trim().filterNot{it.isISOControl()||it in '\u202a'..'\u202e'||it in '\u2066'..'\u2069'}.take(48).ifBlank{"Android"}
   return BridgeClaim(this,pin,json("op" to "claim","public" to public,"label" to safe),
    BridgePair.local(host,name,key),mac(key,"bivak:approved:v2".toByteArray()))
  }catch(_:Exception){throw BridgeFailure("invalid")}
 }
 companion object{
  fun parse(code:String):BridgeInvite?{
   if(!code.startsWith(invitePrefix)||code.length>1024)return null
   return try{
    val map=mutableMapOf<String,String>()
    JsonReader(decoded(code.removePrefix(invitePrefix)).decodeToString(throwOnInvalidSequence=true).reader()).use{r->
     r.beginObject()
     while(r.hasNext()){
      val k=r.nextName()
      require(k in setOf("v","url","name","key","public","expires")&&k !in map)
      require(r.peek()==if(k=="v"||k=="expires")JsonToken.NUMBER else JsonToken.STRING)
      map[k]=r.nextString()
     }
     r.endObject()
     require(r.peek()==JsonToken.END_DOCUMENT)
    }
    require(map["v"]=="2"&&map["url"]=="https://relay.bivak.workers.dev")
    val channel=BridgePair.local("relay.bivak.workers.dev",map.getValue("name"),decoded(map.getValue("key")))
    val point=decoded(map.getValue("public"))
    require(point.size==65&&point[0]==4.toByte())
    BridgeInvite(channel,point,map.getValue("expires").toLong())
   }catch(_:Exception){null}
  }
 }
}

internal class BridgeClaim(
 private val invite:BridgeInvite,val pin:String,internal val query:JSONObject,
 private val device:BridgePair,private val proof:ByteArray
){
 internal fun verify(answer:JSONObject):BridgePair{
  val bytes=runCatching{decoded(answer.getString("proof"))}.getOrNull()
  if(!answer.optBoolean("approved")||bytes==null||!MessageDigest.isEqual(bytes,proof))throw BridgeFailure("denied")
  return device
 }
 suspend fun await():BridgePair{
  val ms=invite.expires*1000-System.currentTimeMillis()
  if(ms<=0)throw BridgeFailure("expired")
  return try{BridgeClient.exchange(invite.channel,query,timeout=ms,read=::verify)}
  catch(e:BridgeFailure){if(System.currentTimeMillis()>=invite.expires*1000)throw BridgeFailure("expired") else throw e}
 }
}
