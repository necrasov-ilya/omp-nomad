package dev.nksv.omp

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.*
import java.io.*
import java.net.URI
import java.nio.file.Files

class PocketApp:Application(){
 val vm by lazy { Pocket(this) }
}
data class Attachment(val name:String,val image:Boolean=false)
fun safeFile(name:String)=name.replace(Regex("""[^\p{L}\p{N}_. -]"""),"_").take(110).trim().trim('.').ifBlank{"document.txt"}
fun validBase(text:String):Boolean=runCatching{
 val u=URI(text)
 val h=u.host?.lowercase()?:return@runCatching false
 val priv=h=="localhost" || h=="[::1]" || h.endsWith(".local") || h.matches(Regex("""(127|10|192\.168|172\.(1[6-9]|2\d|3[01]))\.[\d.]+"""))
 (u.scheme=="https" || (u.scheme=="http"&&priv))&&u.userInfo==null&&u.query==null&&u.fragment==null
}.getOrDefault(false)
fun String.sanitize(secret:String):String=if(secret.length>=3)replace(secret,"••••") else this

class Pocket(val ctx:Context){
 val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
 private val disk=Dispatchers.IO.limitedParallelism(1)
 val prefs=ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
 val appearance=Appearance(prefs)
 val features=AgentFeatures(ctx)
 val vault=Vault(ctx)
 internal var search by mutableStateOf(SearchChoice.read(prefs.getString("webSearch",null)))
  private set
 internal fun chooseSearch(choice:SearchChoice){
  prefs.edit().putString("webSearch",choice.encode()).apply()
  search=choice
  sheet=""
 }
 internal fun saveSearchKey(service:SearchService,secret:String,choice:SearchChoice?,after:(String?)->Unit){
  scope.launch{
   if(busy){after("Дождитесь окончания задачи");return@launch}
   if(choice!=null&&(secret.length !in 4..4096||secret.any{it.isWhitespace()||it.isISOControl()})){
    after("Проверьте ключ. Вставьте его без пробелов и префикса Bearer.");return@launch
   }
   try{
    withContext(disk){vault.write(service.vaultId,secret)}
   }catch(e:Exception){
    after("Не удалось изменить ключ в хранилище Android");return@launch
   }
   if(choice!=null)chooseSearch(choice)
   else if(search.service==service&&search.useKey)chooseSearch(SearchChoice())
   after(null)
  }
 }
 val engine=PocketRuntime(ctx)
 val oauth=OAuthController(this)
 private val archive=Archive(File(ctx.filesDir,"messages"))
 var setup by mutableStateOf(Setup());private set
 var readyUi by mutableStateOf(false)
 var models by mutableStateOf<List<Model>>(emptyList())
 var accounts by mutableStateOf(vendors.filter{vault.has(it.id)}.map{it.id}.toSet())
 var favourites by mutableStateOf(prefs.getStringSet("fav",emptySet()).orEmpty().toSet())
 var recent by mutableStateOf(prefs.getString("recent","").orEmpty().split('\n').filter{it.isNotBlank()})
 var chosen by mutableStateOf(prefs.getString("chosen","").orEmpty())
 var effort by mutableStateOf(prefs.getString("effort","inherit").orEmpty())
 var editing by mutableStateOf(prefs.getBoolean("editing",true))
 var approval by mutableStateOf(Approval.entries.find{it.mode==prefs.getString("approval",null)}?:Approval.Manual);private set
 var showThinking by mutableStateOf(prefs.getBoolean("thinking",false))
 var advancedTools by mutableStateOf(prefs.getBoolean("advanced",false))
 var nativeMemory by mutableStateOf(prefs.getBoolean("nativeMemory",false))
 fun setAccess(mode:Approval){
  approval=mode
  prefs.edit().putString("approval",mode.mode).apply()
 }
 var tactile by mutableStateOf(prefs.getBoolean("touch",true))
 var showSteps by mutableStateOf(prefs.getBoolean("steps",false))
 var showStats by mutableStateOf(prefs.getBoolean("stats",true))
 var tab by mutableIntStateOf(0)
 var panel by mutableStateOf("")
 internal var appearanceParent=""
  private set
 internal fun openAppearance(){
  appearanceParent=panel
  panel="appearance"
 }
 private var currentSheet by mutableStateOf("")
 var sheet:String
  get()=currentSheet
  set(value){
   // A system Back, swipe or notification can replace the sheet without its close callback.
   // Starting the provider's browser leaves the sheet in place.
   if(currentSheet=="connection"&&value!="connection")oauth.cancel()
   currentSheet=value
  }
 var picked by mutableStateOf(vendors.first())
  private set
 var pickedLine by mutableStateOf<Line?>(null)
 internal var journalStep by mutableIntStateOf(-1)
  private set
 internal fun openJournal(line:Line,step:Int=-1){
  pickedLine=line
  journalStep=step
  sheet="steps"
 }
 var file by mutableStateOf<File?>(null)
 var filesKey by mutableIntStateOf(0)
 var filtering by mutableStateOf(false)
 var filter by mutableStateOf("")
 var chats by mutableStateOf<List<ThreadData>>(emptyList())
 var projects by mutableStateOf(JSONArray(prefs.getString("projects","[]")).objects(Project::read));private set
 var projectPage by mutableStateOf<String?>(null)
 var editingProject by mutableStateOf<Project?>(null)
 val project get()=projects.find{it.id==active.projectId}
 var active by mutableStateOf(ThreadData())
 var draft by mutableStateOf("")
 var attachments by mutableStateOf<List<Attachment>>(emptyList())
 private val draftFiles=mutableMapOf<String,List<Attachment>>()
 internal val runs=mutableStateMapOf<String,LiveRun>()
 internal val activeRun get()=runs[active.id]
 val activeBusy get()=activeRun!=null
 val activeLabel get()=activeRun?.label.orEmpty()
 val pending get()=activeRun?.pending
 val busy get()=runs.isNotEmpty()
 val busyLabel get()=if(runs.size==1)runs.values.first().label else "Активные задачи: ${runs.size} из $RunLimit"
 fun workspaceBusy(id:String)=runs.values.any{it.workspace==id}
 var importing by mutableStateOf(false)
 var visible by mutableStateOf(false)
 var notificationRevision by mutableIntStateOf(0)
 private var load:Job?=null
 fun showChat(id:String){
  scope.launch{
   load?.join()
   val chat=if(active.id==id)active else chats.find{it.id==id}
   if(chat!=null)open(chat)
  }
 }
 var goBottom by mutableIntStateOf(0)
 var pendingDelete by mutableStateOf<ThreadData?>(null)
 var pickerSource by mutableStateOf("")
 private var setupJob:Job?=null
 val current get()=models.find{it.key==chosen}
 val home get()=engine.folder(active.workspaceId)
 val server get()=prefs.getString("server","").orEmpty()
 val customIds get()=prefs.getString("ids","").orEmpty().lines().filter{it.isNotBlank()}
 fun toast(s:String){Toast.makeText(ctx,s.take(260),Toast.LENGTH_LONG).show()}
 fun boot(){
  if(readyUi)return
  readyUi=true
  load=scope.launch{
   val (m,c)=withContext(disk){
    val stored=loginRoutes.flatMap{route->
     prefs.getString("models.${route.id}",null)?.let{JSONArray(it).readModels().filter{m->m.source==route.id}}.orEmpty()
    }
    (catalog(ctx)+stored) to archive.read()
   }
   models=m
   accounts=accounts+m.mapNotNull{loginBySource[it.source]?.id}
   reloadCustom()
   chats=c
   val last=prefs.getString("last",null)
   if(active.lines.isEmpty()&&draft.isBlank()){
    val lastProject=prefs.getString("lastProject",null)?.takeIf{id->projects.any{it.id==id}}
    active=c.firstOrNull{it.id==last}?:runCatching{ThreadData(id=java.util.UUID.fromString(last).toString(),projectId=lastProject)}.getOrDefault(active)
   }
   if(draft.isBlank())draft=prefs.getString("draft."+active.id,"").orEmpty()
   val had=c.firstOrNull{it.id==last}
   if(server.isNotBlank())accounts=accounts+customVendor.id
   if(had!=null)restoreSelection(had)
  }
  prepare()
 }
 fun prepare(force:Boolean=false){
  if(setupJob?.isActive==true||busy||engine.updates.busy||oauth.busy)return
  setup=Setup("Подготовка среды")
  setupJob=scope.launch{
   try{withContext(Dispatchers.IO){ engine.prepare(force){s->scope.launch{setup=s}} }}
   catch(e:Exception){setup=Setup("Среда не запустилась",0,e.message?:"Ошибка установки")}
  }
 }
 fun reloadCustom(){
  models=models.filter{it.source!=customVendor.id}+customIds.map{Model(customVendor.id,it,it,65536)}
 }
 fun toggle(pref:String,on:Boolean){
  when(pref){
   "editing"->{editing=on;if(!on)setAccess(Approval.Manual)}
   "thinking"->showThinking=on
   "advanced"->advancedTools=on
   "nativeMemory"->nativeMemory=on
   "touch"->tactile=on
   "stats"->showStats=on
   "steps"->showSteps=on
  }
  prefs.edit().putBoolean(pref,on).apply()
 }
 private fun restoreSelection(chat:ThreadData){
  if(chat.model.isEmpty())return
  // A removed connection must not silently route an old chat to another account.
  chosen=chat.model.takeIf{key->models.any{it.key==key&&it.source in accounts}}.orEmpty()
  effort=if(chosen.isEmpty())"inherit" else chat.level
 }
 private fun clearMissingSelection(){
  if(current?.source !in accounts){
   chosen="";effort="inherit";prefs.edit().remove("chosen").remove("effort").apply()
  }
 }
 fun oauthChanged(route:LoginRoute,models:List<Model>){
  require(models.all{it.source==route.id})
  val key="models.${route.id}"
  val connected=models.isNotEmpty()
  if(connected)prefs.edit().putString(key,modelRows(models)).apply() else prefs.edit().remove(key).apply()
  this.models=this.models.filterNot{it.source==route.id}+models
  accounts=if(connected)accounts+route.id else accounts-route.id
  clearMissingSelection()
  if(sheet=="connection"&&picked.id==route.id){
   if(connected)pickModels(route.id) else sheet=""
  }
 }
 fun saveProvider(v:Vendor,secret:String,base:String,ids:List<String>,forget:Boolean=false,after:(String?)->Unit){
  scope.launch{
   try{
    if(v==customVendor&&!forget) {
     require(validBase(base)){"Для HTTP укажите адрес в локальной сети. Для внешнего сервера нужен HTTPS."}
     require(ids.isNotEmpty()&&ids.all{it.length<180 && it.none{c->c.isWhitespace()||c.isISOControl()}}){"Укажите ID модели, по одному в строке"}
    }
    val replacing=v==customVendor&&server!=base
    if(!forget&&v!=customVendor&&secret.isBlank()&&!vault.has(v.id))error("Введите ключ API")
    require(secret.none{it.isISOControl()}){"Проверьте ключ"}
    withContext(disk){
     if(forget||secret.isNotBlank()||replacing)vault.write(v.id,if(forget)"" else secret)
     if(v==customVendor)check(prefs.edit().putString("server",if(forget)"" else base)
      .putString("ids",if(forget)"" else ids.joinToString("\n")).commit())
    }
    if(v==customVendor)reloadCustom()
    accounts=if(forget)accounts-v.id else accounts+v.id
    clearMissingSelection()
    after(null)
    if(forget)sheet="" else pickModels(v.id)
   }catch(e:Exception){after(e.message?:"Не удалось сохранить подключение")}
  }
 }
 fun favorite(m:Model){
  favourites=if(m.key in favourites)favourites-m.key else favourites+m.key
  prefs.edit().putStringSet("fav",favourites).apply()
 }
 fun select(m:Model,lvl:String){
  if(activeBusy){toast("Дождитесь окончания задачи в этом чате");return}
  chosen=m.key;effort=lvl
  recent=(listOf(m.key)+recent).distinct().take(12)
  prefs.edit().putString("chosen",chosen).putString("effort",lvl).putString("recent",recent.joinToString("\n")).apply()
  if(active.lines.isNotEmpty()||chats.any{it.id==active.id})replace(active.copy(model=chosen,level=effort))
  sheet="";panel="";tab=0
 }
 fun prefsFor(v:Vendor){
  if(v.id!=picked.id)oauth.cancel()
  picked=v;sheet="connection"
 }
 fun pickModels(source:String=""){
  if(accounts.isEmpty()){panel="";sheet="";tab=1;return}
  pickerSource=source;sheet="models"
 }
 fun updateDraft(text:String){
  draft=text.take(70000)
  prefs.edit().putString("last",active.id).putString("lastProject",active.projectId).putString("draft."+active.id,draft).apply()
 }
 fun replace(c:ThreadData){
  if(c.id==active.id)active=c
  chats=(listOf(c)+chats.filter{it.id!=c.id}).sortedByDescending{it.time}
  scope.launch(disk){runCatching{ archive.put(c) }.onFailure{scope.launch{toast("Не удалось сохранить историю")}}}
 }
 fun open(t:ThreadData){
  if(importing&&active.id!=t.id){toast("Дождитесь добавления файла");return}
  if(active.id!=t.id){
   if(active.lines.isEmpty()&&(draft.isNotBlank()||attachments.isNotEmpty()))
    replace(active.copy(title=active.title.ifEmpty{"Черновик"},model=chosen,level=effort))
   if(attachments.isNotEmpty())draftFiles[active.id]=attachments
   val chat=chats.firstOrNull{it.id==t.id}?:t
   active=runs[t.id]?.reply?.let(chat::withReply)?:chat
   attachments=draftFiles.remove(t.id).orEmpty()
   draft=prefs.getString("draft."+t.id,"").orEmpty()
   restoreSelection(chat)
  }
  activeRun?.deferred=false
  filtering=false;filter="";sheet="";tab=0;panel="";goBottom++
  prefs.edit().putString("last",t.id).putString("lastProject",t.projectId).apply()
 }
 fun newChat(projectId:String?=active.projectId)=open(ThreadData(projectId=projectId))
 private fun saveProjects(list:List<Project>){
  projects=list
  prefs.edit().putString("projects",JSONArray(list.map{it.asJson()}).toString()).apply()
 }
 fun saveProject(name:String){
  val old=editingProject
  val title=name.trim()
  if(title.isEmpty())return
  if(projects.any{it.id!=old?.id&&it.name.equals(title,true)}){toast("Проект с таким названием уже есть");return}
  val p=old?.copy(name=title)?:Project(title)
  if(old==null){
   if(importing){toast("Дождитесь добавления файла");return}
   if(!engine.folder(p.id).isDirectory){toast("Не удалось создать папку");return}
   saveProjects(listOf(p)+projects)
   newChat(p.id)
  }else saveProjects(projects.map{if(it.id==p.id)p else it})
  sheet=""
 }
 fun removeProject(project:Project){
  if(workspaceBusy(project.id)||importing){toast("Дождитесь завершения задания");return}
  val owned=chats.filter{it.projectId==project.id}
  if(active.projectId==project.id)resetActive(null)
  chats=chats.filterNot{it.projectId==project.id}
  saveProjects(projects-project)
  projectPage=null
  owned.forEach(::deleteSession)
  deleteWorkspace(project.id)
 }
 private fun resetActive(projectId:String?){
  prefs.edit().remove("draft."+active.id).apply()
  draft="";attachments=emptyList()
  active=ThreadData(projectId=projectId)
  prefs.edit().putString("last",active.id).putString("lastProject",projectId).apply()
 }
 fun remove(t:ThreadData){
  if(t.id in runs||importing)return
  if(active.id==t.id)resetActive(t.projectId)
  chats=chats.filter{it.id!=t.id}
  deleteSession(t)
 }
 private fun deleteSession(t:ThreadData){
  draftFiles.remove(t.id)
  prefs.edit().remove("draft."+t.id).apply()
  scope.launch(disk){
   archive.delete(t.id)
   erase(File(engine.user,"chats/"+t.id))
  }
  if(t.projectId==null)deleteWorkspace(t.id)
 }
 private fun deleteWorkspace(id:String){
  features.forgetProject(id)
  scope.launch(disk){
   erase(File(engine.workspace,id))
   erase(File(engine.user,"memory/$id"))
  }
 }
 fun clearMemory(){
  if(busy)return
  val dir=File(engine.user,"memory/"+active.workspaceId)
  erase(dir)
  sheet=""
  toast(if(dir.exists())"Не удалось очистить память" else "Память этой папки очищена")
 }
 fun stop(){activeRun?.stop()}
 fun answer(value:JSONObject,request:JSONObject?=pending){
  val run=activeRun?:return
  if(request==null||request!==run.pending)return
  run.advance()
  scope.launch(Dispatchers.IO){
   runCatching{run.pipe.write(value.put("id",request.getString("id")).put("type","extension_ui_response"))}
    .onFailure{run.pipe.cancel()}
  }
 }
 fun attach(uri:Uri){
  if(importing)return
  if(workspaceBusy(active.workspaceId)){toast("Дождитесь окончания работы с папкой");return}
  importing=true
  val t=active
  scope.launch{
   try {
    val a=withContext(Dispatchers.IO){
     val resolver=ctx.contentResolver
     val name=safeFile(resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:"file.txt")
     val dir=engine.folder(t.workspaceId)
     var f=File(dir,name)
     var i=0
     while(f.exists()||Files.isSymbolicLink(f.toPath())){i++;f=File(dir,"$i-$name")}
     try{
      requireNotNull(resolver.openInputStream(uri)).use{src->f.outputStream().use{out->
       val b=ByteArray(65536);var size=0
       while(true){val n=src.read(b);if(n<0)break;size+=n;require(size<=25*1024*1024){"Файл больше 25 МБ"};out.write(b,0,n)}
      }}
     }catch(e:Exception){f.delete();throw e}
     Attachment(f.name,resolver.getType(uri)?.startsWith("image/")==true)
    }
    if(t.id==active.id){
     attachments=(attachments+a).takeLast(8);filesKey++
     if(active.lines.isEmpty())replace(active.copy(title=active.title.ifBlank{"Файлы проекта"}))
     toast("Добавлен файл "+a.name)
    }
   }catch(e:Exception){toast(e.message?:"Ошибка добавления")}
   finally{importing=false}
  }
 }
 fun send(){
  if(activeBusy||importing)return
  if(oauth.busy)return
  if(engine.updates.busy){toast("Дождитесь обновления OMP");return}
  val text=draft.trim()
  if(text.isEmpty()&&attachments.isEmpty())return
  val slot=(1..RunLimit).firstOrNull{n->runs.values.none{it.slot==n}}
  if(slot==null){sheet="runs";return}
  val model=current
  if(model==null || model.source !in accounts){
   if(accounts.isEmpty()){tab=1;panel="";toast("Подключите провайдера. Черновик сохранён.")}else pickModels()
   return
  }
  if(!setup.ready){if(setup.error.isNotBlank())sheet="runtime" else toast("Подождите, пока среда запустится");return}
  val a=attachments;val original=draft
  val shown=(listOf(text)+a.map{"⌁ "+it.name}).filter{it.isNotBlank()}.joinToString("\n")
  val row=Line("agent",model=model.name)
  val chat=active.copy(title=if(active.lines.isEmpty()&&active.title in listOf("","Файлы проекта","Черновик"))shown.lines().first().take(58) else active.pretty,
   lines=active.lines+Line("user",shown)+row,time=System.currentTimeMillis(),running=true,model=model.key,level=effort)
  if(!busy)try{
   ctx.startForegroundService(Intent(ctx,RunService::class.java))
  }catch(e:IllegalStateException){
   toast("Android не разрешил фоновый запуск. Вернитесь в приложение и повторите.")
   return
  }catch(e:SecurityException){
   toast("Android запретил запуск службы OMP. Проверьте ограничения приложения.")
   return
  }
  val run=LiveRun(chat,slot)
  runs[chat.id]=run
  replace(chat);updateDraft("");attachments=emptyList();goBottom++
  val access=Access(editing,approval,advancedTools,nativeMemory,search.resolve(model))
  val options=features.optionsFor(chat.workspaceId,access.editing)
  val state=Collector(row,showThinking)
  scope.launch{
   var keys=emptyMap<String,String>()
   var err=""
   try{
    withContext(Dispatchers.IO){
     val v=vendor(model.source)
     keys=sessionKeys(v,access.search,vault::read)
     val prompt=features.request(text,a,makePrompt(text,a,model,engine.folder(chat.workspaceId)))
     engine.withRunHome{home->
      val config=Connection(v,model,chat.level,keys,access,server,customIds,options(home))
      var last=0L
      run.pipe.run({engine.session(config,chat.id,chat.workspaceId,home)},prompt){frame->
       val type=frame.optString("type")
       if(type=="extension_ui_request"){
        when(frame.optString("method")){
         "select","confirm","editor","input","form","cancel"->scope.launch{
          if(runs[run.id]===run)run.receive(frame)
         }
         "setStatus","setTitle","notify","setWidget","set_editor_text"->Unit
         else->run.pipe.write(json("type" to "extension_ui_response","id" to frame.optString("id"),"cancelled" to true))
        }
       }
       state.take(frame)
       val now=android.os.SystemClock.uptimeMillis()
       if(now-last>=55||type=="tool_execution_start"||type=="tool_execution_end"||type=="message_end"||type=="agent_start"){
        last=now
        val reply=state.line.redact(keys.values)
        val thinking=state.thinking
        scope.launch{publish(run,reply,thinking)}
       }
      }
     }
    }
   }catch(e:Exception){err=e.message?.take(900)?:"Нет ответа от OMP"}
   finally{
    val stopped=run.pipe.stopped.get()
    val line=state.line
    val info=when{stopped->"Остановлено";err.isNotBlank()->err;else->line.note}
    val result=line.copy(note=info,took=System.currentTimeMillis()-run.startedAt,
     steps=line.steps.map{if(it.phase=="run")it.copy(phase="interrupted")else it}).redact(keys.values)
    runs.remove(chat.id)
    // Keep edits to the title and pin made during generation, even off screen.
    val saved=chats.first{it.id==chat.id}
    replace(saved.withReply(result).copy(running=false))
    if(info.isNotBlank()&&result.body.isEmpty()&&!stopped)restoreFailedDraft(chat.id,original,a)
    filesKey++
    if(!busy)ctx.stopService(Intent(ctx,RunService::class.java))
    RunService.finished(ctx,chat.id,visible,stopped,info.isNotBlank())
   }
  }
 }
 private fun publish(run:LiveRun,reply:Line,thinking:Boolean){
  if(runs[run.id]!==run||run.stopping)return
  run.progress=when{
   reply.steps.lastOrNull()?.phase=="run"->if(reply.steps.last().name=="web_search")"Ищу в интернете" else "Выполняю действие"
   thinking->"Рассуждаю"
   reply.body.isNotEmpty()->"Пишу ответ"
   else->"В работе"
  }
  if(run.reply==reply)return
  run.reply=reply
  if(active.id==run.id)active=active.withReply(reply)
 }
 private fun restoreFailedDraft(id:String,text:String,files:List<Attachment>){
  if(active.id==id){
   if(draft.isBlank()&&attachments.isEmpty()){updateDraft(text);attachments=files}
  }else if(prefs.getString("draft.$id","").isNullOrBlank()&&id !in draftFiles){
   prefs.edit().putString("draft.$id",text).apply()
   if(files.isNotEmpty())draftFiles[id]=files
  }
 }
}

