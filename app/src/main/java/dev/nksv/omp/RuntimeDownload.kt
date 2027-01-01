package dev.nksv.omp

import org.json.JSONObject
import java.io.*
import java.net.URL
import java.net.URI
import java.net.ProtocolException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

// Only the two pins in the signed APK select executables. The optional GitHub mirror
// supplies gzip transport, never a new digest, package name or installation path.
internal data class RuntimePin(val size:Long,val digest:String) {
 fun checkFile(file:File){
  val sha=MessageDigest.getInstance("SHA-256")
  check(file.length()==size){bi("Неверный размер файла","Unexpected file size")}
  file.inputStream().use{input->
   val b=ByteArray(131072)
   while(true){
    val n=input.read(b)
    if(n<0)break
    sha.update(b,0,n)
   }
  }
  check(sha.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==digest){
   bi("Контрольная сумма SHA-256 не совпала","SHA-256 mismatch")
  }
 }
}

// Accept a response to a range request only at the exact requested offset.
// A server can also return 200, which requires truncating the partial file.
internal fun downloadRange(status:Int,range:String?,start:Long,length:Long,max:Long):Pair<Long,Long>{
 val (offset,total)=if(status==206){
  val m=checkNotNull(Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(range.orEmpty()))
  val (a,b,t)=m.destructured
  check(start>0&&a.toLong()==start&&b.toLong()==t.toLong()-1)
  start to t.toLong()
 }else{
  check(status==200)
  0L to length
 }
 check(total in 1..max && offset<total && (length<0||length==total-offset))
 return offset to total
}

private const val STENCIL="build.stencil.so"
private const val GITHUB_API="api.github.com"
private const val METADATA_LIMIT=64*1024
private class InvalidRange:ProtocolException("Unexpected file size or byte range")

internal fun runtimeMirror(repo:String,arch:GuestArch,version:String,debug:Boolean):String?{
 if(debug||!version.matches(Regex("""\d+\.\d+\.\d+"""))||repo.isBlank())return null
 return "https://github.com/$repo/releases/download/v$version/${arch.asset}.gz"
}

// OMP's own installer resolves the exact version and musl target on build.stencil.so.
// Only the location comes from the network. The signed APK already pins the bytes.
internal fun stencilLocation(data:String,arch:GuestArch,pin:RuntimePin):URL{
 try{
  val answer=JSONObject(data)
  val file=answer.getJSONObject("file")
  require(answer.getJSONObject("build").getString("version")==BUNDLED_OMP)
  require(file.getString("name")==arch.asset&&file.getLong("size")==pin.size&&file.getString("sha256")==pin.digest)
  val uri=URI(answer.getString("download"))
  require(uri.scheme=="https"&&uri.host!=null&&uri.rawAuthority==uri.host&&uri.fragment==null)
  require(uri.host==STENCIL||uri.host.endsWith(".r2.cloudflarestorage.com"))
  return uri.toURL()
 }catch(_:Exception){
  // Android JSON and URL parser messages can contain the complete signed URL.
  throw ProtocolException("Invalid OMP build metadata")
 }
}

