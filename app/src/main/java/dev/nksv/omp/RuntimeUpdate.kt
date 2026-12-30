package dev.nksv.omp

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

internal const val BUNDLED_OMP=BuildConfig.BUNDLED_OMP
private const val REPO=BuildConfig.OMP_REPO
private const val LATEST="https://api.github.com/repos/$REPO/releases/latest"
internal enum class GuestArch(val abi:String,val label:String,val asset:String,val machine:Int,val suffix:String){
 ARM64("arm64-v8a","ARM64","omp-linux-musl-arm64",183,""),
 X64("x86_64","x86_64","omp-linux-musl-x64",62,"-x86_64");
 companion object{
  fun select(variant:String,abis:Array<String>):GuestArch{
   val selected=if(variant=="universal")abis.first{abi->entries.any{it.abi==abi}} else variant
   return entries.single{it.abi==selected}
  }
 }
}
private const val MAX_RELEASE=1024L*1024
private const val MAX_BINARY=512L*1024*1024
private const val PREFIX=".pocket-omp-"
private val stable=Regex("""(?:0|[1-9][0-9]{0,8})(?:\.(?:0|[1-9][0-9]{0,8})){2}""")
private val sha256=Regex("sha256:[0-9a-f]{64}")

private fun newer(candidate:String,current:String):Boolean{
 val a=candidate.split('.')
 val b=current.split('.')
 for(i in 0..2){
  val diff=a[i].toInt().compareTo(b[i].toInt())
  if(diff!=0)return diff>0
 }
 return false
}

internal class OmpRelease private constructor(val version:String,val size:Long,private val digest:String,private val arch:GuestArch){
 private val url get()="https://github.com/$REPO/releases/download/v$version/${arch.asset}"
 fun newerThan(current:String)=newer(version,current)

 companion object {
  fun latest(arch:GuestArch)=github(LATEST,null){input->
   val bytes=ByteArrayOutputStream()
   transfer(input,MAX_RELEASE,45){buffer,n,_->bytes.write(buffer,0,n)}
   parse(JSONObject(bytes.toString("UTF-8")),arch)
  }
  fun parse(json:JSONObject,arch:GuestArch):OmpRelease{
   check(json.opt("draft")==false && json.opt("prerelease")==false){"Это не стабильный релиз OMP."}
   val tag=json.getString("tag_name")
   check(tag.startsWith('v') && stable.matches(tag.substring(1))){"Неизвестный формат версии OMP."}
   val assets=json.getJSONArray("assets")
   val asset=(0 until assets.length()).asSequence().map{assets.getJSONObject(it)}.singleOrNull{it.optString("name")==arch.asset}
   check(asset!=null && asset.optString("state")=="uploaded"){"В релизе нет готовой сборки для ${arch.label} и musl."}
   val size=when(val value=asset.opt("size")){
    is Int->value.toLong()
    is Long->value
    else->0L
   }
   check(size in 1..MAX_BINARY){"Некорректный размер сборки OMP."}
   val digest=asset.optString("digest")
   check(sha256.matches(digest)){"У сборки нет корректной контрольной суммы SHA-256 от GitHub."}
   val release=OmpRelease(tag.substring(1),size,digest.removePrefix("sha256:"),arch)
   check(asset.optString("browser_download_url")==release.url){"Адрес сборки не совпадает с адресом релиза OMP."}
   return release
  }
 }

 fun withAsset(consume:(InputStream)->Unit)=github(url,size,consume)

 // The release asset is the raw executable, not an archive or Pocket's offline OMP1 image.
 fun save(input:InputStream,target:File,progress:(Int)->Unit){
  val md=MessageDigest.getInstance("SHA-256")
  var percent=0
  target.outputStream().use{out->
   val received=transfer(input,size,900){buffer,n,total->
    out.write(buffer,0,n)
    md.update(buffer,0,n)
    val next=(total*100/size).toInt().coerceAtMost(99)
    if(percent!=next){percent=next;progress(next)}
   }
   check(received==size){"Загрузка прервалась. Скачайте сборку ещё раз."}
   check(md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==digest){"Контрольная сумма SHA-256 не совпала. Обновление отменено."}
   out.fd.sync()
  }
  val header=ByteArray(20)
  check(size>=header.size){"Сборка OMP повреждена."}
  DataInputStream(target.inputStream()).use{it.readFully(header)}
  check(header[0]==0x7f.toByte() && header[1]=='E'.code.toByte() && header[2]=='L'.code.toByte() && header[3]=='F'.code.toByte() &&
   header[4]==2.toByte() && header[5]==1.toByte() && header[18]==arch.machine.toByte() && header[19]==0.toByte()){
    "Сборка не предназначена для Linux ${arch.label}."
  }
 }
}