private fun makePrompt(text:String,files:List<Attachment>,model:Model,folder:File):JSONObject{
 val body=if(files.isEmpty())text else text+"\n\nФайлы проекта в рабочей папке\n"+files.joinToString("\n"){"• "+it.name}
 val obj=json("id" to "turn","type" to "prompt","message" to body)
 val images=JSONArray()
 var size=body.toByteArray().size
 if(model.vision)for(a in files.filter{it.image}.take(3)){
  val f=File(folder,a.name)
  if(Files.isSymbolicLink(f.toPath()))continue
  val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true}
  BitmapFactory.decodeFile(f.path,opt);opt.inJustDecodeBounds=false
  while(maxOf(opt.outWidth,opt.outHeight)/opt.inSampleSize.coerceAtLeast(1)>1200)opt.inSampleSize=opt.inSampleSize.coerceAtLeast(1)*2
  val b=BitmapFactory.decodeFile(f.path,opt)?:continue
  val stream=ByteArrayOutputStream()
  b.compress(Bitmap.CompressFormat.JPEG,82,stream);b.recycle()
  val data=Base64.encodeToString(stream.toByteArray(),Base64.NO_WRAP)
  if(data.length+size<940000){images.put(json("type" to "image","mimeType" to "image/jpeg","data" to data));size+=data.length}
 }
 if(images.length()>0)obj.put("images",images)
 return obj
}

