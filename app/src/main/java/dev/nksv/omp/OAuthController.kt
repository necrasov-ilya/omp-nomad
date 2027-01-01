package dev.nksv.omp

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.selects.select
import org.json.JSONObject
import java.io.*
import java.net.URI
import java.net.URISyntaxException
import java.util.Base64
import java.util.Enumeration

private val MODEL_ERROR get()=bi("Не удалось получить модели для этого подключения. Повторите запрос: OMP проверит сохранённый вход.","Could not load models for this connection. Try again to verify the saved sign-in.")
private class LoginProblem(val reason:String):Exception()
private fun reject(reason:String):Nothing=throw LoginProblem(reason)

internal fun oauthBrowserUrl(value:String,hosts:Set<String>):String?{
 val uri=try{URI(value)}catch(_:URISyntaxException){return null}
 val host=uri.host?.lowercase()?:return null
 val authority=uri.rawAuthority.lowercase()
 if(uri.scheme!="https" || host !in hosts || (authority!=host && authority!="$host:443"))return null
 return value
}

class OAuthController(private val vm:Pocket){
 var route by mutableStateOf<LoginRoute?>(null);private set
 private var job by mutableStateOf<Job?>(null)
 val busy get()=job!=null
 var status by mutableStateOf("");private set
 var error by mutableStateOf("");private set
 var instructions by mutableStateOf("");private set
 var inputPrompt by mutableStateOf<String?>(null);private set
 private var url by mutableStateOf<String?>(null)
 val canOpen get()=url!=null
 private class Input(val id:String){val answer=CompletableDeferred<String>()}
 private var input:Input?=null

