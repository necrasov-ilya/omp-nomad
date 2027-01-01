package dev.nksv.omp

import org.json.JSONObject
import java.io.*
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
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

private class MissingMirror:IOException()

private fun fetchRuntime(address:String,dest:File,max:Long,expected:Long?,progress:(Int)->Unit){
 check(!Files.isSymbolicLink(dest.toPath()))
 if(dest.length()>max)check(dest.delete())
 if(expected!=null&&dest.length()==expected)return
 var url=URL(address)
 var retries=0
 var redirects=0
 while(true){
  val start=dest.length()
  val connection=url.openConnection() as HttpsURLConnection
  try{
   connection.instanceFollowRedirects=false
   connection.useCaches=false
   connection.connectTimeout=15000
   connection.readTimeout=35000
   connection.setRequestProperty("Accept-Encoding","identity")
   connection.setRequestProperty("User-Agent","OMP-Bivak")
   if(start>0)connection.setRequestProperty("Range","bytes=$start-")
   val status=connection.responseCode
   when(status){
    301,302,303,307,308->{
     check(++redirects<=4)
     val location=connection.getHeaderField("Location").orEmpty()
     url=if(location.startsWith("https://github.com/necrasov-ilya/omp-bivak/releases/download/"))URL(location)
         else assetRedirect(location)
     continue
    }
    416->{
     if(start>0&&retries++==0){
      check(dest.delete())
      continue
     }
    }
   }
   if(status!=200&&status!=206){
    if(expected==null)throw MissingMirror()
    error("${url.host} · HTTP $status")
   }
   val contentLength=connection.contentLengthLong
   val bytes=if(contentLength<0&&status==200&&expected!=null)expected else contentLength
   val (offset,total)=downloadRange(status,connection.getHeaderField("Content-Range"),start,bytes,max)
   check(expected==null||expected==total)
   check(dest.parentFile!!.usableSpace>=total-offset+64L*1024*1024){
    bi("Недостаточно места для загрузки","Not enough space to download")
   }
   FileOutputStream(dest,offset>0).use{out->
    connection.inputStream.use{input->
     var count=offset
     var last=-1
     val block=ByteArray(131072)
     while(true){
      val n=input.read(block)
      if(n<0)break
      count+=n
      check(count<=total)
      out.write(block,0,n)
      val pct=(count*100/total).toInt()
      if(pct!=last){last=pct;progress(pct)}
     }
     if(count!=total)throw EOFException(bi("Загрузка прервалась","Download interrupted"))
     out.fd.sync()
    }
   }
   return
  }finally{connection.disconnect()}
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
 val pins=ctx.assets.open("runtime.json").bufferedReader().use{JSONObject(it.readText())}
 fun pin(name:String)=pins.getJSONObject(name).run{
  RuntimePin(getJSONObject("bytes").getLong(arch.abi),getJSONObject("sha256").getString(arch.abi))
 }
 val alpine=pin("alpine")
 val omp=pin("omp")
 val platform=if(arch==GuestArch.ARM64)"aarch64" else "x86_64"
 val alpineVersion=BuildConfig.ALPINE_VERSION
 val base="https://dl-cdn.alpinelinux.org/alpine/v${alpineVersion.substringBeforeLast('.')}"
 val mini="$base/releases/$platform/alpine-minirootfs-$alpineVersion-$platform.tar.gz"
 check(downloads.mkdirs()||Files.isDirectory(downloads.toPath(),NOFOLLOW_LINKS))
 val archive=File(downloads,alpine.digest)
 val raw=File(downloads,omp.digest)
 val gzip=File(downloads,omp.digest+".gz")
 fun verified(url:String,out:File,pin:RuntimePin,progress:(Int)->Unit){
  fetchRuntime(url,out,pin.size,pin.size,progress)
  try{pin.checkFile(out)}catch(e:Exception){out.delete();throw e}
 }
 verified(mini,archive,alpine){show(Setup("Alpine",it/25))}
 archive.inputStream().use{extractAlpine(it,stage)}
 for(path in listOf("dev","proc","sys","work","tmp","root","home/pocket","usr/local/bin"))File(stage,path).mkdirs()
 // Install mandatory signed packages before the large OMP transfer. If a
 // repository is offline the next attempt only has to repeat a small step.
 show(Setup(bi("Установка инструментов","Installing tools"),5))
 installBase()
 val target=File(stage,"usr/local/bin/omp")
 val mirror="https://github.com/${pins.getString("mirror")}/releases/download/v${BuildConfig.VERSION_NAME}/${arch.asset}.gz"
 val upstream="https://github.com/${BuildConfig.OMP_REPO}/releases/download/v$BUNDLED_OMP/${arch.asset}"
 val update={pct:Int->show(Setup("OMP",10+pct*76/100))}
 val complete=File(downloads,omp.digest+".size")
 val packed=if(raw.exists())false else try{
  val saved=if(Files.isRegularFile(complete.toPath(),NOFOLLOW_LINKS)&&complete.length() in 1..16L)
   complete.readText().toLongOrNull() else null
  if(saved==null||!Files.isRegularFile(gzip.toPath(),NOFOLLOW_LINKS)||saved!=gzip.length()){
   fetchRuntime(mirror,gzip,omp.size,null,update)
   complete.delete()
   check(complete.createNewFile())
   complete.writeText(gzip.length().toString())
  }
  true
 }catch(_:MissingMirror){false}
 catch(e:IOException){if(gzip.length()==0L)false else throw e}
 if(packed){
  check(stage.usableSpace>=omp.size+96L*1024*1024){bi("Недостаточно места для распаковки","Not enough space to unpack")}
  show(Setup(bi("Проверка OMP","Checking OMP"),87))
  try{gzip.inputStream().use{unpackOmp(it,target,omp)}}catch(e:Exception){gzip.delete();complete.delete();throw e}
 }else{
  verified(upstream,raw,omp,update)
  // Same filesystem, avoid an extra 370 MB during staging.
  Files.move(raw.toPath(),target.toPath())
 }
 check(target.setExecutable(true,true))
}
