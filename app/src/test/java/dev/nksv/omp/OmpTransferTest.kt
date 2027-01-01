package dev.nksv.omp

import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import okio.buffer
import java.io.*
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class OmpTransferTest{
 private val chunk=128*1024L
 private val data=ByteArray((chunk*24).toInt()+3){(it*19+it/791).toByte()}
 private val pin=RuntimePin(data.size.toLong(),MessageDigest.getInstance("SHA-256").digest(data).joinToString(""){"%02x".format(it)})
 private val github={URL("https://github.com/can1357/oh-my-pi/releases/download/v19.8.9/omp-linux-musl-arm64")}
 private val other={URL("https://test.r2.cloudflarestorage.com/omp")}
 private val events=ConcurrentLinkedQueue<OmpTransferProgress>()

 private fun folder(block:(File,File)->Unit){
  val root=Files.createTempDirectory("omp-ranges").toFile()
  try{block(File(root,pin.digest),File(root,"omp"))}finally{root.deleteRecursively()}
 }
 private fun transfer(raw:File,target:File,sources:List<()->URL> = listOf(github),
   fake:(Request,Int,Int)->Response){
  val client=OkHttpClient.Builder().addInterceptor{chain->
   val request=chain.request()
   check(request.url.isHttps&&request.header("Accept-Encoding")=="identity")
   val bounds=request.header("Range")?.removePrefix("bytes=")?.split('-')
   val start=bounds?.first()?.toInt()?:0
   val stop=bounds?.last()?.toInt()?.plus(1)?:data.size
   fake(request,start,stop)
  }.build()
  OmpTransfer(client,chunk,{}).install(raw,target,pin,sources){events.add(it)}
  check(target.readBytes().contentEquals(data)&&!raw.exists())
 }
 private fun reply(r:Request,start:Int,end:Int,code:Int=206,bytes:ByteArray=data.copyOfRange(start,end),
  range:String="bytes $start-${end-1}/${data.size}")=Response.Builder()
  .request(r).protocol(Protocol.HTTP_1_1).code(code).message("test")
  .apply{if(code==206)header("Content-Range",range)}
  .body(bytes.toResponseBody()).build()

 @Test fun resumesLegacyPrefixAndIndependentPiecesWithoutOverlappingWrites()=folder{raw,target->
  val active=AtomicInteger()
  val peak=AtomicInteger()
  raw.writeBytes(data.copyOfRange(0,4567))
  val cached=File(raw.parentFile,"${pin.digest}.part-$chunk")
  cached.writeBytes(data.copyOfRange(chunk.toInt(),2*chunk.toInt()))
  val starts=ConcurrentLinkedQueue<Int>()
  transfer(raw,target){r,a,b->
   check(a>=4567&&a!=chunk.toInt())
   val n=active.incrementAndGet()
   peak.updateAndGet{maxOf(it,n)}
   starts.add(a)
   Thread.sleep(22)
   active.decrementAndGet()
   reply(r,a,b)
  }
  check(!cached.exists()&&peak.get() in 2..16)
  check(events.first().done==chunk+4567L&&events.last().done==pin.size)
  check(events.all{it.total==pin.size&&it.done in 0..it.total})
  check(starts.count{it==4567}==2) // One probe and one actual part.
 }

 @Test fun droppedNetworkKeepsPartialPiecesAndNeverExposesTheExecutable()=folder{raw,target->
  val prefix=File(raw.parentFile,"${pin.digest}.part-0")
  val failure=runCatching{
   transfer(raw,target){r,a,b->
    if(b-a==96*1024||a==0)reply(r,a,b) else {
     val deadline=System.nanoTime()+2_000_000_000L
     while(prefix.length()<chunk&&System.nanoTime()<deadline)Thread.sleep(5)
     throw IOException("offline")
    }
   }
  }.exceptionOrNull()
  check(failure is IOException&&!target.exists())
  check(prefix.length()==chunk)
  transfer(raw,target){r,a,b->check(a>=chunk);reply(r,a,b)}
 }

 @Test fun switchesAwayFromAThrottledOriginAndResumesItsTail()=folder{raw,target->
  val resumed=ConcurrentLinkedQueue<Int>()
  val delayed=AtomicInteger()
  transfer(raw,target,listOf(github,other)){r,a,b->
   if(b-a==96*1024)Thread.sleep(15)
   else if(r.url.host=="github.com"&&b-a==chunk.toInt()){
    delayed.incrementAndGet()
    val body=object:ResponseBody(){
     override fun contentType():MediaType?=null
     override fun contentLength()=(b-a).toLong()
     private val content=object:okio.ForwardingSource(okio.Buffer().write(data,a,b-a)){
      override fun read(sink:okio.Buffer,byteCount:Long):Long{
       Thread.sleep(1350)
       return super.read(sink,minOf(byteCount,8192L))
      }
     }.buffer()
     override fun source()=content
    }
    return@transfer reply(r,a,b).newBuilder().body(body).build()
   }else if(a%chunk!=0L)resumed.add(a)
   reply(r,a,b)
  }
  check(delayed.get()>0&&resumed.isNotEmpty())
  check(events.any{it.speed>0})
 }

 @Test fun noByteRangeSupportUsesOneWholeDownloadAndSkipsTheOldPrefix()=folder{raw,target->
  raw.writeBytes(data.copyOfRange(0,789))
  val whole=AtomicInteger()
  transfer(raw,target){r,_,_->
   if(r.header("Range")==null)whole.incrementAndGet()
   reply(r,0,data.size,200)
  }
  check(whole.get()==1)
 }

 @Test fun rejectsWrongContentRangesAndCorruptPayloads()=folder{raw,target->
  val invalid=runCatching{
   transfer(raw,target){r,a,b->reply(r,a,b,range="bytes ${a+1}-${b-1}/${data.size}")}
  }.exceptionOrNull()
  check(invalid is IOException&&!target.exists())
  val corrupt=runCatching{
   transfer(raw,target){r,a,b->reply(r,a,b,bytes=ByteArray(b-a))}
  }.exceptionOrNull()
  check(corrupt is IllegalStateException&&!target.exists()&&!raw.exists())
 }

 @Test fun neverOpensAnUnknownOrInsecureLocation()=folder{raw,target->
  val calls=AtomicInteger()
  for(url in listOf("https://github.com.bad/","http://github.com/","https://guest@github.com/")){
   val failure=runCatching{
    transfer(raw,target,listOf({URL(url)})){r,a,b->calls.incrementAndGet();reply(r,a,b)}
   }.exceptionOrNull()
   check(failure is IOException&&!target.exists()&&calls.get()==0)
  }
 }

 @Test fun anOriginMayStopHonoringRangeAfterTheProbe()=folder{raw,target->
  val calls=AtomicInteger()
  transfer(raw,target){r,a,b->
   if(calls.getAndIncrement()==0)reply(r,a,b) else reply(r,0,data.size,200)
  }
  check(calls.get()>=3)
 }

 @Test fun apiRedirectIsResolvedOnceAndRequestsNeverLeaveTheAllowedHosts()=folder{raw,target->
  val api={URL("https://api.github.com/repos/can1357/oh-my-pi/releases/assets/919062630")}
  val lookups=AtomicInteger()
  transfer(raw,target,listOf(api)){r,a,b->
   if(r.url.host=="api.github.com"){
    check(r.header("Accept")=="application/octet-stream")
    lookups.incrementAndGet()
    reply(r,a,b,302).newBuilder().header("Location","https://release-assets.githubusercontent.com/omp?sig=test").build()
   }else{
    check(r.url.host=="release-assets.githubusercontent.com"&&r.url.query=="sig=test")
    reply(r,a,b)
   }
  }
  check(lookups.get()==1)
 }
}
