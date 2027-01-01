package dev.nksv.omp

import okhttp3.*
import java.io.*
import java.net.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

internal data class OmpTransferProgress(val done:Long,val total:Long,val speed:Long)

private const val PART=2*1024*1024L
private const val LANES=16
private const val RESERVE=64L*1024*1024

private fun ompClient()=OkHttpClient.Builder()
 .protocols(listOf(Protocol.HTTP_1_1))
 .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
 .connectTimeout(7,TimeUnit.SECONDS).readTimeout(9,TimeUnit.SECONDS)
 .callTimeout(50,TimeUnit.SECONDS).build()

private class SlowChannel:IOException("Slow OMP transfer")
private class BadRange:ProtocolException("Unexpected file size or byte range")
private class WholeFile(val url:URL):IOException()

private class Origin(val url:URL,var speed:Long){
 var active=0
 var failures=0
}
private data class Probe(val url:URL,val rate:Long,val ranges:Boolean)
private class Part(val file:File,val start:Long,val end:Long){
 val next get()=start+file.length()
 var attempts=0
}
private data class Result(val part:Part,val origin:Origin,val rate:Long,val failure:IOException?)

private class TransferMeter(initial:Long,val total:Long,val show:(OmpTransferProgress)->Unit){
 val bytes=AtomicLong(initial)
 private var at=System.nanoTime()
 private var previous=initial
 private var rate=0L
 fun tick(force:Boolean=false){
  val now=System.nanoTime()
  val elapsed=now-at
  if(!force&&elapsed<300_000_000L)return
  val done=bytes.get().coerceIn(0L,total)
  if(elapsed>0){
   val sample=(done-previous).coerceAtLeast(0L)*1_000_000_000L/elapsed
   rate=if(rate==0L)sample else (2*rate+sample)/3
  }
  show(OmpTransferProgress(done,total,if(done==total)0 else rate))
  at=now;previous=done
 }
}

