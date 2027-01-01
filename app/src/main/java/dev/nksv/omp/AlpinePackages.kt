package dev.nksv.omp

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.*
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

// The Android process owns all network access. The guest sees two local v2
// repositories. apk-tools still verifies the signed indexes and package hashes
// and is the only dependency solver and installer.
private val channels=listOf("main","community")
private const val INDEX="APKINDEX.tar.gz"
private val archiveName=Regex("""[A-Za-z0-9][A-Za-z0-9_+.~-]{0,220}-r[0-9]+\.apk""")
private val mirrors=listOf("dl-cdn.alpinelinux.org","mirror.yandex.ru","mirrors.dotsrc.org")
private val alpineClient by lazy{
 OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS).readTimeout(35,TimeUnit.SECONDS)
  .callTimeout(3,TimeUnit.MINUTES).followRedirects(false).followSslRedirects(false).build()
}

private class ApkCommandError:IOException("Alpine package installation failed")
internal fun apkFailure(output:String):IOException{
 val detail=output.lowercase()
 return IOException(when{
  "no space left" in detail||"enospc" in detail->"Not enough space"
  "signature" in detail||"untrusted" in detail||"checksum" in detail||"integrity" in detail->"Alpine signature error"
  "index" in detail||"no such package" in detail||"world[" in detail||"repositories" in detail->"Alpine index unavailable"
  else->return ApkCommandError()
 })
}

internal fun copyAlpineFile(source:InputStream,output:OutputStream,expected:Long,limit:Long){
 if(expected>limit)throw IOException("Unexpected file size")
 val input=source.buffered()
 // A captive portal or a VPN can return a successful HTTP status with HTML.
 // v2 indexes and packages are gzip streams. Signature verification is by apk.
 input.mark(2)
 if(input.read()!=0x1f||input.read()!=0x8b)throw IOException("Alpine index unavailable")
 input.reset()
 val buffer=ByteArray(65536)
 var count=0L
 while(true){
  val size=input.read(buffer)
  if(size<0)break
  count+=size
  if(count>limit)throw IOException("Unexpected file size")
  output.write(buffer,0,size)
 }
 if(expected>=0&&count!=expected)throw EOFException("Incomplete Alpine download")
}

private fun fetchAlpine(url:String,dest:File){
 val request=Request.Builder().url(url).header("Accept-Encoding","identity").build()
 alpineClient.newCall(request).execute().use{response->
  if(response.code==404)throw FileNotFoundException("HTTP 404")
  if(response.code!=200)throw IOException("HTTP ${response.code}")
  val body=response.body?:throw EOFException()
  val size=body.contentLength()
  val limit=if(dest.name==INDEX)16L*1024*1024 else 160L*1024*1024
  if(size>limit)throw IOException("Unexpected file size")
  if(dest.parentFile!!.usableSpace<size.coerceAtLeast(0L)+64L*1024*1024)throw IOException("Not enough space")
  Files.newOutputStream(dest.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW).use{
   copyAlpineFile(body.byteStream(),it,size,limit)
  }
 }
}

internal data class AlpineFile(val filename:String,val channel:String?){
 init{
  require(filename==INDEX||archiveName.matches(filename))
  require(channel==null||channel in channels)
 }
}

// Index and package names always resolve relative to a fixed HTTPS origin,
// release branch and CPU. Never pass an apk-supplied URL to Android.
internal class AlpineMirror(private val root:File,arch:GuestArch,
                           private val get:(String,File)->Unit=::fetchAlpine){
 private val platform=if(arch==GuestArch.ARM64)"aarch64" else "x86_64"
 private val branch="v"+BuildConfig.ALPINE_VERSION.substringBeforeLast('.')
 @Volatile private var preferred=mirrors.first()
 init{
  for(repo in channels)check(File(root,"$repo/$platform").mkdirs())
 }
 fun download(file:AlpineFile){
  val first=preferred
  var error:IOException?=null
  for(host in listOf(first)+(mirrors-first)){
   for(repo in file.channel?.let{listOf(it)}?:channels){
    val path="$repo/$platform/${file.filename}"
    val dest=File(root,path)
    try{
     get("https://$host/alpine/$branch/$path",dest)
     preferred=host
     return
    }catch(e:IOException){
     dest.delete()
     if(e.message?.contains("space",ignoreCase=true)==true)throw e
     error=e
     if(e !is FileNotFoundException)break
    }
   }
  }
  throw error?:IOException("Alpine index unavailable")
 }
}

