package dev.nksv.omp

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class BridgeInviteTest{
 private val host="relay.bivak.workers.dev"
 private val point="BGsX0fLhLEJH-Lzm5WOkQPJ3A32BLeszoPShOUXYmMKWT-NC4v4af5uO5-tKfA-eFivOM1drMV7Oy7ZAaDe_UfU"
 private val other="BHzyexiNA09-ilI4AwS1GsPAiWnid_IbNaYLSPxHZpl4B3dVENuO0EApPZrGn3Qw27p9reY86YIpngS3nSJ4c9E"
 private fun qr(domain:String=host):String{
  val raw=json("v" to 2,"url" to "https://$domain","name" to "Mac","expires" to 220L,
   "key" to encoded(ByteArray(32){it.toByte()}),"public" to point)
  return "bivak://pair/v2#"+encoded(raw.toString().toByteArray())
 }
 @Test fun goApprovalAndAndroidDeriveTheSameKey(){
  val code=qr()
  val matrix=QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,768,768)
  val y=ByteArray(768*768){if(matrix[it%768,it/768])0 else 255.toByte()}
  check(QrCodeDecoder().camera(ByteBuffer.wrap(y),768,768,768,1)==code)
  val invite=checkNotNull(BridgeInvite.parse(code))
  val ec=KeyFactory.getInstance("EC")
  val params=(KeyPairGenerator.getInstance("EC").run{initialize(ECGenParameterSpec("secp256r1"));generateKeyPair()}.public as ECPublicKey).params
  val raw=decoded(other)
  val xy=ECPoint(BigInteger(1,raw.copyOfRange(1,33)),BigInteger(1,raw.copyOfRange(33,65)))
  val keys=KeyPair(ec.generatePublic(ECPublicKeySpec(xy,params)),ec.generatePrivate(ECPrivateKeySpec(BigInteger.valueOf(2L),params)))
  val claim=invite.start("Phone",100,keys)
  check(claim.query.getString("public")==other&&claim.pin=="338308")
  check(runCatching{claim.verify(json("approved" to true))}.isFailure)
  val confirmed=claim.verify(json("approved" to true,"proof" to "ZG8v7dP8KpAY4HYHrvhJnAOF1D4B9OEyUIijYqoQ6Zw"))
  check(encoded(confirmed.secret())=="CFRNB7t8BPiVHam7LPVTDEy8lrGVpxgTANspTgGf4DI")
  check(confirmed.id!=invite.channel.id&&BridgePair.parse(confirmed.forVault())?.id==confirmed.id)
  check(BridgeInvite.parse(confirmed.forVault())==null)
  check(BridgeInvite.parse(qr("relay.example.org"))==null)
  check(runCatching{invite.start("Phone",220)}.exceptionOrNull() is BridgeFailure)
 }
 @Test fun cacheSurvivesNavigationAndHistoryUsesTheDesktopIdentity()=runBlocking{
  var now=100L
  var reads=0
  val pc=BridgePair.local(host,"Mac",ByteArray(32))
  val sid="61dd16aa-533e-4c7f-b9bc-a51be2777abc"
  val row=json("id" to "instance1","generation" to 2,"title" to "Demo","project" to "Folder","model" to "OMP",
   "busy" to false,"sessionId" to sid,"access" to "control")
  val saved=json("title" to "Other","project" to "Folder","model" to "OMP","busy" to false,
   "sessionId" to "13f766e0-0ca2-4c29-94a9-6dc41eb35421")
  val data=json("name" to "Mac","project" to "Folder","canCreate" to true,
   "sessions" to JSONArray().put(row).put(row),"history" to JSONArray().put(row).put(saved))
  val directory=BridgeDirectory({now}){_,request->
   check(request.getString("op")=="list")
   reads++;yield();data
  }
  val results=List(5){async{directory.refresh(pc)}}.awaitAll()
  check(reads==1&&results.first().rooms.single().sessionId==sid&&results.first().history.single().title=="Other")
  check(directory.refresh(pc).canCreate&&reads==1)
  now+=31000L
  directory.refresh(pc)
  check(reads==2)
  directory.forget(pc.id)
  check(directory[pc].catalog==null)
 }
}
