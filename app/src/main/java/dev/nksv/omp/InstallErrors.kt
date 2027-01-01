package dev.nksv.omp

import java.io.EOFException
import java.net.*
import java.util.zip.ZipException
import javax.net.ssl.SSLException
import org.json.JSONException

enum class InstallPart {Environment, Alpine, Packages, Omp, Voice, Check}

// Only localised, application-owned messages reach a screen. Never interpolate a
// response, redirect URL, exception string, filename or a package manager log.
internal fun installError(e:Throwable,part:InstallPart):String{
 val chain=generateSequence(e){it.cause}.take(10).toList()
 val voice=chain.filterIsInstance<TinyAsrError>().firstOrNull()
 val detail=chain.joinToString(" "){it.message.orEmpty().take(2048)}.lowercase()
 val status=voice?.status?.takeIf{it>0}?:Regex("""\bhttp\s+(\d{3})\b""").find(detail)?.groupValues?.get(1)?.toIntOrNull()
 val source=when(part){
  InstallPart.Omp->"OMP"
  InstallPart.Packages,InstallPart.Alpine->"Alpine"
  InstallPart.Voice->"Hugging Face"
  else->bi("загрузки","download")
 }
 return when{
  voice?.messageId==R.string.asr_storage||listOf("enospc","no space left","not enough space","free space","места для","свободного места").any{it in detail}->
   bi("Недостаточно места. Освободите память и повторите загрузку.","Not enough storage. Free up space and try again.")
  chain.any{it is UnknownHostException||it is NoRouteToHostException||it is ConnectException}||"unable to resolve host" in detail->
   bi("Нет связи с сервером $source. Проверьте сеть или VPN.","Cannot reach the $source server. Check your network or VPN.")
  chain.any{it is SSLException}||"certificate verify" in detail->
   bi("Не удалось проверить защищённое соединение с сервером $source.","Could not verify the secure connection to the $source server.")
  chain.any{it is SocketTimeoutException}||"timed out" in detail||"заняла слишком много времени" in detail->
   bi("Сервер $source не ответил вовремя. Повторите попытку.","The $source server took too long to respond. Try again.")
  chain.any{it is SocketException||it is EOFException}||"connection reset" in detail->
   bi("Загрузка прервалась. Проверьте подключение и повторите попытку.","Download interrupted. Check your connection and try again.")
  status==429||status==403->bi("Сервер $source ограничил доступ. Попробуйте позже.","The $source server limited access. Try again later.")
  status!=null&&status>=400->bi("Файл на сервере $source сейчас недоступен. Попробуйте позже.","The file on the $source server is unavailable. Try again later.")
  chain.any{it is JSONException||it is URISyntaxException}||voice?.messageId==R.string.asr_host->
   bi("Не удалось проверить источник загрузки. Попробуйте позже.","Could not verify the download source. Try again later.")
  voice?.messageId==R.string.asr_invalid||chain.any{it is ZipException}||"sha-256" in detail||"неверный размер" in detail||"unexpected file size" in detail->
   bi("Файл не прошёл проверку. Скачайте его ещё раз.","File verification failed. Download it again.")
  "alpine signature error" in detail->bi("Пакеты Alpine не прошли проверку. Повторите загрузку.","Alpine package verification failed. Download the packages again.")
  "alpine index unavailable" in detail||"no such package" in detail||"world[" in detail->
   bi("Не удалось получить список пакетов Alpine. Проверьте сеть и повторите попытку.","Could not load the Alpine package list. Check your connection and try again.")
  part==InstallPart.Packages->
   bi("Не удалось установить инструменты Alpine. Проверьте сеть и повторите попытку.","Could not install Alpine tools. Check your connection and try again.")
  part==InstallPart.Voice->bi("Голосовой пакет не загрузился. Можно скачать его позже в настройках.","Voice pack download failed. You can get it later in Settings.")
  part==InstallPart.Check->bi("Среда установлена не полностью. Повторите установку.","Environment check failed. Try installing again.")
  part==InstallPart.Omp->bi("Не удалось загрузить OMP. Проверьте подключение.","Could not download OMP. Check your connection.")
  part==InstallPart.Alpine->bi("Не удалось подготовить Alpine. Повторите установку.","Could not set up Alpine. Try installing again.")
  else->bi("Не удалось подготовить среду. Повторите установку.","Could not set up the environment. Try installing again.")
 }
}