internal fun Line.redact(secrets:Collection<String>):Line{
 if(secrets.isEmpty())return this
 fun String.clean()=secrets.fold(this){text,secret->text.sanitize(secret)}
 return copy(body=body.clean(),note=note.clean(),thoughts=thoughts.map{it.copy(text=it.text.clean())},
  steps=steps.map{step->step.copy(args=step.args.clean(),output=step.output.clean(),plan=step.plan.map{phase->
   PlanPhase(phase.name.clean(),phase.tasks.map{PlanTask(it.text.clean(),it.status.clean())})
  })})
}

class Collector(initial:Line,private val showThinking:Boolean=false){
 private var result=initial
 private val body=StringBuilder(initial.body)
 private var past=""
 private val thoughts=mutableListOf<Thought>()
 private var roundStart=0
 private var roundOffset=0
 private var remaining=100_000
 private var blockOffset=0
 private val block=StringBuilder()
 var thinking=false;private set
 val line:Line get(){
  val parts=if(block.isEmpty())thoughts.toList() else thoughts+Thought(block.toString(),blockOffset)
  return result.copy(body=body.toString(),thoughts=parts)
 }
 private fun commitBlock(text:String=block.toString(),after:Int=blockOffset){
  if(text.isNotBlank()&&remaining>0){
   val part=text.trim().take(remaining)
   thoughts.add(Thought(part,after))
   remaining-=part.length
  }
  block.clear()
  thinking=false
 }
 fun take(j:JSONObject){
  val msg=j.optJSONObject("message")
  when(j.optString("type")){
   "message_start"->if(msg?.optString("role")=="assistant"){
    past=if(body.isBlank())"" else body.toString().trimEnd()+"\n\n"
    if(thinking)commitBlock()
    roundStart=thoughts.size
    roundOffset=result.steps.size
   }
   "message_update"->{
    val d=j.optJSONObject("assistantMessageEvent")?:return
    when(d.optString("type")){
     "text_delta"->{
      if(thinking)commitBlock()
      if(body.length<400000)body.append(d.optString("delta").take(400000-body.length))
     }
     "thinking_start","thinking_delta","thinking_end"->if(showThinking){
      val type=d.optString("type")
      if(type=="thinking_start"&&thinking)commitBlock()
      if(!thinking){blockOffset=result.steps.size;thinking=true}
      if(type=="thinking_delta")block.append(d.optString("delta").take(remaining-block.length))
      if(type=="thinking_end")commitBlock(d.optString("content").ifBlank{block.toString()})
     }
    }
   }
   "message_end"->if(msg?.optString("role")=="assistant"){
    val blocks=msg.optJSONArray("content").objects{it}
    val content=blocks.mapNotNull{when{
     it.optString("type")=="text"->it.optString("text")
     it.optString("type")=="thinking"&&it.optBoolean("narration")->it.optString("thinking")
     else->null
    }}.joinToString("\n")
    if(content.isNotBlank())body.clear().append((past+content).take(400000))
    if(thinking)commitBlock()
    // The final message replaces, rather than duplicates, this round's deltas.
    // Preserve positions observed before the final (possibly delayed) envelope.
    if(showThinking&&blocks.any{it.optString("type")=="thinking"||it.optString("type")=="redactedThinking"}){
     val streamed=thoughts.subList(roundStart,thoughts.size)
     val offsets=streamed.map{it.after}
     remaining+=streamed.sumOf{it.text.length}
     streamed.clear()
     var i=0
     for(b in blocks)if(b.optString("type")=="thinking"&&!b.optBoolean("narration")){
      commitBlock(b.optString("thinking"),offsets.getOrNull(i++)?:roundOffset)
     }
    }
    roundStart=thoughts.size
    result=result.copy(tokens=result.tokens+(msg.optJSONObject("usage")?.optInt("totalTokens")?:0),
     note=if(msg.optString("stopReason")=="error")msg.optString("errorMessage","Ошибка провайдера") else result.note)
   }
   "tool_execution_start"->{
    if(thinking)commitBlock()
    result=result.copy(steps=result.steps+Step(j.optString("toolCallId"),j.optString("toolName"),j.optJSONObject("args")?.toString(2)?.take(10000)?:""))
    roundOffset=result.steps.size
   }
   "tool_execution_end"->{
    val payload=j.optJSONObject("result")
    val text=payload?.optJSONArray("content").objects{it.optString("text")}.joinToString("\n").take(20000)
    result=result.copy(steps=result.steps.map{step->
     if(step.id!=j.optString("toolCallId"))return@map step
     val plan=if(step.name=="todo")payload?.optJSONObject("details")?.optJSONArray("phases").objects(PlanPhase::read) else emptyList()
     val details=if(step.name=="web_search")payload?.optJSONObject("details") else null
     val provider=details?.optJSONObject("response")?.optString("provider").orEmpty()
     // OMP returns failed searches as a normal tool result with details.error.
     val failed=j.optBoolean("isError")||!details?.optString("error").isNullOrBlank()
     step.copy(output=text,phase=if(failed)"error" else "done",provider=provider,plan=plan)
    })
   }
   "command_output"->body.append(j.optString("text").take(400000-body.length))
   "response"->if(body.isBlank()){
    val data=j.optJSONObject("data")
    val message=if(j.optString("command")=="compact")data?.optString("summary").orEmpty().ifBlank{"Контекст сжат"}
     else data?.optString("message").orEmpty().ifBlank{"Команда выполнена"}
    body.clear().append(message.take(400000))
   }
  }
 }
}