private inline fun transfer(input:InputStream,limit:Long,seconds:Long,write:(ByteArray,Int,Long)->Unit):Long{
 val start=System.nanoTime()
 val timeout=TimeUnit.SECONDS.toNanos(seconds)
 val buffer=ByteArray(131072)
 var total=0L
 while(true){
  val n=input.read(buffer)
  check(System.nanoTime()-start<timeout){"Загрузка заняла слишком много времени. Повторите попытку."}
  if(n<0)return total
  total+=n
  check(total<=limit){"GitHub прислал больше данных, чем ожидалось."}
  write(buffer,n,total)
 }
}

internal fun assetRedirect(location:String):URL{
 val uri=URI(location)
 check(uri.scheme=="https" && uri.rawAuthority==uri.host && uri.fragment==null &&
   (uri.host=="release-assets.githubusercontent.com" || uri.host=="objects.githubusercontent.com")){
  "GitHub перенаправил загрузку на неизвестный адрес."
 }
 return uri.toURL()
}

private inline fun <T> github(address:String,size:Long?,read:(InputStream)->T):T{
 var url=URL(address)
 var redirects=0
 while(true){
  val connection=url.openConnection() as HttpsURLConnection
  try{
   connection.instanceFollowRedirects=false
   connection.useCaches=false
   connection.connectTimeout=15000
   connection.readTimeout=30000
   connection.setRequestProperty("User-Agent","OMP-Pocket")
   connection.setRequestProperty("Accept-Encoding","identity")
   if(size==null)connection.setRequestProperty("Accept","application/vnd.github+json")
   when(val status=connection.responseCode){
    200->Unit
    301,302,303,307,308->{
     check(size!=null && ++redirects<=3){"Не удалось получить релиз с GitHub."}
     url=assetRedirect(connection.getHeaderField("Location").orEmpty())
     continue
    }
    403,429->error("GitHub ограничил доступ. Повторите попытку позже.")
    404->error("Сборка недоступна. Проверьте обновления ещё раз.")
    else->error("GitHub ответил кодом $status. Повторите попытку позже.")
   }
   val length=connection.contentLengthLong
   check(length<0 || (if(size==null)length<=MAX_RELEASE else length==size)){"Размер ответа GitHub не совпал с ожидаемым."}
   return connection.inputStream.use(read)
  }finally{connection.disconnect()}
 }
}

// A single rename publishes both the executable and its version (the relative link target).
// Before this point the live entry is untouched, even if Android stops the process mid-download.
internal class OmpBinary(private val root:File){
 private val bin=File(root,"usr/local/bin")
 private val live=File(bin,"omp")
 private val next=File(bin,".pocket-omp.next")

 fun linkedVersion():String?{
  if(!Files.isSymbolicLink(live.toPath()))return null
  val target=Files.readSymbolicLink(live.toPath()).toString()
  if(!target.startsWith(PREFIX))return null
  return target.removePrefix(PREFIX).takeIf{stable.matches(it) && newer(it,BUNDLED_OMP) && Files.isRegularFile(File(bin,target).toPath(),NOFOLLOW_LINKS)}
 }

 fun recover():String{
  check(!Files.isSymbolicLink(root.toPath()) && bin.canonicalFile==File(root.canonicalFile,"usr/local/bin")){"Неверный каталог OMP."}
  val version=if(Files.isRegularFile(live.toPath(),NOFOLLOW_LINKS))BUNDLED_OMP else checkNotNull(linkedVersion()){
   "Не удалось определить установленную версию OMP. Переустановите среду."
  }
  next.delete()
  bin.listFiles()?.forEach{file->
   val name=file.name
   if(name.startsWith(PREFIX) && name!=PREFIX+version && stable.matches(name.removePrefix(PREFIX)))file.delete()
  }
  return version
 }

 fun install(release:OmpRelease,progress:(Int)->Unit,withAsset:((InputStream)->Unit)->Unit=release::withAsset,probe:(String)->String){
  val current=recover()
  check(release.newerThan(current)){"Эта версия OMP не новее установленной."}
  val required=release.size+64L*1024*1024
  check(bin.usableSpace>=required){"Для обновления нужно ${(required+999999)/1000000} МБ свободного места."}
  val target=File(bin,PREFIX+release.version)
  check(target.createNewFile()){"Не удалось подготовить файл обновления."}
  var activated=false
  try{
   withAsset{input->release.save(input,target,progress)}
   check(target.setExecutable(true,true)){"Не удалось назначить права на запуск OMP."}
   Files.createSymbolicLink(next.toPath(),target.toPath().fileName)
   check(probe("/usr/local/bin/${next.name}").trim()=="omp/${release.version}"){"Запущенная сборка сообщила другую версию OMP."}
   Files.move(next.toPath(),live.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
   activated=true
  }finally{
   if(!activated){next.delete();target.delete()}
  }
  if(current!=BUNDLED_OMP)File(bin,PREFIX+current).delete()
 }
}