private fun installedArchives(root:File):Set<String>{
 val file=File(root,"lib/apk/db/installed")
 if(!safeProjectEntry(root,file)||file.length()>32L*1024*1024)return emptySet()
 val result=mutableSetOf<String>()
 var name=""
 file.forEachLine{
  when{
   it.startsWith("P:")->name=it.drop(2)
   it.startsWith("V:")&&name.isNotBlank()->result+="$name-${it.drop(2)}.apk"
   it.isBlank()->name=""
  }
 }
 return result
}

// apk-tools 3.0 can report its solution as JSON. Include the current world
// to resolve virtual providers and optional dependencies just as apk add does.
internal fun packagePlan(json:String,installed:Set<String>):List<AlpineFile>{
 val plan=JSONArray(json.trim())
 require(plan.length() in 1..2048)
 return buildList{
  for(i in 0 until plan.length()){
   val row=plan.getJSONObject(i)
   val name=row.getString("name")+"-"+row.getString("version")+".apk"
   if(name in installed)continue
   val path=row.optString("download-url").removePrefix("file://")
   add(AlpineFile(name,channels.find{path.startsWith("/work/$it/")}))
  }
 }.distinct()
}

// Older builds can lack JSON fields or write startup diagnostics to stdout.
// Use the exact install transaction for the fallback, never guess dependencies.
internal fun transactionPlan(log:String):List<AlpineFile>{
 val operation=Regex("""^\(\s*\d+/\d+\) (?:Installing|Upgrading|Downgrading|Reinstalling) ([^ ]+) \((?:[^ ]+ -> )?([^() ]+)\)$""")
 val packages=log.lineSequence().mapNotNull{line->
  val match=operation.matchEntire(line.trim())?:return@mapNotNull null
  val (name,version)=match.destructured
  AlpineFile("$name-$version.apk",null)
 }.distinct().toList()
 if(packages.size>2048||packages.isEmpty()&&!log.contains("OK:"))throw apkFailure(log)
 return packages
}

internal fun installPackages(root:File,scratch:File,arch:GuestArch,names:List<String>,add:Boolean,
 show:(UiText,Int)->Unit,download:((AlpineFile)->Unit)?=null,apk:(List<String>)->String){
 val repos=File(scratch,"repositories")
 if(!add){
  // Removal needs no repository, not even a cached index.
  repos.writeText("")
  apk(listOf("del")+names)
  return
 }
 repos.writeText(channels.joinToString("\n",postfix="\n"){"v2 /work/$it"})
 val fetch=download?:AlpineMirror(scratch,arch)::download
 show(UiText("Загружаю списки пакетов Alpine","Downloading Alpine package lists"),0)
 channels.forEach{fetch(AlpineFile(INDEX,it))}
 val command=listOf("add")+names
 val plan=try{
  val result=apk(listOf("query","--world","--recursive","--fields","name,version,download-url","--format","json")+names)
  packagePlan(result,installedArchives(root))
 }catch(e:Exception){
  if(e !is org.json.JSONException&&e !is IllegalArgumentException&&e !is ApkCommandError)throw e
  transactionPlan(apk(listOf("add","--simulate")+names))
 }
 val total=plan.size
 if(total>0)runBlocking{
  // Stream to disk with bounded parallelism. Join every writer before cleanup.
  val workers=Dispatchers.IO.limitedParallelism(4)
  val tasks=plan.map{async(workers){fetch(it)}}
  tasks.forEachIndexed{i,task->
   task.await()
   val count="${i+1}/$total"
   show(UiText("Пакеты Alpine · $count","Alpine packages · $count"),1+3*i/total)
  }
 }
 show(UiText("Устанавливаю пакеты Alpine","Installing Alpine packages"),4)
 apk(command)
}
