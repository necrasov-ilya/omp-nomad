package dev.nksv.omp

import java.io.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BootstrapTest {
 private fun tree(test:(File)->Unit){
  val root=Files.createTempDirectory("bivak-bootstrap").toFile()
  try{test(root)}finally{erase(root)}
 }
 private fun zip(data:ByteArray):InputStream{
  val stream=ByteArrayOutputStream()
  GZIPOutputStream(stream).use{it.write(data)}
  return stream.toByteArray().inputStream()
 }
 private fun tar(name:String,type:Char='0',data:String="",to:String=""):ByteArray{
  val payload=data.toByteArray()
  val block=ByteArray(512+((payload.size+511)/512)*512)
  name.toByteArray().copyInto(block)
  "0000755".toByteArray().copyInto(block,100)
  payload.size.toString(8).toByteArray().copyInto(block,124)
  block[156]=type.code.toByte()
  to.toByteArray().copyInto(block,157)
  payload.copyInto(block,512)
  return block
 }

 @Test fun rangeRequiresMatchingOffsetLengthAndLimit(){
  check(downloadRange(200,null,42,128,128)==(0L to 128L))
  check(downloadRange(206,"bytes 42-127/128",42,86,128)==(42L to 128L))
  for(range in listOf(null,"bytes 41-127/128","bytes 42-126/128","bytes 42-127/*","bytes 42-128/129")){
   check(runCatching{downloadRange(206,range,42,86,128)}.isFailure)
  }
  check(runCatching{downloadRange(200,null,0,129,128)}.isFailure)
  check(runCatching{downloadRange(206,"bytes 42-127/128",42,80,128)}.isFailure)
 }

 @Test fun mirrorVerifiedAgainstOriginalBytes()=tree{root->
  val file=File(root,"omp")
  val data=ByteArray(2*1024*1024){it.toByte()}
  val hash=MessageDigest.getInstance("SHA-256").digest(data).joinToString(""){"%02x".format(it)}
  val pin=RuntimePin(data.size.toLong(),hash)
  for(bad in listOf(pin.copy(size=1024),pin.copy(digest="0".repeat(64)),pin.copy(size=data.size+1L))){
   check(runCatching{unpackOmp(zip(data),file,bad)}.isFailure)
   check(!file.exists())
  }
  unpackOmp(zip(data),file,pin)
  assertArrayEquals(data,file.readBytes())
 }

 @Test fun archiveUsesEmptyStagingAndDefersAllSymlinks()=tree{root->
  val script="echo OMP".repeat(500)
  val tgz=zip(tar("./bin/",'5')+tar("./bin/sh",'2',to="/bin/busybox")+
   tar("./bin/busybox",data=script)+ByteArray(1024))
  extractAlpine(tgz,root)
  check(File(root,"bin/busybox").canExecute())
  check(File(root,"bin/busybox").readText()==script)
  check(Files.readSymbolicLink(File(root,"bin/sh").toPath()).toString()=="/bin/busybox")
  check(runCatching{extractAlpine(zip(ByteArray(512)),root)}.isFailure)
 }

 @Test fun archiveRejectsTraversalAndLinkParents(){
  for(path in listOf("../outside","usr/../outside","/outside",".//outside","usr//etc")){
   tree{root->check(runCatching{extractAlpine(zip(tar(path)+ByteArray(1024)),root)}.isFailure)}
  }
  tree{outer->
   val stage=File(outer,"stage").also{it.mkdir()}
   val tar=tar("bin",'2',to=outer.path)+tar("bin/escape",data="x")+ByteArray(1024)
   check(runCatching{extractAlpine(zip(tar),stage)}.isFailure)
   check(!File(outer,"escape").exists())
  }
 }

 @Test fun evictionNeverTouchesUserDataOrFollowsSymlinks()=tree{root->
  val cache=File(root,"cache").apply{mkdirs()}
  val stored=File(root,"project").apply{mkdirs()}
  val keep=File(stored,"main.kt").apply{writeText("source")}
  Files.createSymbolicLink(File(cache,"link").toPath(),stored.toPath())
  val old=File(cache,"old").apply{writeText("1234");setLastModified(2000)}
  val recent=File(cache,"new").apply{writeText("56789");setLastModified(5000)}
  assertEquals(9L,storageSize(cache))
  assertEquals(4L,evictCache(cache,5L,0L))
  check(!old.exists()&&recent.exists())
  assertEquals(5L,evictCache(cache,Long.MAX_VALUE,6000))
  assertEquals(0L,evictCache(File(cache,"link"),0L,Long.MAX_VALUE))
  check(keep.readText()=="source")
  assertEquals(setOf(StorageGroup.Temp,StorageGroup.Cache),StorageGroup.entries.filter{it.purgeable}.toSet())
 }

 @Test fun toolSelectionsReadOnlyExplicitWorldEntries()=tree{root->
  check(toolProfile("advanced")==ToolSet.entries.toSet())
  check(toolProfile("dev")==setOf(ToolSet.Python,ToolSet.Node))
  check(toolProfile("basic").isEmpty())
  check(toolProfile("bad; command").isEmpty())
  val world=File(root,"etc/apk/world")
  world.parentFile!!.mkdirs()
  world.writeText("bash\nnodejs\nnpm\npython3\n")
  check(installedToolsIn(root)==setOf(ToolSet.Node))
  world.appendText("py3-pip\n")
  check(installedToolsIn(root)==toolProfile("dev"))
 }

 // An optional developer check against the actual upstream archives, with no
 // network required and no dependency on large binaries in APK assets.
 @Test fun cachedAlpineImagesCanBeInstalledForBothAbis(){
  val cache=System.getenv("OMP_CACHE")?.let(::File)?:return
  val alpine=JSONObject(File("../tools/runtime.json").readText()).getJSONObject("alpine")
  GuestArch.entries.forEach{arch->
   val sha=alpine.getJSONObject("sha256").getString(arch.abi)
   val archive=File(cache,sha).listFiles()?.firstOrNull{it.name.endsWith(".tar.gz")}?:return@forEach
   RuntimePin(alpine.getJSONObject("bytes").getLong(arch.abi),sha).checkFile(archive)
   tree{root->
    archive.inputStream().use{extractAlpine(it,root)}
    check(File(root,"sbin/apk").canExecute())
    check(File(root,"bin/busybox").canExecute())
    check(File(root,"etc/ssl/certs/ca-certificates.crt").length()>0)
    check(File(root,"etc/apk/repositories").readText().contains("/community"))
    check(packageSizes(root).isNotEmpty())
   }
  }
 }
}
