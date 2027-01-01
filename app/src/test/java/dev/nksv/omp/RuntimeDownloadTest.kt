package dev.nksv.omp

import org.json.JSONObject
import org.junit.Test
import java.io.*
import java.net.*
import java.nio.file.Files
import java.security.MessageDigest
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class RuntimeDownloadTest {
 private val data="pinned-musl-binary".toByteArray()
 private val pin=RuntimePin(data.size.toLong(),MessageDigest.getInstance("SHA-256").digest(data).joinToString(""){"%02x".format(it)})
 private val arch=GuestArch.ARM64
 private val location="https://release-assets.githubusercontent.com/private?sig=secret"
 private val stencil="https://storage.r2.cloudflarestorage.com/release?sig=secret"
 private val mirror=runtimeMirror("owner/bivak",arch,"0.2.0",false)!!
 private fun metadata(download:String=stencil)=JSONObject()
  .put("build",JSONObject().put("version",BUNDLED_OMP))
  .put("file",JSONObject().put("name",arch.asset).put("size",pin.size).put("sha256",pin.digest))
  .put("download",download).toString()

 private inner class Reply(url:URL,val status:Int=200,val body:ByteArray=data,
   val size:Long=body.size.toLong(),val type:String="application/octet-stream",
   val redirect:String?=null,val range:String?=null):HttpsURLConnection(url){
  override fun getResponseCode()=status
  override fun getInputStream()=body.inputStream()
  override fun getHeaderField(name:String?)=when(name){"Location"->redirect;"Content-Range"->range;else->null}
  override fun getContentType()=type
  override fun getContentLengthLong()=size
  override fun getCipherSuite()="test"
  override fun getLocalCertificates():Array<Certificate>?=null
  override fun getServerCertificates():Array<Certificate> = emptyArray()
  override fun usingProxy()=false
  override fun connect(){}
  override fun disconnect(){}
 }
 private fun folder(test:(File,File)->Unit){
  val root=Files.createTempDirectory("runtime-transfer").toFile()
  try{test(root,File(root,"omp"))}finally{root.deleteRecursively()}
 }
 private fun download(root:File,target:File,mirror:String?=null,route:(URL)->Reply){
  RuntimeDownloads(route,{}).omp(root,target,arch,pin,919062630L,mirror){}
  check(target.readBytes().contentEquals(data))
 }

 @Test fun previewDoesNotAskForUnpublishedReleases(){
  check(runtimeMirror("owner/bivak",arch,"0.2.0-preview",false)==null)
  check(runtimeMirror("owner/bivak",arch,"0.2.0",true)==null)
  check(mirror.endsWith("v0.2.0/omp-linux-musl-arm64.gz"))
 }

 @Test fun failureResolvingGitHubUsesAssetApiAndRenewsRangeOnRedirect()=folder{root,target->
  val api=Reply(URL("https://api.github.com/"),302,redirect=location)
  val binary=Reply(URL(location),206,data.copyOfRange(5,data.size),range="bytes 5-${data.lastIndex}/${data.size}")
  File(root,pin.digest).writeBytes(data.copyOf(5))
  download(root,target){url->
   when(url.host){
    "github.com"->throw UnknownHostException(url.host)
    "api.github.com"->{check(url.path.endsWith("/releases/assets/919062630"));api}
    else->{check(url.toString()==location);binary}
   }
  }
  check(api.getRequestProperty("Accept")=="application/octet-stream")
  check(listOf(api,binary).all{!it.instanceFollowRedirects&&it.getRequestProperty("Range")=="bytes=5-"})
 }

 @Test fun interruptedBodyResumesViaOfficialBuildWhenAssetIdIsStale()=folder{root,target->
  val binary=Reply(URL(stencil),206,data.copyOfRange(6,data.size),range="bytes 6-${data.lastIndex}/${data.size}")
  download(root,target){url->
   when(url.host){
    "github.com"->Reply(url,body=data.copyOf(6),size=pin.size)
    "api.github.com"->Reply(url,404)
    "build.stencil.so"->{
     check(url.path.endsWith("/$BUNDLED_OMP/linux-musl-arm64"))
     Reply(url,body=metadata().toByteArray(),type="application/json")
    }
    else->{check(url.toString()==stencil);binary}
   }
  }
  check(binary.getRequestProperty("Range")=="bytes=6-")
 }

 @Test fun rejectsWrongMetadataWithoutLeakingSignedLocations(){
  for(text in listOf(metadata("http://build.stencil.so/?sig=secret"),metadata("https://build.stencil.so.example.org/?sig=secret"),
   metadata("https://user@build.stencil.so/file?sig=secret"),metadata().replace(arch.asset,"other"),
   metadata().replace(pin.digest,"bad"),metadata().replace(BUNDLED_OMP,"0"),metadata().dropLast(2))){
   val failure=runCatching{stencilLocation(text,arch,pin)}.exceptionOrNull()
   check(failure is ProtocolException&&!failure.stackTraceToString().contains("secret"))
  }
 }

 @Test fun stalePartialMirrorAndCorruptGzipBothFallBackToOriginal(){
  for(offline in listOf(false,true))folder{root,target->
   val gzip=File(root,pin.digest+".gz").apply{writeText("part")}
   download(root,target,mirror){url->
    if(url.toString()==mirror){
     if(offline)throw UnknownHostException(url.host)
     Reply(url,body="not gzip".toByteArray())
    }else{
     check(url.host=="github.com"&&url.path.endsWith("/${arch.asset}"))
     Reply(url)
    }
   }
   if(!offline)check(!gzip.exists())
  }
 }

 @Test fun badRangesAndJsonRepliesNeverReplaceAPartialFile()=folder{root,target->
  val partial=File(root,pin.digest).apply{writeBytes(data.copyOf(7))}
  val finalRequest=Reply(URL("https://github.com/"))
  var attempts=0
  download(root,target){url->
   check(partial.readBytes().contentEquals(data.copyOf(7)))
   when(++attempts){
    1->Reply(url,206,body=data.copyOfRange(7,data.size),range="bytes 3-${data.lastIndex}/${data.size}")
    2->Reply(url,type="application/json")
    3->Reply(url,body="{bad json".toByteArray())
    else->{check(url.host=="github.com");finalRequest}
   }
  }
  check(attempts==4&&finalRequest.getRequestProperty("Range")==null)
 }

 @Test fun corruptedCompleteOrPartialCacheCannotInstallUnverifiedBytes(){
  for(size in listOf(data.size,4))folder{root,target->
   File(root,pin.digest).writeBytes(ByteArray(size))
   var attempts=0
   download(root,target){url->
    if(size==4&&++attempts==1)
     Reply(url,206,data.copyOfRange(4,data.size),range="bytes 4-${data.lastIndex}/${data.size}")
    else Reply(url)
   }
  }
 }

 @Test fun alpineCanRecoverFromDnsFailureAndRangeRefusal()=folder{root,target->
  target.writeBytes(data.copyOf(4))
  var attempts=0
  RuntimeDownloads({url->
   check(url.protocol=="https"&&url.path.endsWith("-x86_64.tar.gz"))
   when(++attempts){
    1->throw UnknownHostException(url.host)
    2->Reply(url,416)
    else->{check(!target.exists());Reply(url)}
   }
  },{}).alpine(target,GuestArch.X64,pin){}
  check(attempts==3&&target.readBytes().contentEquals(data))
 }

 @Test fun offlineRetryIsBoundedAndPreservesTheExistingPartial()=folder{root,target->
  val partial=File(root,pin.digest).apply{writeBytes(data.copyOf(5))}
  val hosts=mutableListOf<String>()
  val waits=mutableListOf<Long>()
  val http=RuntimeDownloads({url->hosts+=url.host;throw UnknownHostException(url.host)},{waits+=it})
  val failure=runCatching{http.omp(root,target,arch,pin,919062630L,null){}}.exceptionOrNull()
  check(failure is UnknownHostException&&waits.size==1&&waits.single() in 1..3000)
  check(hosts==listOf("github.com","api.github.com","build.stencil.so","github.com"))
  check(!target.exists()&&partial.readBytes().contentEquals(data.copyOf(5)))
 }

 @Test fun noSourceCanReplaceThePinnedDigest()=folder{root,target->
  val failure=runCatching{
   download(root,target){url->Reply(url,body=ByteArray(data.size))}
  }.exceptionOrNull()
  check(failure is IllegalStateException&&failure.message.orEmpty().contains("SHA-256"))
  check(!target.exists()&&!File(root,pin.digest).exists())
 }
}
