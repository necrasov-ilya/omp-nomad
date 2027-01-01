package dev.nksv.omp

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONException
import java.net.*
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

class InstallErrorsTest{
 @Test fun noServerResponseOrShellOutputIsRendered(){
  val details=listOf(
   IllegalStateException("ackage):\n  required by: world[git]\n  jq (no such package):"),
   UnknownHostException("Unable to resolve host \"github.com\": No address associated with hostname"),
   IOException("HTTP 502 {\"token\":\"secret\"}"),
   JSONException("Unterminated string at byte 3 of {apiKey: secret}"),
   IllegalStateException("file not found /data/user/0/\n    at dev.nksv.omp()"),
   IOException("<html>sign in to this network</html>")
  )
  val original=Language.english
  try{
   for(english in listOf(false,true)){
    Language.english=english
    for(e in details)for(part in InstallPart.entries){
     val label=installError(e,part)
     assertTrue(label.length in 12..135)
     assertFalse(label.contains(Regex("""(?i)([<>{}\[\]/]|github.com|secret|ackage\)|\n|resolve host|HTTP|byte|jq )""")))
    }
   }
  }finally{Language.english=original}
 }
 @Test fun distinguishOfflineDiskAndIntegrityEvenWhenWrapped(){
  val part=InstallPart.Voice
  val issues=listOf(UnknownHostException(),SocketTimeoutException(),IOException("ENOSPC"),
   SSLHandshakeException("secret"),TinyAsrError(R.string.asr_invalid),TinyAsrError(R.string.asr_http,429))
  val messages=issues.map{installError(IOException("raw",it),part)}
  assertEquals(issues.size,messages.distinct().size)
  assertTrue(messages.first().contains("Hugging Face"))
  assertNotEquals(installError(IOException("Alpine index unavailable"),InstallPart.Packages),
   installError(IOException("Alpine signature error"),InstallPart.Packages))
 }
}