internal class RuntimeDownloads(
 private val open:(URL)->HttpsURLConnection={it.openConnection() as HttpsURLConnection},
 private val pause:(Long)->Unit={Thread.sleep(it)}
){
 private fun connect(url:URL,metadata:Boolean=false):HttpsURLConnection{
  val c=open(url)
  c.instanceFollowRedirects=false
  c.useCaches=false
  c.connectTimeout=10000
  c.readTimeout=if(metadata)10000 else 35000
  c.setRequestProperty("Accept-Encoding","identity")
  c.setRequestProperty("User-Agent","OMP-Bivak")
  if(metadata)c.setRequestProperty("Accept","application/json")
  else if(url.host==GITHUB_API)c.setRequestProperty("Accept","application/octet-stream")
  return c
 }

 private fun stencil(arch:GuestArch,pin:RuntimePin):URL{
  val cpu=if(arch==GuestArch.ARM64)"arm64" else "x86_64"
  val c=connect(URL("https://$STENCIL/api/products/omp/versions/$BUNDLED_OMP/linux-musl-$cpu"),true)
  try{
   val status=c.responseCode
   if(status!=200)throw IOException("$STENCIL · HTTP $status")
   if(c.contentLengthLong>METADATA_LIMIT)throw ProtocolException("Oversized OMP build metadata")
   val bytes=ByteArray(METADATA_LIMIT+1)
   var used=0
   c.inputStream.use{input->
    while(used<bytes.size){
     val n=input.read(bytes,used,bytes.size-used)
     if(n<0)break
     used+=n
    }
   }
   if(used>METADATA_LIMIT)throw ProtocolException("Oversized OMP build metadata")
   return stencilLocation(String(bytes,0,used,Charsets.UTF_8),arch,pin)
  }finally{c.disconnect()}
 }

 private fun fetch(source:URL,dest:File,max:Long,expected:Long?,progress:(Int)->Unit,resume:Boolean=true,packedProgress:((OmpTransferProgress)->Unit)?=null){
  check(!Files.isSymbolicLink(dest.toPath()))
  if(dest.length()>max)check(dest.delete())
  var url=source
  var redirects=0
  while(true){
   val start=if(resume)dest.length() else 0L
   val c=connect(url)
   try{
    if(start>0)c.setRequestProperty("Range","bytes=$start-")
    val status=c.responseCode
    if(status in listOf(301,302,303,307,308)){
     if(++redirects>4||source.host !in setOf("github.com",GITHUB_API))throw ProtocolException("Unexpected redirect")
     val location=c.getHeaderField("Location").orEmpty()
     url=try{
      if(location.startsWith("https://github.com/necrasov-ilya/omp-bivak/releases/download/"))URL(location)
      else assetRedirect(location)
     }catch(_:Exception){throw ProtocolException("Unexpected GitHub redirect")}
     continue
    }
    if(status==416&&start>0){
     check(dest.delete())
     continue
    }
    if(status!=200&&status!=206)throw IOException("${url.host} · HTTP $status")
    val type=c.contentType.orEmpty().substringBefore(';').trim().lowercase()
    if(type.startsWith("text/")||type.endsWith("json")||type.endsWith("xml")||
      !c.contentEncoding.isNullOrEmpty()&&!c.contentEncoding.equals("identity",true))
     throw ProtocolException("Expected a binary response")
    val length=c.contentLengthLong
    val bytes=if(length<0&&status==200&&expected!=null)expected else length
    val (offset,total)=try{
     downloadRange(status,c.getHeaderField("Content-Range"),start,bytes,max)
    }catch(_:Exception){throw InvalidRange()}
    if(expected!=null&&total!=expected)throw ProtocolException("Unexpected file size")
    check(dest.parentFile!!.usableSpace>=total-dest.length()+64L*1024*1024){
     bi("Недостаточно места для загрузки","Not enough space to download")
    }
    c.inputStream.use{input->
     FileOutputStream(dest,offset>0).use{out->
      val started=System.nanoTime()
      var count=offset
      var sampleAt=started
      var sampleBytes=offset
      var last=-1
      val block=ByteArray(131072)
      while(true){
       val n=input.read(block)
       if(n<0)break
       count+=n
       val elapsed=System.nanoTime()-started
       if(expected==null&&elapsed>8_000_000_000L&&(count-offset)*1_000_000_000L/elapsed<192*1024)
        throw java.net.SocketTimeoutException("Slow compressed mirror")
       if(count>total)throw ProtocolException("Unexpected file size")
       out.write(block,0,n)
       val now=System.nanoTime()
       if(packedProgress!=null&&(now-sampleAt>=300_000_000L||count==total)){
        val speed=if(count==total)0 else (count-sampleBytes)*1_000_000_000L/(now-sampleAt)
        packedProgress(OmpTransferProgress(count,total,speed))
        sampleAt=now;sampleBytes=count
       }
       val pct=(count*100/total).toInt()
       if(pct!=last){last=pct;progress(pct)}
      }
      if(count!=total)throw EOFException(bi("Загрузка прервалась","Download interrupted"))
      out.fd.sync()
     }
    }
    return
   }finally{c.disconnect()}
  }
 }

 // Rotate origins immediately. A final fresh request to the primary refreshes
 // expiring GitHub redirects and gives Android time to notice a network switch.
 private fun verified(sources:List<()->URL>,out:File,pin:RuntimePin,progress:(Int)->Unit){
  check(!Files.isSymbolicLink(out.toPath()))
  if(out.length()==pin.size){
   try{pin.checkFile(out);return}catch(_:IllegalStateException){check(out.delete())}
  }
  var invalidRange=false
  for(index in 0..sources.size){
   val retry=index==sources.size
   if(retry)pause(1500)
   try{
    val source=sources[if(retry)0 else index]()
    fetch(source,out,pin.size,pin.size,progress,resume=!(retry&&invalidRange))
    try{pin.checkFile(out);return}catch(e:IllegalStateException){
     check(out.delete())
     if(retry)throw e
    }
   }catch(e:IOException){
    if(e is InvalidRange)invalidRange=true
    // A read timeout can happen just after the very last block.
    if(out.length()==pin.size){
     try{pin.checkFile(out);return}catch(_:IllegalStateException){check(out.delete())}
    }
    if(retry)throw e
   }
  }
 }

 fun alpine(archive:File,arch:GuestArch,pin:RuntimePin,progress:(Int)->Unit){
  val cpu=if(arch==GuestArch.ARM64)"aarch64" else "x86_64"
  val version=BuildConfig.ALPINE_VERSION
  val path="alpine/v${version.substringBeforeLast('.')}/releases/$cpu/alpine-minirootfs-$version-$cpu.tar.gz"
  verified(listOf({URL("https://dl-cdn.alpinelinux.org/$path")},{URL("https://mirror.yandex.ru/$path")}),archive,pin,progress)
 }

 fun omp(downloads:File,target:File,arch:GuestArch,pin:RuntimePin,assetId:Long,mirror:String?,progress:(OmpTransferProgress)->Unit){
  val raw=File(downloads,pin.digest)
  val percent={value:Int->progress(OmpTransferProgress(value*pin.size/100,pin.size,0))}
  if(mirror!=null&&!raw.exists()&&downloads.list()?.none{it.startsWith(pin.digest+".part-")}==true&&
     packed(downloads,target,mirror,pin,progress))return
  val sources=buildList<()->URL>{
   add{URL("https://github.com/${BuildConfig.OMP_REPO}/releases/download/v$BUNDLED_OMP/${arch.asset}")}
   if(assetId>0)add{URL("https://$GITHUB_API/repos/${BuildConfig.OMP_REPO}/releases/assets/$assetId")}
   add{stencil(arch,pin)}
  }
  if(pin.size>2*1024*1024){
   OmpTransfer().install(raw,target,pin,sources,progress)
   return
  }
  verified(sources,raw,pin,percent)
  // Same filesystem, avoid an extra 370 MB during staging.
  Files.move(raw.toPath(),target.toPath(),ATOMIC_MOVE)
 }

 private fun packed(downloads:File,target:File,mirror:String,pin:RuntimePin,progress:(OmpTransferProgress)->Unit):Boolean{
  val gzip=File(downloads,pin.digest+".gz")
  val complete=File(downloads,pin.digest+".size")
  check(!Files.isSymbolicLink(gzip.toPath())&&!Files.isSymbolicLink(complete.toPath()))
  try{
   val saved=if(Files.isRegularFile(complete.toPath(),NOFOLLOW_LINKS)&&complete.length() in 1..16L)
    complete.readText().toLongOrNull() else null
   if(saved==null||!gzip.isFile||saved!=gzip.length()){
    complete.delete()
    fetch(URL(mirror),gzip,pin.size,null,{},packedProgress=progress)
    check(complete.createNewFile())
    complete.writeText(gzip.length().toString())
   }
  }catch(_:IOException){
   // A partially downloaded mirror must never block the original release.
   if(downloads.usableSpace<pin.size+96L*1024*1024)gzip.delete()
   return false
  }
  if(downloads.usableSpace>=pin.size+96L*1024*1024){
   val temp=File(downloads,pin.digest+".unpacking")
   Files.deleteIfExists(temp.toPath())
   try{
    gzip.inputStream().use{unpackOmp(it,temp,pin)}
    Files.move(temp.toPath(),target.toPath(),ATOMIC_MOVE)
    return true
   }catch(_:IOException){}catch(_:IllegalStateException){}
   finally{temp.delete()}
  }
  gzip.delete();complete.delete()
  return false
 }
}

