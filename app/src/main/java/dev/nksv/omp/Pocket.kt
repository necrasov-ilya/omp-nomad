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
 var sheet by mutableStateOf("")
 var picked by mutableStateOf(vendors.first())
 var pickedLine by mutableStateOf<Line?>(null)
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
 var pending by mutableStateOf<JSONObject?>(null)
 private val waiting=ArrayDeque<JSONObject>()
 var busy by mutableStateOf(false)
 var busyLabel by mutableStateOf("")
 var importing by mutableStateOf(false)
 var runningId by mutableStateOf("")
 var runToken=""
 var startedAt=0L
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
 var pipe:Pipe?=null
 var replyId by mutableStateOf(0)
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
  if(busy){toast("Дождитесь окончания задачи");return}
  chosen=m.key;effort=lvl
  recent=(listOf(m.key)+recent).distinct().take(12)
  prefs.edit().putString("chosen",chosen).putString("effort",lvl).putString("recent",recent.joinToString("\n")).apply()
  if(active.lines.isNotEmpty())replace(active.copy(model=chosen,level=effort))
  sheet="";panel="";tab=0
 }
 fun prefsFor(v:Vendor){picked=v;sheet="connection"}
 fun pickModels(source:String=""){
  if(accounts.isEmpty()){panel="";sheet="";tab=1;return}
  pickerSource=source;sheet="models"
 }
 fun updateDraft(text:String){
  draft=text.take(70000)
  prefs.edit().putString("last",active.id).putString("lastProject",active.projectId).putString("draft."+active.id,draft).apply()
 }
 fun updateChat(c:ThreadData,persist:Boolean=true){
  if(c.id==active.id)active=c
  if(persist){
   chats=(listOf(c)+chats.filter{it.id!=c.id}).sortedByDescending{it.time}
   scope.launch(disk){runCatching{ archive.put(c) }.onFailure{scope.launch{toast("Не удалось сохранить историю")}}}
  }
 }
 fun replace(c:ThreadData)=updateChat(c)
 fun open(t:ThreadData){
  if((busy||importing)&&active.id!=t.id){toast("Дождитесь завершения текущего задания");return}
  if(active.id!=t.id){
   if(active.lines.isEmpty()&&(draft.isNotBlank()||attachments.isNotEmpty()))
    replace(active.copy(title=active.title.ifEmpty{"Черновик"}))
   active=t;attachments=emptyList()
   draft=prefs.getString("draft."+t.id,"").orEmpty()
   restoreSelection(t)
  }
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
   if(busy||importing){toast("Дождитесь завершения задания");return}
   if(!engine.folder(p.id).isDirectory){toast("Не удалось создать папку");return}
   saveProjects(listOf(p)+projects)
   newChat(p.id)
  }else saveProjects(projects.map{if(it.id==p.id)p else it})
  sheet=""
 }
 fun removeProject(project:Project){
  if(busy||importing){toast("Дождитесь завершения задания");return}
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
  if(busy&&t.id==runningId||importing)return
  if(active.id==t.id)resetActive(t.projectId)
  chats=chats.filter{it.id!=t.id}
  deleteSession(t)
 }
 private fun deleteSession(t:ThreadData){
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
 fun stop(){busyLabel="Остановка…";waiting.clear();pending=null;pipe?.cancel()}
 private fun nextRequest(){
  pending=waiting.removeFirstOrNull()
  busyLabel=if(pending==null)"В работе" else "Нужен ответ"
 }
 fun answer(value:JSONObject,request:JSONObject?=pending){
  val a=pending?:return
  if(a!==request)return
  nextRequest()
  val p=pipe?:return
  scope.launch(Dispatchers.IO){runCatching{p.write(value.put("id",a.getString("id")).put("type","extension_ui_response"))}.onFailure{p.cancel()}}
 }
 fun attach(uri:Uri){
  if(importing || busy)return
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
  if(busy||importing)return
  if(oauth.busy){toast("Сначала завершите вход у провайдера");return}
  if(engine.updates.busy){toast("Дождитесь обновления OMP");return}
  val text=draft.trim()
  if(text.isEmpty()&&attachments.isEmpty())return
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
  try{
   ctx.startForegroundService(Intent(ctx,RunService::class.java))
  }catch(e:IllegalStateException){
   toast("Android не разрешил фоновый запуск. Вернитесь в приложение и повторите.")
   return
  }catch(e:SecurityException){
   toast("Android запретил запуск службы OMP. Проверьте ограничения приложения.")
   return
  }
  replace(chat);updateDraft("");attachments=emptyList();goBottom++
  val pipe=Pipe()
  this.pipe=pipe;busy=true;runningId=chat.id;busyLabel="Запускаю OMP"
  val lvl=effort
  val access=Access(editing,approval,advancedTools,nativeMemory,search.resolve(model))
  val start=System.currentTimeMillis()
  runToken=row.id;startedAt=start
  scope.launch{
   val state=Collector(row,showThinking)
   var keys=emptyMap<String,String>()
   var err=""
   try{
    withContext(Dispatchers.IO){
     val v=vendor(model.source)
     keys=sessionKeys(v,access.search,vault::read)
     val options=features.prepare(engine.user,chat.workspaceId,access.editing)
     val config=Connection(v,model,lvl,keys,access,server,customIds,options)
     val prompt=features.request(text,a,makePrompt(text,a,model,engine.folder(chat.workspaceId)))
     var last=0L
     pipe.run({engine.session(config,chat.id,chat.workspaceId)},prompt){frame->
      val type=frame.optString("type")
      if(type=="extension_ui_request"){
       when(frame.optString("method")){
        "select","confirm","editor","input","form"->scope.launch{
         if(this@Pocket.pipe===pipe&&!pipe.stopped.get()){
          if(pending==null){pending=frame;busyLabel="Нужен ответ"} else waiting.addLast(frame)
         }
        }
        "cancel"->scope.launch{
         if(this@Pocket.pipe===pipe){
          val id=frame.optString("targetId")
          if(pending?.optString("id")==id)nextRequest() else waiting.removeAll{it.optString("id")==id}
         }
        }
        "setStatus","setTitle","notify","setWidget","set_editor_text"->Unit
        else->pipe.write(json("type" to "extension_ui_response","id" to frame.optString("id"),"cancelled" to true))
       }
      }
      state.take(frame)
      val now=System.currentTimeMillis()
      if(now-last>70 || type in listOf("tool_execution_start","tool_execution_end","message_end","agent_start")){
       last=now
       val r=state.line.redact(keys.values)
       scope.launch{
        if(busy && runningId==chat.id && this@Pocket.pipe===pipe){
         updateChat(active.copy(lines=chat.lines.dropLast(1)+r),false)
         if(pending==null&&!pipe.stopped.get())busyLabel=when{
          r.steps.lastOrNull()?.phase=="run"->if(r.steps.last().name=="web_search")"Ищу в интернете" else "Выполняю действие"
          r.body.isNotEmpty()->"Пишу ответ"
          else->"В работе"
         }
         replyId++
        }
       }
      }
     }
    }
   }catch(e:Exception){err=e.message?.take(900)?:"Нет ответа от OMP"}
   finally{
    val info=when{pipe.stopped.get()->"Остановлено";err.isNotBlank()->err;else->state.line.note}
    val result=state.line.copy(note=info,took=System.currentTimeMillis()-start,
     steps=state.line.steps.map{if(it.phase=="run")it.copy(phase="interrupted")else it}).redact(keys.values)
    replace(active.copy(lines=chat.lines.dropLast(1)+result,running=false))
    if(info.isNotBlank()&&result.body.isEmpty()&&draft.isBlank()&&!pipe.stopped.get()){updateDraft(original);attachments=a}
    busy=false;runningId="";pending=null;waiting.clear();this@Pocket.pipe=null;filesKey++;replyId++
    ctx.stopService(Intent(ctx,RunService::class.java))
    RunService.finished(ctx,chat.id,visible,pipe.stopped.get(),info.isNotBlank())
   }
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
 return copy(body=body.clean(),note=note.clean(),thinking=thinking.clean(),
  steps=steps.map{it.copy(args=it.args.clean(),output=it.output.clean())})
}

class Collector(var line:Line,private val showThinking:Boolean=false){
 private var past=""
 private var pastThinking=""
 private var blockStart=0
 fun take(j:JSONObject){
  val msg=j.optJSONObject("message")
  when(j.optString("type")){
   "message_start"->if(msg?.optString("role")=="assistant"){
    past=if(line.body.isBlank())"" else line.body.trimEnd()+"\n\n"
    pastThinking=if(line.thinking.isBlank())"" else line.thinking.trimEnd()+"\n\n"
   }
   "message_update"->{
    val d=j.optJSONObject("assistantMessageEvent")?:return
    when(d.optString("type")){
     "text_delta"->line=line.copy(body=(line.body+d.optString("delta")).take(400000))
     "thinking_start"->if(showThinking){
      val prefix=if(line.thinking.isBlank())"" else (line.thinking.trimEnd()+"\n\n").take(100000)
      blockStart=prefix.length;line=line.copy(thinking=prefix)
     }
     "thinking_delta"->if(showThinking)line=line.copy(thinking=(line.thinking+d.optString("delta")).take(100000))
     "thinking_end"->if(showThinking&&d.has("content"))line=line.copy(thinking=(line.thinking.take(blockStart)+d.optString("content")).take(100000))
    }
   }
   "message_end"->if(msg?.optString("role")=="assistant"){
    val blocks=msg.optJSONArray("content").objects{it}
    val content=blocks.mapNotNull{when{
     it.optString("type")=="text"->it.optString("text")
     it.optString("type")=="thinking"&&it.optBoolean("narration")->it.optString("thinking")
     else->null
    }}.joinToString("\n")
    val thoughts=if(showThinking)blocks.filter{it.optString("type")=="thinking"&&!it.optBoolean("narration")}.joinToString("\n\n"){it.optString("thinking")} else ""
    line=line.copy(body=if(content.isNotBlank())(past+content).take(400000) else line.body,
     thinking=if(showThinking&&blocks.any{it.optString("type") in listOf("thinking","redactedThinking")})(pastThinking+thoughts).take(100000).trimEnd() else line.thinking,
     tokens=line.tokens+(msg.optJSONObject("usage")?.optInt("totalTokens")?:0),
     note=if(msg.optString("stopReason")=="error")msg.optString("errorMessage","Ошибка провайдера") else line.note)
   }
   "tool_execution_start"->line=line.copy(steps=line.steps+Step(j.optString("toolCallId"),j.optString("toolName"),j.optJSONObject("args")?.toString(2)?.take(10000)?:""))
   "tool_execution_end"->{
    val result=j.optJSONObject("result")
    val text=result?.optJSONArray("content").objects{it.optString("text")}.joinToString("\n").take(20000)
    line=line.copy(steps=line.steps.map{step->
     if(step.id!=j.optString("toolCallId"))return@map step
     val details=if(step.name=="web_search")result?.optJSONObject("details") else null
     val provider=details?.optJSONObject("response")?.optString("provider").orEmpty()
     // OMP returns failed searches as a normal tool result with details.error.
     val failed=j.optBoolean("isError")||!details?.optString("error").isNullOrBlank()
     step.copy(output=text,phase=if(failed)"error" else "done",provider=provider)
    })
   }
   "command_output"->line=line.copy(body=(line.body+j.optString("text")).take(400000))
   "response"->if(line.body.isBlank()){
    val data=j.optJSONObject("data")
    val message=if(j.optString("command")=="compact")data?.optString("summary").orEmpty().ifBlank{"Контекст сжат"}
     else data?.optString("message").orEmpty().ifBlank{"Команда выполнена"}
    line=line.copy(body=message.take(400000))
   }
  }
 }
}
