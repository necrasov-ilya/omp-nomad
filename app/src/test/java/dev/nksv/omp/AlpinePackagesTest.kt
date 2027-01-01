package dev.nksv.omp

import java.io.*
import java.net.*
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.*
import org.junit.Test

class AlpinePackagesTest {
 private fun tree(block:(File,File)->Unit){
  val root=Files.createTempDirectory("alpine-test").toFile()
  try{block(root,File(root,"scratch").apply{mkdir()})}finally{erase(root)}
 }
 private val json="""[
  {"name":"musl","version":"1.0-r0"},
  {"name":"libstdc++","version":"15.2.0-r5","download-url":"file:///work/main/aarch64/libstdc++-15.2.0-r5.apk"},
  {"name":"fd","version":"10.2.0-r0","download-url":"/work/community/aarch64/fd-10.2.0-r0.apk"}
 ]"""
 @Test fun resolvesSignedLocalRepositoriesBeforeInstall()=tree{root,scratch->
  val db=File(root,"lib/apk/db/installed")
  db.parentFile!!.mkdirs()
  db.writeText("P:musl\nV:1.0-r0\n")
  val got=ConcurrentHashMap.newKeySet<AlpineFile>()
  val stages=mutableListOf<Int>()
  val calls=mutableListOf<String>()
  installPackages(root,scratch,GuestArch.ARM64,listOf("libstdc++","fd"),true,{_,i->stages.add(i)},{got.add(it)}){args->
   assertEquals("v2 /work/main\nv2 /work/community\n",File(scratch,"repositories").readText())
   calls.add(args.first())
   check(got.containsAll(listOf(AlpineFile("APKINDEX.tar.gz","main"),AlpineFile("APKINDEX.tar.gz","community"))))
   if(args.first()=="query"){
    assertTrue("--world" in args&&"--recursive" in args)
    json
   }else{
    assertEquals(listOf("add","libstdc++","fd"),args)
    assertTrue(AlpineFile("libstdc++-15.2.0-r5.apk","main") in got)
    assertTrue(AlpineFile("fd-10.2.0-r0.apk","community") in got)
    assertEquals(4,got.size)
    "OK"
   }
  }
  assertEquals(listOf("query","add"),calls)
  assertEquals(listOf(0,1,2,4),stages)
 }
 @Test fun untrustedPathsAreNeverDownloaded(){
  for(name in listOf("../escape","a/b","a%2fb","a?b","https://evil","..","-X","x\nX")){
   assertThrows(IllegalArgumentException::class.java){AlpineFile("$name-1-r0.apk","main")}
  }
  assertThrows(IllegalArgumentException::class.java){AlpineFile("foo-1-r0.apk","../") }
  val row="""[{"name":"git","version":"1-r0","download-url":"http://evil.invalid/foo.apk"}]"""
  assertEquals(listOf(AlpineFile("git-1-r0.apk",null)),packagePlan(row,emptySet()))
 }
 @Test fun deviceUsesMatchingAbiAndOtherHttpsMirrorOnNetworkChange()=tree{_,root->
  val urls=mutableListOf<String>()
  val mirror=AlpineMirror(root,GuestArch.X64){url,f->
   urls+=url
   check(!f.exists())
   if(urls.size==1){f.writeText("broken");throw UnknownHostException()}
   f.writeText("archive")
  }
  mirror.download(AlpineFile("APKINDEX.tar.gz","main"))
  mirror.download(AlpineFile("ffmpeg-7.1-r0.apk","community"))
  assertEquals(3,urls.size)
  assertTrue(urls.all{it.startsWith("https://")&&it.contains("/x86_64/")})
  assertNotEquals(URL(urls[0]).host,URL(urls[1]).host)
  assertEquals(URL(urls[1]).host,URL(urls[2]).host)
  assertEquals("archive",File(root,"main/x86_64/APKINDEX.tar.gz").readText())
 }
 @Test fun simulatedTransactionSupportsUpdatesAndWhitespace(){
  val log="""( 1/35) Installing libstdc++ (15.2.0-r5)
   ( 2/35) Upgrading libgcc (15.2.0-r4 -> 15.2.0-r5)
   (35/35) Installing jq (1.8.1-r1)"""
  assertEquals(listOf("libstdc++-15.2.0-r5.apk","libgcc-15.2.0-r5.apk","jq-1.8.1-r1.apk"),
   transactionPlan(log).map{it.filename})
  assertThrows(IOException::class.java){transactionPlan("ERROR: world[git]")}
 }
 @Test fun interruptedTransferNeverCommits()=tree{root,scratch->
  var installed=false
  assertThrows(IOException::class.java){
   installPackages(root,scratch,GuestArch.ARM64,listOf("fd"),true,{_,_->},{
    if(it.filename.endsWith(".apk"))throw SocketTimeoutException()
   }){args->
    if(args.first()=="add")installed=true
    json
   }
  }
  assertFalse(installed)
 }
 @Test fun signatureFailureDoesNotRetryWithAWeakerCommand()=tree{root,scratch->
  val calls=mutableListOf<String>()
  val error=assertThrows(IOException::class.java){
   installPackages(root,scratch,GuestArch.ARM64,listOf("git"),true,{_,_->},{}){args->
    calls+=args.first()
    throw apkFailure("WARNING: opening /work/main: UNTRUSTED signature")
   }
  }
  assertEquals("Alpine signature error",error.message)
  assertEquals(listOf("query"),calls)
 }
 @Test fun diagnosticsOnStdoutTriggerLocalSimulationOnly()=tree{root,scratch->
  val calls=mutableListOf<String>()
  val got=ConcurrentHashMap.newKeySet<AlpineFile>()
  installPackages(root,scratch,GuestArch.X64,listOf("git"),true,{_,_->},{got.add(it)}){args->
   calls+=args.first()
   when{
    args.first()=="query"->"proot warning\n$json"
    "--simulate" in args->"(1/1) Installing git (2.54.1-r0)"
    else->{assertTrue(AlpineFile("git-2.54.1-r0.apk",null) in got);"OK"}
   }
  }
  assertEquals(listOf("query","add","add"),calls)
 }
 @Test fun deleteAvoidsNetwork()=tree{root,scratch->
  var removed=false
  installPackages(root,scratch,GuestArch.ARM64,listOf("npm"),false,{_,_->},{error("network")}){args->
   assertEquals("",File(scratch,"repositories").readText())
   assertEquals(listOf("del","npm"),args)
   removed=true
   "OK"
  }
  assertTrue(removed)
 }
 @Test fun rejectsCaptivePortalsTruncationAndOverruns(){
  val data=byteArrayOf(31,-117,4,5)
  fun copy(bytes:ByteArray,size:Long,limit:Long)=copyAlpineFile(bytes.inputStream(),ByteArrayOutputStream(),size,limit)
  copy(data,-1,8)
  assertThrows(IOException::class.java){copy("<html>".toByteArray(),-1,8)}
  assertThrows(IOException::class.java){copy(data,5,8)}
  assertThrows(IOException::class.java){copy(data,-1,3)}
 }
 @Test fun apkDiagnosticsKeepTheFirstFailurePrivate(){
  val tail="required by: world[git]\n".repeat(90)
  assertEquals("Alpine signature error",apkFailure("UNTRUSTED signature\n"+tail).message)
  assertEquals("Alpine index unavailable",apkFailure(tail).message)
  assertEquals("Not enough space",apkFailure("No space left on device\n"+tail).message)
 }
}