 fun login(route:LoginRoute)=start(route,false)
 fun logout(route:LoginRoute)=start(route,true)
 fun cancel(){
  val old=job?:return
  // The dialog owns the request, not the lifetime of the two blocking pipe readers.
  job=null
  clearDialog()
  status="";error=""
  old.cancel()
 }
 fun openBrowser(){
  val link=url?:return
  error=""
  try{
   vm.ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))
    .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }catch(_:ActivityNotFoundException){error=bi("Нет браузера для входа. Установите браузер и повторите.","Install a browser and try signing in again.")}
   catch(_:SecurityException){error=bi("Android запретил открыть браузер.","Android blocked the browser.")}
 }
 fun submit(text:String){
  val pending=input?:return
  if(inputPrompt==null || text.isBlank())return
  if(text.length>16384){error=bi("Слишком длинный ответ. Вставьте только код или адрес возврата.","Response too long. Paste just the code or callback URL.");return}
  error="";inputPrompt=null;status=bi("Жду ответа OMP…","Waiting for OMP…")
  pending.answer.complete(text.trim())
 }
 private fun clearDialog(){
  input=null;inputPrompt=null;url=null;instructions=""
 }
 private fun start(r:LoginRoute,disconnect:Boolean){
  if(busy||vm.sheet!=PocketSheet.Connection||vm.picked.id!=r.id)return
  route=r;status=""
  error=when{
   vm.busy->bi("Дождитесь завершения запроса к модели.","Wait for the model request to finish.")
   vm.engine.packagesBusy->bi("Подождите завершения установки пакетов.","Wait for the packages to finish installing.")
   !vm.setup.ready->bi("Сначала дождитесь запуска OMP.","Wait for OMP to start first.")
   vm.engine.updates.busy->bi("Дождитесь обновления OMP.","Wait for OMP to update.")
   else->""
  }
  if(error.isNotEmpty())return
  status=bi("Запускаю OMP…","Starting OMP…")
  val next=vm.scope.launch(start=CoroutineStart.LAZY){
   var issue=""
   val result=try{
    exchange(r,disconnect)
   }catch(_:TimeoutCancellationException){issue=bi("Время ожидания OMP истекло. Повторите запрос.","OMP timed out. Try again.");null}
    catch(e:LoginProblem){issue=e.reason;null}
    catch(_:IOException){issue=bi("Связь с OMP прервалась. Повторите запрос.","Lost connection to OMP. Try again.");null}
    catch(_:SecurityException){issue=bi("Android запретил запуск OMP.","Android blocked OMP from starting.");null}
    catch(e:CancellationException){throw e}
    catch(_:IllegalStateException){issue=bi("OMP не готов или вернул неверный ответ. Повторите запрос.","OMP is unavailable or returned an invalid response. Try again.");null}
    catch(_:IllegalArgumentException){issue=bi("Не удалось прочитать ответ OMP. Повторите запрос.","Could not read the OMP response. Try again.");null}
    finally{
     // A new connection can already own the sheet when an old process finishes.
     if(job===coroutineContext.job){clearDialog();job=null;status="";error=issue}
    }
   ensureActive()
   if(result!=null){
    vm.oauthChanged(r,result.models)
    status=if(disconnect)bi("Подключение удалено","Connection removed") else bi("Модели доступны","Models available")
    if(result.signOutFailed){
     error=bi("Вход удалён на устройстве, но OMP не смог отозвать доступ у провайдера. Проверьте настройки аккаунта.","Signed out locally, but OMP could not revoke access with the provider. Check your account settings.")
     vm.toast(error)
    }
   }
  }
  job=next
  next.start()
 }

 private class Result(val models:List<Model>,val signOutFailed:Boolean=false)
 private suspend fun exchange(r:LoginRoute,disconnect:Boolean)=withContext(Dispatchers.IO){
  val process=vm.engine.authProcess(r)
  val frames=Channel<OAuthFrame>(1)
  try{
   // Blocking reads live in children. Cancellation of the receiver reaches finally
   // and kills the process before this scope has to join either reader.
   launch{
    try{
     process.errorStream.use{stream->
      val discard=ByteArray(8192)
      while(isActive && stream.read(discard)>=0)Unit
     }
    }catch(e:IOException){ensureActive();throw e}
   }
   launch{
    try{
     InputStreamReader(process.inputStream,Charsets.UTF_8.newDecoder()).buffered().use{lines->
      val wire=OAuthFrames(lines,r)
      while(isActive)frames.send(wire.next()?:break)
     }
    }catch(e:IOException){ensureActive();throw e}
     finally{frames.close()}
   }
   val writer=process.outputStream.bufferedWriter()
   val result=withContext(Dispatchers.Main.immediate){Rpc(r,frames,writer).run(disconnect)}
   writer.close()
   withTimeoutOrNull(5_000){for(frame in frames)Unit}
   result
  }finally{
   coroutineContext.cancelChildren()
   frames.cancel()
   try{process.outputStream.close()}finally{
    // Let PRoot handle --kill-on-exit before resorting to killing its supervisor.
    if(process.isAlive){
     process.destroy()
     if(!process.waitFor(750,java.util.concurrent.TimeUnit.MILLISECONDS))process.destroyForcibly()
    }
   }
  }
 }

 private inner class Rpc(val r:LoginRoute,val frames:ReceiveChannel<OAuthFrame>,val writer:BufferedWriter){
  private var sequence=0
  private suspend fun send(frame:JSONObject)=withContext(Dispatchers.IO){
   writer.write(frame.toString());writer.newLine();writer.flush()
  }
  // A browser callback or an OMP dialog timeout may win while input is visible.
  private suspend fun next():OAuthFrame{
   while(true){
    val pending=input
    val frame=select<OAuthFrame?>{
     frames.onReceiveCatching{it.getOrNull()?:throw EOFException()}
     if(pending!=null)pending.answer.onAwait{value->
      input=null
      send(json("type" to "extension_ui_response","id" to pending.id,"value" to value))
      null
     }
    }
    if(frame!=null)return frame
   }
  }
  private suspend fun dialog(f:OAuthFrame,login:Boolean){
   when(f.method){
    "notify","setStatus","setTitle","setWidget","set_editor_text"->Unit
    "cancel"->if(input?.id==f.targetId){input=null;inputPrompt=null;status=bi("Жду ответа OMP…","Waiting for OMP…")}
    "open_url"->if(login){
     check(input==null)
     url=oauthBrowserUrl(f.url,r.hosts)?:reject(bi("OMP предложил недопустимый адрес входа. Ссылка не открыта.","OMP supplied an invalid sign-in URL. The link was blocked."))
     instructions=f.instructions
     status=bi("Завершите вход в браузере","Finish signing in in your browser")
    }
    "input"->if(login){
     check(input==null && f.id.isNotBlank())
     inputPrompt=f.prompt(canOpen)
     input=Input(f.id)
     status=if(canOpen)bi("Нужен ответ для входа","Respond to finish signing in") else bi("Ознакомьтесь с предупреждением OMP","Review the warning from OMP")
    }else reject(bi("OMP запросил ввод вне процедуры входа.","OMP requested input outside the sign-in flow."))
    else->send(json("type" to "extension_ui_response","id" to f.id,"cancelled" to true))
   }
  }
  private suspend fun call(command:String,vararg fields:Pair<String,Any?>):OAuthFrame=withTimeout(if(command=="login")900_000L else 150_000L){
   val id=(++sequence).toString()
   send(json("type" to command,"id" to id,*fields))
   var f=next()
   while(f.type!="response" || f.id!=id){
    if(f.type=="extension_ui_request")dialog(f,command=="login")
    f=next()
   }
   check(f.command==command)
   if(!f.success)reject(when{
    command=="get_available_models"->MODEL_ERROR
    command=="logout"->bi("OMP не подтвердил отключение. Повторите выход.","OMP did not confirm disconnection. Try signing out again.")
    command=="get_logout_accounts"->bi("OMP не смог проверить сохранённые подключения.","OMP could not verify saved connections.")
    command!="login"->bi("Эта версия OMP не поддерживает нужный протокол.","This OMP version lacks the required protocol.")
    f.error.contains("secret input") || f.error.contains("interactive prompts")->bi("Для этого способа входа нужен терминал OMP. Не вводите пароль или ключ в приложении.","This sign-in method needs an OMP terminal. Never paste passwords or keys here.")
    f.error.contains("cancel",true)->bi("Вход отменён.","Sign-in canceled.")
    f.error.contains("timed out",true) || f.error.contains("expired",true)->bi("Время входа истекло. Начните заново.","Sign-in expired. Start again.")
    else->bi("OMP не подтвердил вход. Проверьте подключение к сети и доступ к тарифу.","OMP did not confirm sign-in. Check your connection and plan.")
   })
   f
  }
  private suspend fun accounts()=checkNotNull(call("get_logout_accounts","providerId" to r.providerId).accounts)
  suspend fun run(disconnect:Boolean):Result{
   val ready=withTimeout(150_000){var f=next();while(f.type!="ready")f=next();f}
   if(ready.v2)check(call("negotiate_protocol","protocolVersion" to 2).protocolVersion==2)
   status=bi("Проверяю подключение…","Checking connection…")
   val saved=accounts()
   if(disconnect){
    status=bi("Отключаю ${r.title}…","Disconnecting ${r.title}…")
    var signOutFailed=false
    for(id in saved){
     val result=call("logout","providerId" to r.providerId,"credentialId" to id)
     if(result.signOutFailed)signOutFailed=true
    }
    if(saved.isNotEmpty() && accounts().isNotEmpty())reject(bi("Остались сохранённые подключения. Повторите выход.","Some connections are still saved. Try signing out again."))
    return Result(emptyList(),signOutFailed)
   }
   if(saved.isEmpty()){
    status=bi("Запрашиваю вход в ${r.title}…","Requesting ${r.title} sign-in…")
    check(call("login","providerId" to r.loginId).providerId==r.loginId)
    clearDialog()
    if(accounts().isEmpty())reject(bi("OMP не сохранил подключение. Повторите вход.","OMP did not save the connection. Sign in again."))
   }
   status=bi("Получаю модели ${r.title}…","Loading models for ${r.title}…")
   val models=call("get_available_models").models
   if(models.isNullOrEmpty())reject(MODEL_ERROR)
   return Result(models)
  }
 }
}