internal fun unpackOmp(input:InputStream,target:File,pin:RuntimePin){
 check(target.createNewFile())
 try{
  GZIPInputStream(input,131072).use{stream->
   target.outputStream().use{out->
    val b=ByteArray(131072)
    var count=0L
    while(true){
     val n=stream.read(b)
     if(n<0)break
     count+=n
     check(count<=pin.size)
     out.write(b,0,n)
    }
   }
  }
  pin.checkFile(target)
 }catch(e:Exception){target.delete();throw e}
}

// The pinned Alpine minirootfs uses only regular files, directories and symlinks.
// No links exist while writing bytes, and every entry is relative to an empty stage.
internal fun extractAlpine(source:InputStream,dir:File){
 check(dir.list()?.isEmpty()==true&&!Files.isSymbolicLink(dir.toPath()))
 val links=mutableListOf<Pair<File,String>>()
 val block=ByteArray(512)
 fun field(from:Int,n:Int)=String(block,from,n,Charsets.UTF_8).substringBefore('\u0000')
 DataInputStream(BufferedInputStream(GZIPInputStream(source))).use{input->
  var count=0
  var bytes=0L
  while(true){
   input.readFully(block)
   if(block.all{it.toInt()==0})break
   check(++count<=20000&&field(345,155).isEmpty())
   val path=field(0,100).removePrefix("./").removeSuffix("/")
   val size=field(124,12).trim().toLong(8)
   check(size in 0..67108864L)
   bytes+=size
   check(bytes<=134217728L)
   if(path=="."||path==""){check(size==0L&&block[156].toInt()==53);continue}
   check(path.split('/').none{it==""||it=="."||it==".."})
   val f=File(dir,path)
   val type=block[156].toInt().toChar()
   f.parentFile!!.mkdirs()
   when(type){
    '5'->{check(size==0L);check(f.mkdirs()||f.isDirectory)}
    '2'->{check(size==0L);links.add(f to field(157,100))}
    '0','\u0000'->{
     check(f.createNewFile())
     val mode=field(100,8).trim().toInt(8)
     var remaining=size
     f.outputStream().buffered().use{out->
      while(remaining>0){
       input.readFully(block)
       val n=minOf(remaining,512L).toInt()
       out.write(block,0,n)
       remaining-=n
      }
     }
     if(mode and 73!=0)check(f.setExecutable(true,true))
    }
    else->error("Unsupported Alpine entry $type")
   }
  }
 }
 for((link,to) in links)Files.createSymbolicLink(link.toPath(),File(to).toPath())
}