// Each worker owns a disjoint, append-only piece. File lengths are the durable
// offsets, never a preallocated file's apparent size. Resume an interrupted assembly from the
// last contiguous byte, without fetching completed pieces again.
internal class OmpTransfer(
 private val client:OkHttpClient=ompClient(),
 private val chunk:Long=PART,
 private val retryDelay:()->Unit={Thread.sleep(1000)}
){
 private val calls=ConcurrentHashMap.newKeySet<Call>()

 fun install(raw:File,target:File,pin:RuntimePin,sources:List<()->URL>,show:(OmpTransferProgress)->Unit){
  require(chunk>0&&pin.size>0&&sources.isNotEmpty())
  check(!Files.isSymbolicLink(raw.toPath())&&!Files.exists(target.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
  if(raw.length()>pin.size)check(raw.delete())
  for(round in 0..1){
   if(raw.length()!=pin.size){
    val parts=parts(raw,pin)
    val missing=parts.sumOf{it.end-it.next}
    check(raw.parentFile!!.usableSpace>=missing+RESERVE){bi("Недостаточно места для загрузки","Not enough space to download")}
    val meter=TransferMeter(pin.size-missing,pin.size,show)
    meter.tick(true)
    if(missing>0)receive(sources,parts,meter)
    meter.tick(true)
    assemble(raw,parts)
   }
   show(OmpTransferProgress(pin.size,pin.size,0))
   try{pin.checkFile(raw)}catch(e:IllegalStateException){
    check(raw.delete())
    if(round==1)throw e
    continue
   }
   Files.move(raw.toPath(),target.toPath(),ATOMIC_MOVE)
   return
  }
 }

 private fun receive(sources:List<()->URL>,parts:List<Part>,meter:TransferMeter){
  // When a signed link expires or the active Android network changes, fetch
  // fresh locations once. Quiesce all writes before inspecting durable offsets.
  for(attempt in 0..1){
   val pool=Executors.newFixedThreadPool(LANES){r->Thread(r,"bivak-omp").apply{isDaemon=true}}
   val initial=meter.bytes.get()
   var wholeOnly:URL?=null
   try{
    transfer(pool,sources,parts,meter)
    return
   }catch(e:WholeFile){
    wholeOnly=e.url
   }catch(e:IOException){
    if(attempt==1||e is InterruptedIOException&&Thread.currentThread().isInterrupted||
      initial==meter.bytes.get())throw e
   }finally{
    pool.shutdownNow()
    calls.forEach{it.cancel()}
    check(pool.awaitTermination(12,TimeUnit.SECONDS)){"OMP transfer did not stop"}
    client.connectionPool.evictAll()
   }
   parts.forEach{it.attempts=0}
   val missing=parts.sumOf{it.end-it.next}
   meter.bytes.set(meter.total-missing)
   if(missing==0L)return
   if(wholeOnly!=null){
    whole(wholeOnly,parts,meter)
    return
   }
   retryDelay()
  }
 }

 private fun parts(raw:File,pin:RuntimePin):List<Part>{
  val parts=mutableListOf<Part>()
  var start=raw.length()
  while(start<pin.size){
   val end=min((start/chunk+1)*chunk,pin.size)
   val p=Part(File(raw.parentFile,"${pin.digest}.part-$start"),start,end)
   check(!Files.isSymbolicLink(p.file.toPath())&&(!p.file.exists()||p.file.isFile))
   if(p.next>end)check(p.file.delete())
   parts+=p
   start=end
  }
  return parts
 }

 private fun assemble(raw:File,parts:List<Part>){
  FileOutputStream(raw,true).use{out->
   for(p in parts){
    check(raw.length()==p.start&&p.next==p.end)
    p.file.inputStream().use{it.copyTo(out,131072)}
    out.fd.sync()
    check(p.file.delete())
   }
  }
 }

 private fun transfer(pool:ExecutorService,sources:List<()->URL>,parts:List<Part>,meter:TransferMeter){
  val first=parts.first{it.next<it.end}
  val start=first.next
  val stop=min(first.end,start+96*1024)
  val results=ExecutorCompletionService<Probe>(pool)
  val probes=sources.map{source->results.submit(Callable{
   val url=source()
   val since=System.nanoTime()
   try{
    request(url,start,stop,meter.total,probe=true){at,input->
     copy(input,null,stop-start,null)
     Probe(at,rate(stop-start,since),true)
    }
   }catch(e:WholeFile){Probe(e.url,0,false)}
  })}
  val candidates=mutableListOf<Probe>()
  var error:IOException=SocketTimeoutException()
  var deadline=System.nanoTime()+15_000_000_000L
  for(i in probes.indices){
   val f=results.poll((deadline-System.nanoTime()).coerceAtLeast(0),TimeUnit.NANOSECONDS)?:break
   try{
    val probe=f.get()
    candidates+=probe
    if(probe.ranges)deadline=min(deadline,System.nanoTime()+1_500_000_000L)
   }catch(e:ExecutionException){error=e.cause as? IOException?:throw e}
  }
  probes.forEach{it.cancel(true)}
  val origins=candidates.filter{it.ranges}.sortedByDescending{it.rate}
   .distinctBy{it.url.host}.map{Origin(it.url,it.rate)}
  if(origins.isNotEmpty()){
   parallel(pool,origins,parts,meter)
   return
  }
  for(candidate in candidates){
   try{
    whole(candidate.url,parts,meter)
    return
   }catch(e:IOException){error=e}
  }
  // One short retry after a handover. Never retry a signed URL indefinitely.
  retryDelay()
  val source=try{sources.first()()}catch(_:IOException){throw error}
  whole(source,parts,meter)
 }

 private fun parallel(pool:ExecutorService,origins:List<Origin>,parts:List<Part>,meter:TransferMeter){
  val waiting=ArrayDeque(parts.filter{it.next<it.end})
  val completed=ExecutorCompletionService<Result>(pool)
  var active=0
  var limit=4
  val deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(45)
  while(waiting.isNotEmpty()||active>0){
   while(waiting.isNotEmpty()&&active<limit){
    val available=origins.filter{it.failures<2}
    val best=available.maxOfOrNull{it.speed}?:break
    val origin=available.filter{it.speed>=best/5}.maxBy{it.speed/(1+it.active)}
    val part=waiting.removeFirst()
    val other=available.filter{it!==origin}.maxOfOrNull{it.speed/maxOf(1,it.active)}?:0L
    origin.active++;active++
    completed.submit(Callable{
     val start=part.next
     val since=System.nanoTime()
     try{
      request(origin.url,start,part.end,meter.total){_,input->
       FileOutputStream(part.file,true).use{output->
        copy(input,output,part.end-start,meter,other)
        output.fd.sync()
       }
      }
      Result(part,origin,rate(part.end-start,since),null)
     }catch(e:IOException){
      // A malformed or longer response must not be recorded as a complete chunk.
      if(part.next==part.end||e is BadRange){
       meter.bytes.addAndGet(start-part.next)
       RandomAccessFile(part.file,"rw").use{it.setLength(start-part.start)}
      }
      Result(part,origin,0,e)
     }
    })
   }
   if(System.nanoTime()>deadline)throw SocketTimeoutException()
   meter.tick()
   val future=completed.poll(200,TimeUnit.MILLISECONDS)?:continue
   val result=try{future.get()}catch(e:ExecutionException){throw e.cause?:e}
   val o=result.origin
   active--;o.active--
   if(result.failure!=null){
    if(result.failure is WholeFile)throw result.failure
    if(result.failure !is SlowChannel||origins.any{it!==o&&it.failures<2}){
     o.failures+=if(result.failure is SlowChannel||result.failure is ProtocolException)2 else 1
    }
    if(++result.part.attempts>=5||origins.none{it.failures<2})throw result.failure
    waiting.addFirst(result.part)
    limit=maxOf(2,limit/2)
   }else{
    o.speed=(o.speed+result.rate)/2
    if(o.failures<2)o.failures=0
    limit=min(LANES,limit+1)
   }
  }
 }

 private fun whole(url:URL,parts:List<Part>,meter:TransferMeter){
  request(url,null,meter.total,meter.total){_,input->
   var position=0L
   for(part in parts){
    // A server ignoring Range may only supply 200. Skip locally retained
    // prefixes and completed pieces, then verify the entire assembled file.
    val next=part.next
    copy(input,null,next-position,null,exact=false)
    if(next<part.end)FileOutputStream(part.file,true).use{output->
     copy(input,output,part.end-next,meter,exact=false,report=true)
     output.fd.sync()
    }
    position=part.end
   }
   if(input.read()!=-1)throw BadRange()
  }
 }

 private fun copy(input:InputStream,out:OutputStream?,size:Long,meter:TransferMeter?,
   alternative:Long=0,exact:Boolean=true,report:Boolean=false){
  val block=ByteArray(65536)
  val started=System.nanoTime()
  var read=0L
  while(read<size){
   if(Thread.currentThread().isInterrupted)throw InterruptedIOException()
   val count=input.read(block,0,min(size-read,block.size.toLong()).toInt())
   if(count<=0)throw EOFException()
   out?.write(block,0,count)
   read+=count
   meter?.bytes?.addAndGet(count.toLong())
   if(report)meter?.tick()
   if(alternative>0&&read<size&&System.nanoTime()-started>2_500_000_000L&&rate(read,started)<alternative/5)
    throw SlowChannel()
  }
  if(exact&&input.read()!=-1)throw BadRange()
 }

 private fun rate(bytes:Long,since:Long)=bytes*1_000_000_000L/(System.nanoTime()-since).coerceAtLeast(1L)

 private fun <T> request(source:URL,start:Long?,end:Long,size:Long,probe:Boolean=false,read:(URL,InputStream)->T):T{
  var url=source
  repeat(5){
   checkHost(url)
   val builder=Request.Builder().url(url).header("Accept-Encoding","identity").header("User-Agent","OMP-Bivak")
   if(start!=null)builder.header("Range","bytes=$start-${end-1}")
   if(url.host=="api.github.com")builder.header("Accept","application/octet-stream")
   val call=client.newCall(builder.build())
   call.timeout().timeout(if(probe)7L else if(start==null)1800L else 50L,TimeUnit.SECONDS)
   calls.add(call)
   try{
    if(Thread.currentThread().isInterrupted)throw InterruptedIOException()
    call.execute().use{response->
     if(response.isRedirect){
      url=try{assetRedirect(response.header("Location").orEmpty())}
       catch(_:Exception){throw ProtocolException("Unknown OMP redirect")}
      return@repeat
     }
     if(response.code!=200&&response.code!=206)throw IOException("${url.host} · HTTP ${response.code}")
     val type=response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
     if(type.startsWith("text/")||type.endsWith("json")||type.endsWith("xml")||
       !response.header("Content-Encoding","identity").equals("identity",true))throw BadRange()
     if(start!=null&&response.code==200)throw WholeFile(url)
     val body=response.body?:throw EOFException()
     if(start!=null){
      if(response.code!=206||response.headers("Content-Range")!=listOf("bytes $start-${end-1}/$size"))throw BadRange()
     }else if(response.code!=200||response.header("Content-Range")!=null)throw BadRange()
     val length=end-(start?:0L)
     if(body.contentLength()>=0&&body.contentLength()!=length||
       response.headers("Content-Length").any{it.toLongOrNull()!=length})throw BadRange()
     return read(url,body.byteStream())
    }
   }finally{calls.remove(call)}
  }
  throw ProtocolException("Too many redirects")
 }

 private fun checkHost(url:URL){
  if(url.protocol!="https"||url.authority!=url.host||url.ref!=null||
    url.host !in setOf("github.com","api.github.com","release-assets.githubusercontent.com",
     "objects.githubusercontent.com","build.stencil.so")&&!url.host.endsWith(".r2.cloudflarestorage.com"))
   throw ProtocolException("Unknown OMP source")
 }
}