private inline fun JsonReader.fields(read:(String)->Unit){
 beginObject()
 while(hasNext()){
  val name=nextName()
  if(peek()==JsonToken.NULL)skipValue() else read(name)
 }
 endObject()
}
private inline fun JsonReader.items(read:()->Unit){beginArray();while(hasNext())read();endArray()}

// Read only the fields needed for login. In particular, never copy model headers,
// credential labels, provider diagnostics or arbitrary RPC payloads into app state.
internal class OAuthFrame{
 var type="";var id="";var command="";var success=false;var error=""
 var method="";var targetId="";var url="";var instructions="";var title="";var placeholder="";var secret=false
 var v2=false;var protocolVersion=0;var limit=0
 var chunkId="";var count=0;var index=-1;var byteLength=0;var payload=""
 var providerId="";var accounts:List<Long>?=null;var signOutFailed=false;var models:List<Model>?=null
 fun prompt(hasUrl:Boolean):String{
  if(secret)reject(bi("OMP запросил секретные данные. Для этого способа входа нужен терминал OMP.","OMP requested sensitive data. This sign-in method needs an OMP terminal."))
  // RPC v19 forwards the warning as plain input, without riskAcknowledgement.
  if(!hasUrl && !(placeholder=="yes" && title.endsWith("Type \"yes\" to accept the risk and continue")))
   reject(bi("OMP запросил ввод до открытия страницы входа. Вход остановлен.","OMP requested input before opening the sign-in page. Sign-in stopped."))
  return title.ifBlank{bi("Вставьте код подтверждения или полный адрес возврата.","Paste the verification code or full callback URL.")}
 }
}