internal fun PocketRuntime.downloadBase(stage:File,show:(Setup)->Unit,installBase:()->Unit){
 show(Setup("Alpine",0,part=InstallPart.Alpine))
 val pins=ctx.assets.open("runtime.json").bufferedReader().use{JSONObject(it.readText())}
 fun pin(name:String)=pins.getJSONObject(name).run{
  RuntimePin(getJSONObject("bytes").getLong(arch.abi),getJSONObject("sha256").getString(arch.abi))
 }
 val alpine=pin("alpine")
 val omp=pin("omp")
 check(downloads.mkdirs()||Files.isDirectory(downloads.toPath(),NOFOLLOW_LINKS))
 val archive=File(downloads,alpine.digest)
 val http=RuntimeDownloads()
 http.alpine(archive,arch,alpine){show(Setup("Alpine",it/25,part=InstallPart.Alpine))}
 archive.inputStream().use{extractAlpine(it,stage)}
 for(path in listOf("dev","proc","sys","work","tmp","root","home/pocket","usr/local/bin"))File(stage,path).mkdirs()
 show(Setup(step=UiText("Установка инструментов","Installing tools"),percent=5,part=InstallPart.Packages))
 installBase()
 show(Setup("OMP",10,part=InstallPart.Omp,bytesTotal=omp.size))
 val target=File(stage,"usr/local/bin/omp")
 val mirror=runtimeMirror(pins.optString("mirror"),arch,BuildConfig.VERSION_NAME,BuildConfig.DEBUG)
 val asset=pins.getJSONObject("omp").optJSONObject("assets")?.optLong(arch.abi)?:0L
 http.omp(downloads,target,arch,omp,asset,mirror){transfer->
  show(Setup("OMP",10+(transfer.done*76/transfer.total).toInt(),part=InstallPart.Omp,
   bytesDone=transfer.done,bytesTotal=transfer.total,bytesPerSecond=transfer.speed))
 }
 check(target.setExecutable(true,true))
}
