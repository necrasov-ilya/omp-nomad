package dev.nksv.omp

import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.EOFException
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
class OAuthControllerTest{
 private val route=LoginRoute("openai","openai-codex","ChatGPT",setOf("auth.openai.com"),"openai-codex-device")
 private fun frame(text:String,slot:LoginRoute=route)=checkNotNull(OAuthFrames(text.reader().buffered(),slot).next())

 @Test fun onlyTheFullHttpsAuthorizationUrlCanOpen(){
  val full="https://auth.openai.com/authorize?redirect_uri=http%3A%2F%2F127.0.0.1%3A1455&scope=a%20b"
  val request=frame("""{"type":"extension_ui_request","method":"open_url","url":"$full","launchUrl":"http://127.0.0.1:1455/launch","instructions":"Review the provider terms first"}""")
  check(oauthBrowserUrl(request.url,route.hosts)==full)
  check(request.instructions=="Review the provider terms first")
  for(link in listOf("http://auth.openai.com/authorize","https://auth.openai.com.evil.example/",
    "https://evil.example@auth.openai.com/","https://auth.openai.com@evil.example/",
    "https://auth.openai.com:8080/","https://auth.openai.com\\@evil.example/",
    "https://auth.openai.com%2Fevil.example/","http://127.0.0.1:1455/launch","zcode://callback")){
   check(oauthBrowserUrl(link,route.hosts)==null)
  }
 }

 @Test fun onlyRiskWarningsCanPrecedeTheBrowserAndSecretsAreNeverPrompts(){
  val title="Provider: use at your own risk\n\nAccount access may be restricted.\n\nType \"yes\" to accept the risk and continue"
  val warning=frame(json("type" to "extension_ui_request","method" to "input","title" to title,"placeholder" to "yes").toString())
  check(warning.prompt(false)==title)
  val manual=frame("""{"type":"extension_ui_request","method":"input","title":"Paste the full redirect URL"}""")
  check(runCatching{manual.prompt(false)}.isFailure)
  check(manual.prompt(true)=="Paste the full redirect URL")
  val secret=frame("""{"type":"extension_ui_request","method":"input","secret":true,"title":"Password"}""")
  check(runCatching{secret.prompt(true)}.isFailure)
 }

 @Test fun browserLoginAlsoFindsStoredKeysAndNeverAcceptsAnotherProvider(){
  val router=LoginRoute("openrouter","openrouter","OpenRouter",setOf("openrouter.ai"))
  val account="""{"type":"response","data":{"accounts":[{"type":"api_key","provider":"openrouter","credentialId":31}]}}"""
  check(frame(account,router).accounts==listOf(31L))
  assertThrows(IllegalStateException::class.java){frame(account)}
  val codex="""{"type":"response","data":{"accounts":[{"type":"oauth","provider":"openai-codex","credentialId":4294967300}]}}"""
  check(frame(codex).accounts==listOf(4294967300L))
  check(frame("""{"type":"response","data":{"signOutError":"grant not revoked"}}""").signOutFailed)
 }

 @Test fun chunkedCatalogueKeepsOnlyCanonicalModelsAcrossAUtf8Boundary(){
  val size=256*1024
  val start="""{"type":"response","id":"4","command":"get_available_models","success":true,"data":{"models":[{"provider":"openai","id":"shared"},"""
  val model="""{"provider":"openai-codex","id":"shared","name":""" + '"'
  val rest="""Модель","input":["text","image"],"contextWindow":128000,"thinking":{"efforts":["low","high"]}},{"provider":"openai-codex","id":"shared"},{"provider":"openai-codex-device","id":"other"}]}}"""
  val bytes=(start+" ".repeat(size-1-start.length-model.length)+model+rest+" ".repeat(size*3)).toByteArray()
  val count=(bytes.size+size-1)/size
  val lines=(0 until count).joinToString("\n"){i->
   val data=Base64.getEncoder().encodeToString(bytes.copyOfRange(i*size,minOf((i+1)*size,bytes.size)))
   """{"type":"rpc_chunk","chunkId":"catalogue","index":$i,"count":$count,"byteLength":${bytes.size},"data":"$data"}"""
  }
  check(frame(lines).models==listOf(Model(route.id,"shared","Модель",128000,listOf("low","high"),true)))
 }

 @Test fun truncatedOrInterleavedCataloguesFailClosed(){
  fun segment(index:Int,id:String)="""{"type":"rpc_chunk","chunkId":"$id","index":$index,"count":4,"byteLength":1048576,"data":"ew=="}"""
  val first=segment(0,"a")
  assertThrows(EOFException::class.java){frame(first)}
  for(second in listOf(segment(2,"a"),segment(1,"b"),"""{"type":"response"}""")){
   assertThrows(IllegalStateException::class.java){frame("$first\n$second")}
  }
  val stream=OAuthFrames(("""{"type":"ready","maxReassembledFrameBytes":800000}"""+"\n$first").reader().buffered(),route)
  stream.next()
  assertThrows(IllegalStateException::class.java){stream.next()}
 }
}