internal class OAuthFrames(private val lines:BufferedReader,private val route:LoginRoute){
 private var limit=64*1024*1024
 private fun physical():OAuthFrame?{
  val line=lines.readLine()?:return null
  check(line.length<1024*1024)
  return parse(StringReader(line))
 }
 fun next():OAuthFrame?{
  val first=physical()?:return null
  if(first.type=="ready" && first.limit>0)limit=minOf(limit,first.limit)
  if(first.type!="rpc_chunk")return first
  check(first.chunkId.length in 1..128 && first.count in 2..256 && first.byteLength in 1024*1024..limit)
  // v2 segments split UTF-8 characters. Feed one decoder across all segments
  // rather than materialising the entire (up to 64 MiB) catalogue in memory.
  val parts=object:Enumeration<InputStream>{
   var index=0;var total=0
   override fun hasMoreElements()=index<first.count
   override fun nextElement():InputStream{
    val f=if(index==0)first else physical()?:throw EOFException()
    check(f.type=="rpc_chunk" && f.chunkId==first.chunkId && f.count==first.count && f.byteLength==first.byteLength && f.index==index)
    check(f.payload.isNotEmpty() && f.payload.length%4==0)
    val bytes=Base64.getDecoder().decode(f.payload)
    check(bytes.size<=256*1024)
    total+=bytes.size;index++
    check(total<=first.byteLength && (index<first.count || total==first.byteLength))
    return bytes.inputStream()
   }
  }
  return parse(InputStreamReader(SequenceInputStream(parts),Charsets.UTF_8.newDecoder()))
 }
 private fun parse(source:Reader):OAuthFrame{
  val r=JsonReader(source)
  val f=OAuthFrame()
  r.fields{key->when(key){
   "type"->f.type=r.nextString()
   "id"->f.id=r.nextString()
   "command"->f.command=r.nextString()
   "success"->f.success=r.nextBoolean()
   "error"->if(r.peek()==JsonToken.STRING)f.error=r.nextString() else r.skipValue()
   "method"->f.method=r.nextString()
   "targetId"->f.targetId=r.nextString()
   "url"->f.url=r.nextString()
   "instructions"->f.instructions=r.nextString()
   "title"->f.title=r.nextString()
   "placeholder"->f.placeholder=r.nextString()
   "secret"->f.secret=r.nextBoolean()
   "supportedProtocolVersions"->r.items{if(r.nextInt()==2)f.v2=true}
   "maxReassembledFrameBytes"->f.limit=r.nextInt()
   "chunkId"->f.chunkId=r.nextString()
   "count"->f.count=r.nextInt()
   "index"->f.index=r.nextInt()
   "byteLength"->f.byteLength=r.nextInt()
   "data"->when(r.peek()){
    JsonToken.STRING->f.payload=r.nextString()
    JsonToken.BEGIN_OBJECT->r.fields{field->when(field){
     "providerId"->f.providerId=r.nextString()
     "protocolVersion"->f.protocolVersion=r.nextInt()
     // Browser sign-in can store either oauth or api_key (OpenRouter, Mistral).
     // The isolated slot and canonical provider, not the credential type, scope logout.
     "accounts"->f.accounts=buildList{r.items{
      var provider="";var id:Long?=null
      r.fields{when(it){"provider"->provider=r.nextString();"credentialId"->id=r.nextLong();else->r.skipValue()}}
      check(provider==route.providerId)
      add(checkNotNull(id))
     }}
     "signOutError"->{f.signOutFailed=true;r.skipValue()}
     "models"->f.models=models(r)
     else->r.skipValue()
    }}
    else->r.skipValue()
   }
   else->r.skipValue()
  }}
  check(r.peek()==JsonToken.END_DOCUMENT)
  return f
 }
 private fun models(r:JsonReader)=buildList{
  val ids=hashSetOf<String>()
  r.items{
   var id="";var provider="";var name="";var context=0;var vision=false;var thinking=emptyList<String>()
   r.fields{key->
    if(provider.isNotEmpty() && provider!=route.providerId)r.skipValue() else when(key){
     "provider"->provider=r.nextString()
     "id"->id=r.nextString()
     "name"->name=r.nextString()
     "contextWindow"->context=r.nextInt()
     "input"->r.items{if(r.nextString()=="image")vision=true}
     "thinking"->r.fields{if(it=="efforts")thinking=buildList{r.items{add(r.nextString())}} else r.skipValue()}
     else->r.skipValue()
    }
   }
   if(provider==route.providerId && id.isNotBlank() && ids.add(id))add(Model(route.id,id,name.ifBlank{id},context,thinking,vision))
  }
 }
}
