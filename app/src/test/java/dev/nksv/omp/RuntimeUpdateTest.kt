package dev.nksv.omp

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class RuntimeUpdateTest{
 private fun manifest(version:String="19.8.16")=JSONObject("""{
  "tag_name":"v$version","prerelease":false,"draft":false,
  "assets":[{"name":"omp-linux-arm64"},{
   "name":"omp-linux-musl-arm64","state":"uploaded","size":359984656,
   "digest":"sha256:0646b942c046edb43e4660a54023c3923a12ad76460fa8319608ee25d62bcd66",
   "browser_download_url":"https://github.com/can1357/oh-my-pi/releases/download/v$version/omp-linux-musl-arm64"
  }]
 }""")
 private fun JSONObject.asset()=getJSONArray("assets").getJSONObject(1)

 @Test fun stableTagsAreOrderedNumerically(){
  val release=OmpRelease.parse(manifest(),GuestArch.ARM64)
  assertEquals(359984656L,release.size)
  assertTrue(release.newerThan("19.8.9"))
  assertTrue(release.newerThan("19.7.100"))
  assertFalse(release.newerThan("19.8.16"))
  assertFalse(release.newerThan("19.10.0"))
  assertFalse(release.newerThan("20.0.0"))
  for(tag in listOf("19.8.17-rc.1","19.08.17","19.8.17/extra","19.8.99999999999")){
   assertThrows(IllegalStateException::class.java){OmpRelease.parse(manifest(tag),GuestArch.ARM64)}
  }
  for(flag in listOf("draft","prerelease"))assertThrows(IllegalStateException::class.java){OmpRelease.parse(manifest().put(flag,true),GuestArch.ARM64)}
 }

 @Test fun incompleteOrAmbiguousMetadataIsRejected(){
  fun reject(change:(JSONObject)->Unit){
   val json=manifest()
   change(json.asset())
   assertThrows(IllegalStateException::class.java){OmpRelease.parse(json,GuestArch.ARM64)}
  }
  reject{it.remove("digest")}
  reject{it.put("digest",JSONObject.NULL)}
  reject{it.put("digest","sha256:"+"g".repeat(64))}
  reject{it.put("digest","sha512:"+"0".repeat(64))}
  reject{it.put("browser_download_url",it.getString("browser_download_url").replace("can1357","other"))}
  reject{it.put("state","starter")}
  reject{it.put("name","omp-linux-musl-x64")}
  for(size in listOf(0,-1,524.5,Long.MAX_VALUE))reject{it.put("size",size)}
  val duplicate=manifest()
  duplicate.getJSONArray("assets").put(duplicate.asset())
  assertThrows(IllegalStateException::class.java){OmpRelease.parse(duplicate,GuestArch.ARM64)}
 }

 @Test fun redirectsStayOnTheGithubAssetHost(){
  val host="release-assets.githubusercontent.com"
  assertEquals(host,assetRedirect("https://$host/github-production-release-asset/a?sig=123").host)
  for(address in listOf("http://$host/a","https://$host.evil.example/a","https://$host@evil.example/a","https://x@$host/a","https://$host:8080/a","file:///tmp/omp")){
   assertThrows(IllegalStateException::class.java){assetRedirect(address)}
  }
 }

 private fun arm64(byte:Int)=ByteArray(64).apply{
  byteArrayOf(127,69,76,70,2,1,1).copyInto(this)
  this[18]=183.toByte()
  this[63]=byte.toByte()
 }
 private fun release(data:ByteArray,version:String="19.8.16"):OmpRelease{
  val json=manifest(version)
  val hash=MessageDigest.getInstance("SHA-256").digest(data).joinToString(""){"%02x".format(it)}
  json.asset().put("digest","sha256:$hash").put("size",data.size)
  return OmpRelease.parse(json,GuestArch.ARM64)
 }
 private fun withInstallation(run:(File,File)->Unit){
  val root=Files.createTempDirectory("pocket-update").toFile()
  try{
   val live=File(root,"usr/local/bin/omp")
   live.parentFile!!.mkdirs()
   live.writeText("original")
   run(root,live)
  }finally{erase(root)}
 }

 @Test fun universalUsesOnly64BitFallbacks(){
  val legacy=arrayOf("armeabi-v7a","armeabi")
  assertEquals(GuestArch.ARM64,GuestArch.select("universal",legacy,"aarch64"))
  assertEquals(GuestArch.X64,GuestArch.select("universal",emptyArray(),"amd64"))
  assertEquals(GuestArch.X64,GuestArch.select("universal",arrayOf("x86_64"),"aarch64"))
  assertThrows(IllegalStateException::class.java){GuestArch.select("universal",legacy,"armv7l")}
 }

 @Test fun universalUsesThePreferredAbiAndChecksItsElfHeader()=withInstallation{root,_->
  val abis=arrayOf("x86_64","arm64-v8a")
  val arch=GuestArch.select("universal",abis)
  assertEquals(GuestArch.X64,arch)
  assertEquals(GuestArch.ARM64,GuestArch.select("universal",abis.reversedArray()))
  assertEquals(GuestArch.ARM64,GuestArch.select("arm64-v8a",abis))
  val data=arm64(1).apply{this[18]=62}
  val json=manifest()
  assertThrows(IllegalStateException::class.java){OmpRelease.parse(json,arch)}
  val x64=JSONObject(json.asset().toString().replace("musl-arm64","musl-x64"))
  json.getJSONArray("assets").put(x64)
  fun download(bytes:ByteArray){
   val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
   x64.put("size",bytes.size).put("digest","sha256:$hash")
   OmpRelease.parse(json,arch).save(bytes.inputStream(),File(root,"image")){}
  }
  download(data)
  assertArrayEquals(data,File(root,"image").readBytes())
  assertThrows(IllegalStateException::class.java){download(arm64(1))}
 }

 @Test fun corruptShortLongOrNonArm64DownloadsNeverLaunch()=withInstallation{root,live->
  val data=arm64(1)
  val official=release(data)
  val x64=arm64(1).apply{this[18]=62}
  val binary=OmpBinary(root)
  for(bytes in listOf(data.copyOf(63),data.copyOf(65),arm64(2),x64)){
   val published=if(bytes===x64)release(x64) else official
   assertThrows(IllegalStateException::class.java){
    binary.install(published,{},{consume->bytes.inputStream().use(consume)}){throw AssertionError("Unverified binary started")}
   }
   assertEquals("original",live.readText())
   assertEquals(BUNDLED_OMP,OmpBinary(root).recover())
  }
 }

 @Test fun failedProbeAndDowngradeKeepLastWorkingBinaryAcrossRestarts()=withInstallation{root,live->
  fun upgrade(version:String,bytes:ByteArray,probe:(String)->String){
   val release=release(bytes,version)
   OmpBinary(root).install(release,{},{consume->bytes.inputStream().use(consume)},probe)
  }
  val first=arm64(1)
  upgrade("19.8.16",first){path->
   val candidate=File(root,path.removePrefix("/"))
   assertTrue(candidate.canExecute())
   assertArrayEquals(first,candidate.readBytes())
   assertEquals("original",live.readText())
   "omp/19.8.16\n"
  }
  for(version in listOf("19.8.9","19.8.16")){
   assertThrows(IllegalStateException::class.java){upgrade(version,arm64(2)){throw AssertionError("Downgrade started")}}
  }
  assertThrows(IllegalStateException::class.java){upgrade("19.8.17",arm64(2)){"omp/19.8.170"}}
  assertThrows(IllegalStateException::class.java){upgrade("19.8.17",arm64(2)){error("Process timed out")}}
  assertEquals("19.8.16",OmpBinary(root).recover())
  assertArrayEquals(first,live.readBytes())
  val second=arm64(3)
  upgrade("19.8.17",second){"omp/19.8.17"}
  assertEquals("19.8.17",OmpBinary(root).recover())
  assertArrayEquals(second,live.readBytes())
 }
}
