package dev.nksv.omp

import android.app.*
import android.content.*
import android.net.Uri
import android.provider.OpenableColumns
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
// Keep only file names relative to this chat’s workspace. The imported bytes already live there.
private fun SharedPreferences.draftAttachments(id:String):List<Attachment>{
 val raw=getString("draftFiles.$id",null)?:return emptyList()
 return runCatching{JSONArray(raw).readFiles()}.getOrDefault(emptyList())
}
private fun SharedPreferences.Editor.storeDraft(id:String,text:String,files:List<Attachment>)=apply{
 if(text.isEmpty())remove("draft.$id") else putString("draft.$id",text)
 if(files.isEmpty())remove("draftFiles.$id")
 else putString("draftFiles.$id",files.asFiles().toString())
}
private const val DraftDelayMs=300L
private const val ServerContextKey="server.contextWindow"
private const val ServerReplyKey="server.maxTokens"
private val unsafeName=Regex("""[^\p{L}\p{N}_. -]""")
private const val NameByteLimit=240 // Reserve space for the collision prefix on 255-byte file systems.
private const val NameCharLimit=110
fun safeFile(name:String):String{
 val safe=name.replace(unsafeName,"_").trim{it.isWhitespace()||it=='.'}.ifBlank{"document.txt"}
 val ext=safe.substringAfterLast('.',"").takeIf{it.length in 1..16}?.let{".$it"}.orEmpty()
 var stem=safe.dropLast(ext.length).take(NameCharLimit-ext.length)
 val remaining=NameByteLimit-ext.toByteArray().size
 while(stem.toByteArray().size>remaining)stem=stem.dropLast(1)
 return stem.dropLastWhile{it.isHighSurrogate()}.trimEnd()+ext
}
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
 internal val searchAccounts get()=current.let{model->
  searchProfiles.filter{it.source in accounts&&it.availableFor(model)}
 }
 internal fun searchRoute(choice:SearchChoice=search)=choice.resolve(current,accounts)
 internal val searchSummary get()=search.summary(current,accounts)
 private var connectingForSearch=false
 internal fun connectSearchChatGPT(){
  prefsFor(vendor("oauth-openai-codex"))
  connectingForSearch=true
 }
 internal fun chooseSearch(choice:SearchChoice){
  prefs.edit().putString("webSearch",choice.encode()).apply()
  search=choice
  sheet=PocketSheet.None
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
 private val bundledModels by lazy{catalog(ctx)}
 internal val nanoProOnly get()=prefs.contains(NanoProKey)
 private val archive=Archive(File(ctx.filesDir,"messages"))
 private var finishingRuns=0
 var setup by mutableStateOf(Setup());private set
 var readyUi by mutableStateOf(false)
 var models by mutableStateOf<List<Model>>(emptyList())
 var accounts by mutableStateOf(vendors.filter{vault.has(it.id)}.map{it.id}.toSet())
 // Store provider/model keys in display order. Older builds used an unordered star set.
 var favourites by mutableStateOf(readModelPins(prefs))
  private set
 var pinnedOnly by mutableStateOf(prefs.getBoolean("modelPinsOnly",false)&&favourites.isNotEmpty())
  private set
 internal var pickerEfforts=false
  private set
 var recent by mutableStateOf(prefs.getString("recent","").orEmpty().split('\n').filter{it.isNotBlank()})
 var chosen by mutableStateOf(prefs.getString("chosen","").orEmpty())
 var effort by mutableStateOf(prefs.getString("effort","inherit").orEmpty())
 internal var draftExpanded by mutableStateOf(false)
 // Applies to the next prompt only. Never persist as a provider thinking level.
 internal var orchestration by mutableStateOf(false)
 // Priority is explicitly armed for one run only. Never copy it into history,
 // a branch, or a retry, and never carry it across accounts.
 internal var fastFor by mutableStateOf<String?>(null)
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
 internal var tab by mutableStateOf(Tabs.Chat)
 internal var panel by mutableStateOf(PocketPanel.None)
 private var currentSheet by mutableStateOf(PocketSheet.None)
 internal var sheet:PocketSheet
  get()=currentSheet
  set(value){
   // A system Back, swipe or notification can replace the sheet without its close callback.
   // Starting the provider's browser leaves the sheet in place.
   if(currentSheet==PocketSheet.Connection&&value!=PocketSheet.Connection){
    connectingForSearch=false
    oauth.cancel()
   }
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
  sheet=PocketSheet.Steps
 }
 internal var file by mutableStateOf<PreviewFile?>(null)
 var filesKey by mutableIntStateOf(0)
 var filtering by mutableStateOf(false)
 var filter by mutableStateOf("")
 var chats by mutableStateOf<List<ThreadData>>(emptyList())
 var projects by mutableStateOf(savedProjects(prefs.getString("projects",null)));private set
 var projectPage by mutableStateOf<String?>(null)
 var editingProject by mutableStateOf<Project?>(null)
 private var previousChat:ThreadData? by mutableStateOf(null)
 internal val composingInProject get()=previousChat!=null
 internal var focusProjectInput=false
 internal var focusRequest by mutableIntStateOf(0)
 internal var fromProject by mutableStateOf(false)
  private set
 val project get()=projects.find{it.id==active.projectId}
 var active by mutableStateOf(ThreadData())
 var draft by mutableStateOf("");private set
 private var draftJob:Job?=null
 private var draftFiles by mutableStateOf<List<Attachment>>(emptyList())
 var attachments:List<Attachment>
  get()=draftFiles
  set(value){
   if(value==draftFiles)return
   draftFiles=value
   saveDraft()
  }
 internal val runs=mutableStateMapOf<String,LiveRun>()
 internal val activeRun get()=runs[active.id]
 val activeBusy get()=activeRun!=null
 val pending get()=activeRun?.pending
 val busy get()=runs.isNotEmpty()
 val busyLabel get()=if(runs.size==1)runs.values.first().label else "Активные задачи: ${runs.size} из $RunLimit"
 internal val importBlocked get()=runs.values.any{it.workspace==active.workspaceId&&it.id!=active.id}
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
 internal var pendingFork by mutableStateOf<ForkRequest?>(null)
 internal var forking by mutableStateOf(false)
  private set
 var pickerSource by mutableStateOf("")
 private var setupJob:Job?=null
 val current by derivedStateOf{
  val key=chosen
  models.find{it.key==key}
 }
 val home get()=engine.folder(active.workspaceId)
 val server get()=prefs.getString("server","").orEmpty()
 val customIds get()=prefs.getString("ids","").orEmpty().lines().filter{it.isNotBlank()}
 val customLimits get()=ServerLimits.parse(prefs.getString(ServerContextKey,null),prefs.getString(ServerReplyKey,null))?:ServerLimits()
 fun toast(s:String){Toast.makeText(ctx,s.take(260),Toast.LENGTH_LONG).show()}
 fun boot(){
  if(readyUi)return
  readyUi=true
  val initialId=active.id
  load=scope.launch{
   val (m,c)=withContext(disk){
    clearOldExports(ctx)
    val stored=loginRoutes.flatMap{route->
     savedModels(prefs.getString("models.${route.id}",null),route.id)
    }
    (bundledModels.withNanoFilter(prefs.getStringSet(NanoProKey,null))+stored) to archive.read()
   }
   models=m
   accounts=accounts+m.mapNotNull{loginBySource[it.source]?.id}
   reloadCustom()
   chats=(chats+c).distinctBy{it.id}.sortedByDescending{it.time}
   if(server.isNotBlank())accounts=accounts+customVendor.id
   if(active.id==initialId&&active.lines.isEmpty()&&draft.isEmpty()&&attachments.isEmpty()&&!importing){
    val last=prefs.getString("last",null)
    val lastProject=prefs.getString("lastProject",null)?.takeIf{id->projects.any{it.id==id}}
    val saved=chats.firstOrNull{it.id==last}
    active=saved?:runCatching{ThreadData(id=java.util.UUID.fromString(last).toString(),projectId=lastProject)}.getOrDefault(active)
    readDraft()
    if(saved!=null)restoreSelection(saved)
   }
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
  val limits=customLimits
  models=models.filter{it.source!=customVendor.id}+customIds.map{Model(customVendor.id,it,it,limits.contextWindow)}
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
  if(search.service==SearchService.ModelAccount&&search.source !in accounts){
   search=SearchChoice()
   prefs.edit().remove("webSearch").apply()
  }
  if(current?.source !in accounts){
   fastFor=null
   chosen="";effort="inherit";prefs.edit().remove("chosen").remove("effort").apply()
  }
 }
 fun oauthChanged(route:LoginRoute,models:List<Model>){
  require(models.all{it.source==route.id})
  if(fastFor?.substringBefore('/')==route.id)fastFor=null
  val key="models.${route.id}"
  val connected=models.isNotEmpty()
  if(connected)prefs.edit().putString(key,modelRows(models)).apply() else prefs.edit().remove(key).apply()
  this.models=this.models.filterNot{it.source==route.id}+models
  accounts=if(connected)accounts+route.id else accounts-route.id
  clearMissingSelection()
  if(sheet==PocketSheet.Connection&&picked.id==route.id){
   if(connectingForSearch)sheet=PocketSheet.Search
   else if(connected)pickModels(route.id) else sheet=PocketSheet.None
  }
 }
 fun saveProvider(v:Vendor,secret:String,base:String,ids:List<String>,forget:Boolean=false,limits:ServerLimits=customLimits,proOnly:Boolean=false,after:(String?)->Unit){
  scope.launch{
   try{
    if(v==customVendor&&!forget) {
     require(validBase(base)){"Для HTTP укажите адрес в локальной сети. Для внешнего сервера нужен HTTPS."}
     require(ids.isNotEmpty()&&ids.all{it.length<180 && it.none{c->c.isWhitespace()||c.isISOControl()}}){"Укажите ID модели, по одному в строке"}
    }
    val replacing=v==customVendor&&server!=base
    if(!forget&&v!=customVendor&&secret.isBlank()&&!vault.has(v.id))error("Введите ключ API")
    require(secret.none{it.isISOControl()}){"Проверьте ключ"}
    // Fetch before writing anything. A failed refresh must keep the previous key,
    // model selection and Pro list, without blocking chat persistence on disk.
    val usePro=v.id=="nanogpt"&&!forget&&proOnly
    val proIds=if(usePro)withContext(Dispatchers.IO){loadNanoProIds(bundledModels)} else null
    if(busy)error("Дождитесь окончания задачи")
    if((forget||secret.isNotBlank())&&fastFor?.substringBefore('/')==v.id)fastFor=null
    withContext(disk){
     if(forget||secret.isNotBlank()||replacing)vault.write(v.id,if(forget)"" else secret)
     if(v.id=="nanogpt"){
      val edit=prefs.edit()
      if(proIds!=null)edit.putStringSet(NanoProKey,proIds) else edit.remove(NanoProKey)
      check(edit.commit())
     }
     if(v==customVendor){
      val edit=prefs.edit()
      if(forget)edit.remove("server").remove("ids").remove(ServerContextKey).remove(ServerReplyKey)
      else edit.putString("server",base).putString("ids",ids.joinToString("\n"))
       .putString(ServerContextKey,limits.contextWindow.toString()).putString(ServerReplyKey,limits.maxTokens.toString())
      check(edit.commit())
     }
    }
    if(v.id=="nanogpt"){
     val extra=models.filter{it.source in loginBySource||it.source==customVendor.id}
     models=bundledModels.withNanoFilter(proIds)+extra
    }
    if(v==customVendor)reloadCustom()
    accounts=if(forget)accounts-v.id else accounts+v.id
    clearMissingSelection()
    after(null)
    if(forget)sheet=PocketSheet.None else pickModels(v.id)
   }catch(e:Exception){after(e.message?:"Не удалось сохранить подключение")}
  }
 }
 fun favorite(m:Model){
  savePins(if(m.key in favourites)favourites-m.key else favourites+m.key,pinnedOnly)
 }
 private fun savePins(keys:List<String>,only:Boolean){
  favourites=keys
  pinnedOnly=only&&keys.isNotEmpty()
  prefs.edit().putString("modelPins",JSONArray(keys).toString())
   .putBoolean("modelPinsOnly",pinnedOnly).remove("fav").apply()
 }
 internal fun showPinnedOnly(only:Boolean)=savePins(favourites,only)
 internal fun swapPins(first:Model,second:Model){
  val a=favourites.indexOf(first.key)
  val b=favourites.indexOf(second.key)
  if(a<0||b<0||a==b)return
  savePins(favourites.toMutableList().apply{set(a,second.key);set(b,first.key)},pinnedOnly)
 }
 fun select(m:Model,lvl:String){
  if(activeBusy){toast("Дождитесь окончания задачи в этом чате");return}
  orchestration=false
  if(m.key!=chosen)fastFor=null
  chosen=m.key;effort=lvl
  recent=(listOf(m.key)+recent).distinct().take(12)
  prefs.edit().putString("chosen",chosen).putString("effort",lvl).putString("recent",recent.joinToString("\n")).apply()
  if(active.lines.isNotEmpty()||chats.any{it.id==active.id})replace(active.copy(model=chosen,level=effort))
  sheet=PocketSheet.None;panel=PocketPanel.None
  if(!composingInProject)tab=Tabs.Chat
 }
 fun prefsFor(v:Vendor){
  if(v.id!=picked.id){
   connectingForSearch=false
   oauth.cancel()
  }
  picked=v;sheet=PocketSheet.Connection
 }
 fun pickModels(source:String="",efforts:Boolean=false){
  if(accounts.isEmpty()){if(!leaveProject())return;panel=PocketPanel.None;sheet=PocketSheet.None;tab=Tabs.Providers;return}
  pickerEfforts=efforts;pickerSource=source;sheet=PocketSheet.Models
 }
 fun updateDraft(text:String){
  draft=text.take(DraftLimit)
  // Avoid rewriting all preferences for every keystroke. A chat change or onStop flushes immediately.
  draftJob?.cancel()
  draftJob=scope.launch{delay(DraftDelayMs);draftJob=null;saveDraft()}
 }
 private fun readDraft(){
  fastFor=null
  draftExpanded=false;orchestration=false
  draft=prefs.getString("draft."+active.id,"").orEmpty()
  draftFiles=prefs.draftAttachments(active.id)
 }
 private fun saveDraft(){
  draftJob?.cancel();draftJob=null
  prefs.edit().putString("last",active.id).putString("lastProject",active.projectId)
   .storeDraft(active.id,draft,draftFiles).apply()
 }
 internal fun flushDraft(){
  if(draftJob!=null)saveDraft()
 }
 fun insertRequest(row:Line){
  if(importing){toast(ctx.getString(R.string.import_wait));return}
  val index=active.lines.indexOfLast{it.id==row.id}
  if(index<=0)return
  val user=active.lines.subList(0,index).lastOrNull{it.who=="user"}?:return
  val (text,files)=user.requestParts()
  val combined=(attachments+files).distinctBy{it.name}
  val merged=when{
   text.isBlank()||text==draft->draft
   draft.isEmpty()->text
   else->draft+"\n"+text
  }
  if(combined.size>AttachmentLimit){toast(ctx.getString(R.string.draft_limit_files,AttachmentLimit));return}
  if(merged.length>DraftLimit){toast(ctx.getString(R.string.draft_limit_insert));return}
  draft=merged;draftFiles=combined;saveDraft()
  filtering=false;filter="";goBottom++
 }
 internal fun acceptSharedText(text:String){
  scope.launch{
   // On a cold share the last chat and its draft may still be loading.
   load?.join()
   if(draft!=text&&text.isNotBlank()){
    val merged=if(draft.isEmpty())text else draft+"\n"+text
    if(merged.length>DraftLimit)toast(ctx.getString(R.string.draft_limit_share))
    else {updateDraft(merged);flushDraft()}
   }
   if(!composingInProject)tab=Tabs.Chat
   panel=PocketPanel.None;sheet=PocketSheet.None
  }
 }
 // Android can reclaim this process while its document or voice picker is open.
 internal fun externalInputOwner():String{
  if(load?.isActive==true&&draft.isEmpty()&&attachments.isEmpty())
   prefs.getString("last",null)?.let{return it}
  saveDraft()
  return active.id
 }
 internal fun acceptPickedFiles(chatId:String?,files:List<Uri>,finish:()->Unit={}){
  if(files.isEmpty()){finish();return}
  scope.launch{
   try{
    load?.join()
    if(active.id==chatId)startAttachmentImport(files)?.join()
    else toast(ctx.getString(R.string.import_chat_changed))
   }finally{finish()}
  }
 }
 internal fun acceptSystemVoice(chatId:String,text:String){
  scope.launch{
   load?.join()
   appendDictation(chatId,text)
  }
 }
 fun appendDictation(chatId:String,text:String):Boolean{
  val phrase=text.trim()
  if(phrase.isEmpty())return false
  val here=active.id==chatId
  if(!here&&chats.none{it.id==chatId}){
   toast(ctx.getString(R.string.draft_voice_missing))
   return false
  }
  val before=if(here)draft else prefs.getString("draft.$chatId","").orEmpty()
  val merged=before+(if(before.isEmpty()||before.last().isWhitespace())"" else " ")+phrase
  if(merged.length>DraftLimit){
   toast(ctx.getString(R.string.draft_voice_full))
   return false
  }
  if(here){updateDraft(merged);flushDraft()}
  else {
   prefs.edit().putString("draft.$chatId",merged).apply()
   toast(ctx.getString(R.string.draft_voice_restored))
  }
  return true
 }
 fun replace(c:ThreadData){
  // Pinning or renaming from the drawer may pass an older copy of the running chat.
  val live=if(c.running)runs[c.id]?.reply else null
  saveThread(if(live==null)c else c.withReply(live))
 }
 private fun saveThread(c:ThreadData):Job{
  if(c.id==active.id)active=c
  chats=(listOf(c)+chats.filter{it.id!=c.id}).sortedByDescending{it.time}
  return scope.launch(disk){runCatching{archive.put(c)}.onFailure{scope.launch{toast("Не удалось сохранить историю")}}}
 }
 internal fun background(){
  visible=false
  flushDraft()
  for(run in runs.values)checkpoint(run)
 }
 private fun checkpoint(run:LiveRun){
  val reply=run.reply?:return
  val chat=chats.firstOrNull{it.id==run.id&&it.running}?:return
  if(chat.lines.lastOrNull()==reply)return
  run.checkpointAt=android.os.SystemClock.elapsedRealtime()
  saveThread(chat.withReply(reply))
 }
 private fun archiveDraft(){
  flushDraft()
  if(active.lines.isEmpty()&&(draft.isNotBlank()||attachments.isNotEmpty()))
   replace(active.copy(title=active.title.ifEmpty{"Черновик"},model=chosen,level=effort))
 }
 fun open(t:ThreadData){
  if(importing&&active.id!=t.id){toast(ctx.getString(R.string.import_wait));return}
  fromProject=false;previousChat=null
  switchThread(t)
  activeRun?.deferred=false
  filtering=false;filter="";sheet=PocketSheet.None;tab=Tabs.Chat;panel=PocketPanel.None;goBottom++
  prefs.edit().putString("last",t.id).putString("lastProject",t.projectId).apply()
 }
 fun newChat(projectId:String?=active.projectId)=open(ThreadData(projectId=projectId))
 internal fun forkChat(chat:ThreadData,at:Line?=chat.lines.lastOrNull(),regenerate:Boolean=false){
  if(at==null||forking)return
  val source=if(active.id==chat.id)active else chats.find{it.id==chat.id}?:return
  if(source.id in runs||source.running){toast("Дождитесь окончания задачи в этом чате");return}
  if(importing){toast(ctx.getString(R.string.import_wait));return}
  val request=source.branch(active.id,at,regenerate)?:return
  sheet=PocketSheet.None
  pendingFork=request
 }
 internal fun confirmFork(request:ForkRequest){
  if(forking||pendingFork!==request)return
  val source=request.source
  val child=request.child
  fun currentSource()=if(active.id==source.id)active else chats.find{it.id==source.id}
  fun valid()=pendingFork===request&&active.id==request.origin&&!importing&&
   source.id !in runs&&source==currentSource()
  if(!valid()){pendingFork=null;return}
  val retry=request.retry?.requestParts()
  forking=true
  scope.launch{
   val sessions=File(engine.user,"chats")
   try{
    val native=withContext(disk){
     val copied=request.createSession(sessions)
     try{archive.put(child)}catch(e:Exception){erase(File(sessions,child.id));throw e}
     copied
    }
    // A notification or share intent may have switched chats while the disk
    // copy was running. Never send a replay into that chat or touch its draft.
    if(!valid()){
     withContext(disk){archive.delete(child.id);erase(File(sessions,child.id))}
     return@launch
    }
    chats=listOf(child)+chats
    pendingFork=null
    open(child)
    if(!native)toast("История восстановлена по сообщениям без служебного журнала OMP")
    if(retry!=null){
     orchestration=request.retry.orchestrated
     draft=retry.first
     draftFiles=retry.second
     saveDraft()
     send()
    }
   }catch(e:CancellationException){throw e}
   catch(_:Exception){toast("Не удалось создать ветку. Проверьте свободное место.")}
   finally{
    if(pendingFork===request)pendingFork=null
    forking=false
   }
  }
 }
 private fun saveProjects(list:List<Project>){
  projects=list
  prefs.edit().putString("projects",JSONArray(list.map{it.asJson()}).toString()).apply()
 }
 private fun switchThread(t:ThreadData){
  if(active.id==t.id)return
  pendingFork=null
  archiveDraft()
  val chat=chats.firstOrNull{it.id==t.id}?:t
  active=runs[t.id]?.reply?.let(chat::withReply)?:chat
  readDraft()
  restoreSelection(chat)
 }
 internal fun openProject(id:String,focusInput:Boolean=true){
  if(projects.none{it.id==id})return
  if(importing){toast(ctx.getString(R.string.import_wait));return}
  if(projectPage!=id)leaveProject()
  projectPage=id;tab=Tabs.Projects;panel=PocketPanel.None;sheet=PocketSheet.None
  fromProject=false
  focusProjectInput=focusInput
 }
 // A project has one pending first message. Keep its file picker, model, voice
 // input and persisted text bound to the same ID until a request really starts.
 internal suspend fun prepareProjectInput(id:String){
  load?.join()
  if(tab!=Tabs.Projects||projectPage!=id||composingInProject||projects.none{it.id==id})return
  val savedId=prefs.getString("projectDraft.$id",null)
  val saved=chats.find{it.id==savedId}?:active.takeIf{it.id==savedId}
  val draftThread=saved?.takeIf{it.projectId==id&&it.lines.isEmpty()}?:ThreadData(projectId=id)
  previousChat=active
  switchThread(draftThread)
  prefs.edit().putString("projectDraft.$id",draftThread.id).apply()
 }
 internal fun newProjectMessage(){
  val id=projectPage?:return
  if(importing){toast(ctx.getString(R.string.import_wait));return}
  if(!composingInProject)return
  if(draft.isNotBlank()||attachments.isNotEmpty()){
   switchThread(ThreadData(projectId=id))
   prefs.edit().putString("projectDraft.$id",active.id).apply()
  }
  focusProjectInput=true
  focusRequest++
 }
 internal fun leaveProject():Boolean{
  val previous=previousChat?:return true
  if(importing){toast(ctx.getString(R.string.import_wait));return false}
  previousChat=null
  switchThread(previous)
  prefs.edit().putString("last",active.id).putString("lastProject",active.projectId).apply()
  return true
 }
 internal fun openProjectChat(id:String,chat:ThreadData=ThreadData(projectId=id)):Boolean{
  if(projects.none{it.id==id}||chat.projectId!=id)return false
  if(importing){toast(ctx.getString(R.string.import_wait));return false}
  open(chat)
  fromProject=true
  return true
 }
 internal fun toggleProjectPin(id:String){
  saveProjects(projects.map{if(it.id==id)it.copy(pinned=!it.pinned) else it})
 }
 fun saveProject(name:String,icon:String=editingProject?.icon?:"folder",color:String=editingProject?.color?:"neutral"){
  val old=editingProject
  val title=name.trim()
  if(title.isEmpty())return
  if(projects.any{it.id!=old?.id&&it.name.equals(title,true)}){toast("Проект с таким названием уже есть");return}
  val p=if(old==null)Project(title,icon=icon,color=color)
   else projects.find{it.id==old.id}?.copy(name=title,icon=icon,color=color)?:return
  if(old==null){
   if(importing){toast(ctx.getString(R.string.import_wait));return}
   if(!engine.folder(p.id).isDirectory){toast("Не удалось создать папку");return}
   saveProjects(listOf(p)+projects)
   openProject(p.id)
  }else{
   saveProjects(projects.map{if(it.id==p.id)p else it})
   syncProjectShortcut(p)
  }
  sheet=PocketSheet.None
 }
 fun removeProject(project:Project){
  if(projects.none{it.id==project.id})return
  if(workspaceBusy(project.id)||importing||forking||load?.isActive==true){toast("Дождитесь завершения задания");return}
  if(active.projectId==project.id)leaveProject()
  if(previousChat?.projectId==project.id)previousChat=ThreadData()
  prefs.edit().remove("projectDraft."+project.id).apply()
  val owned=chats.filter{it.projectId==project.id}
  if(active.projectId==project.id)resetActive(null)
  chats=chats.filterNot{it.projectId==project.id}
  saveProjects(projects.filterNot{it.id==project.id})
  syncProjectShortcut(project,removed=true)
  if(projectPage==project.id)projectPage=null
  if(editingProject?.id==project.id)editingProject=null
  if(pendingFork?.source?.projectId==project.id)pendingFork=null
  owned.forEach(::deleteSession)
  deleteWorkspace(project.id)
 }
 private fun resetActive(projectId:String?){
  fromProject=false;previousChat=null
  fastFor=null
  draftExpanded=false;orchestration=false
  draftJob?.cancel();draftJob=null
  prefs.edit().storeDraft(active.id,"",emptyList()).apply()
  draft="";draftFiles=emptyList()
  filtering=false;filter=""
  active=ThreadData(projectId=projectId)
  prefs.edit().putString("last",active.id).putString("lastProject",projectId).apply()
 }
 fun remove(t:ThreadData){
  if(importing){toast(ctx.getString(R.string.import_wait));return}
  if(t.id in runs)return
  if(previousChat?.id==t.id)previousChat=ThreadData()
  if(active.id==t.id)resetActive(t.projectId)
  chats=chats.filter{it.id!=t.id}
  deleteSession(t)
 }
 private fun deleteSession(t:ThreadData){
  prefs.edit().storeDraft(t.id,"",emptyList()).apply()
  scope.launch(disk){
   archive.delete(t.id)
   erase(File(engine.user,"chats/"+t.id))
  }
  if(t.projectId==null&&chats.none{it.workspaceId==t.workspaceId})deleteWorkspace(t.workspaceId)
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
  sheet=PocketSheet.None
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
 fun attach(uri:Uri)=attach(listOf(uri))
 fun attach(items:List<Uri>){startAttachmentImport(items)}
 private fun startAttachmentImport(items:List<Uri>):Job?{
  if(items.isEmpty()||importing)return null
  val room=AttachmentLimit-attachments.size
  if(room<=0){toast(ctx.getString(R.string.import_full,AttachmentLimit));return null}
  if(importBlocked){toast(ctx.getString(R.string.import_busy));return null}
  return importDocuments(items,active.workspaceId,source=false)
 }
 internal fun importSources(id:String,items:List<Uri>){
  if(items.isEmpty())return
  scope.launch{
   // Android may have restarted while the system picker was open.
   load?.join()
   if(projects.none{it.id==id})return@launch
   if(importing||workspaceBusy(id)){toast(ctx.getString(R.string.import_busy));return@launch}
   importDocuments(items,id,source=true)
  }
 }
 private fun importDocuments(items:List<Uri>,workspaceId:String,source:Boolean):Job{
  val selected=items.distinct()
  val owner=active
  importing=true
  return scope.launch{
   val added=mutableListOf<Attachment>()
   val errors=mutableListOf<String>()
   try{
    // Copy sequentially. A failed item must not roll back the other files or their chips.
    for(uri in selected){
     if(!source&&attachments.size>=AttachmentLimit)break
     val item=try{withContext(Dispatchers.IO){importFile(workspaceId,uri,source)}}
     catch(e:CancellationException){throw e}
     catch(e:Exception){
      errors+=importError(e)
      continue
     }
     added+=item
     filesKey++
     // Sources belong to a project, even when the current draft belongs to another workspace.
     if(source)continue
     if(owner.id!=active.id)return@launch
     attachments=attachments+item
     if(added.size==1&&active.lines.isEmpty())replace(active.copy(title=active.title.ifBlank{"Файлы проекта"}))
    }
    val skipped=selected.size-added.size-errors.size
    toast(buildString{
     if(added.size==1&&errors.isEmpty()&&skipped==0)append(ctx.getString(R.string.draft_file_added,added.first().name))
     else append(ctx.getString(R.string.draft_files_added,added.size))
     if(errors.isNotEmpty())append(' ').append(ctx.getString(R.string.draft_files_failed,errors.size,errors.first()))
     if(skipped>0)append(' ').append(ctx.getString(R.string.draft_files_skipped,skipped,AttachmentLimit))
    })
   }finally{importing=false}
  }
 }
 internal fun saveProjectNote(id:String,title:String,text:String,onSaved:()->Unit){
  if(text.isBlank()||projects.none{it.id==id})return
  if(importing||workspaceBusy(id)){toast(ctx.getString(R.string.import_busy));return}
  importing=true
  scope.launch{
   try{
    withContext(Dispatchers.IO){
     val name=safeFile(title.trim().ifBlank{"Заметка"}).let{
      if(it.endsWith(".md",true)||it.endsWith(".txt",true))it else "$it.md"
     }
     val bytes=text.toByteArray(Charsets.UTF_8)
     storeImport(id,true,safeFile(name),bytes.size.toLong()){bytes.inputStream()}
    }
    filesKey++
    onSaved()
   }catch(e:CancellationException){throw e}
   catch(e:Exception){toast(importError(e))}
   finally{importing=false}
  }
 }
 private fun importError(e:Exception)=when(e){
  is IllegalStateException,is IllegalArgumentException->e.message?:ctx.getString(R.string.draft_file_open_error)
  is SecurityException->ctx.getString(R.string.draft_file_denied)
  is FileNotFoundException->"Файл недоступен. Выберите его заново."
  is java.nio.file.FileSystemException->"Не удалось записать файл. Проверьте свободное место."
  else->"Не удалось скопировать файл. Проверьте, что он доступен на устройстве."
 }
 private suspend fun importFile(workspaceId:String,uri:Uri,source:Boolean):Attachment{
  val resolver=ctx.contentResolver
  var expected:Long?=null
  fun query(vararg columns:String)=runCatching{
   resolver.query(uri,columns,null,null,null)?.use{cursor->
    if(!cursor.moveToFirst())return@use null
    val size=cursor.getColumnIndex(OpenableColumns.SIZE)
    if(size>=0&&!cursor.isNull(size))expected=cursor.getLong(size)
    cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))?.takeIf{it.isNotBlank()}
   }
  }.getOrNull()
  // Some document providers reject a projection containing SIZE or omit DISPLAY_NAME.
  val display=if(source)query(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE) else null
  val raw=display?:query(OpenableColumns.DISPLAY_NAME)?:uri.lastPathSegment?.substringAfterLast('/')?:"file"
  val mime=runCatching{resolver.getType(uri)}.getOrNull()?.substringBefore(';')?.lowercase()
  val ext=when(mime){
   "text/markdown","text/x-markdown"->"md"
   null,"application/octet-stream"->null
   else->android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
  }
  val name=safeFile(if(!ext.isNullOrBlank()&&File(raw).extension.isBlank())"$raw.$ext" else raw)
  val image=mime?.startsWith("image/")==true||((mime==null||mime=="application/octet-stream")&&name.substringAfterLast('.',"").lowercase() in imageExtensions)
  val stored=storeImport(workspaceId,source,name,expected){
   requireNotNull(resolver.openInputStream(uri)){ctx.getString(R.string.draft_file_open_error)}
  }
  return Attachment(stored,image)
 }
 private suspend fun storeImport(workspaceId:String,source:Boolean,name:String,expected:Long?,open:()->InputStream):String{
  val root=engine.folder(workspaceId)
  val dir=if(source)sourceDirectory(root,create=true) else root
  check(dir!=null&&!Files.isSymbolicLink(root.toPath())){ctx.getString(R.string.draft_folder_missing)}
  val space=if(source)SourceSpace(expected){dir.usableSpace} else null
  // Android can assign separate filesystem project IDs to cacheDir and filesDir.
  // Stage outside the guest workspace, on the same volume and quota as the project.
  // Imports are serialized by importing. Discard a partial copy after a process death.
  val file=File(ctx.filesDir,".pocket-import.part").toPath()
  Files.deleteIfExists(file)
  try{
   open().use{src->
    Files.newOutputStream(file,java.nio.file.StandardOpenOption.CREATE_NEW).use{out->
     val buffer=ByteArray(64*1024)
     var size=0L
     while(true){
      currentCoroutineContext().ensureActive()
      val n=src.read(buffer)
      if(n<0)break
      space?.reserve(n)
      size+=n
      if(!source)require(size<=MaxFileBytes){ctx.getString(R.string.draft_file_too_big,MaxFileMiB)}
      out.write(buffer,0,n)
     }
    }
   }
   var index=0
   while(true){
    currentCoroutineContext().ensureActive()
    val target=File(dir,if(index==0)name else "$index-$name")
    check(!Files.isSymbolicLink(root.toPath())&&!Files.isSymbolicLink(dir.toPath())){ctx.getString(R.string.draft_folder_missing)}
    try{
     // Never replace an existing source, including a dangling symbolic link.
     Files.move(file,target.toPath())
     return target.name
    }catch(_:java.nio.file.FileAlreadyExistsException){index++}
   }
  }finally{Files.deleteIfExists(file)}
 }
 internal fun sendTo(run:LiveRun?,mode:Delivery){
  if(run!==activeRun||run?.stopping==true){
   toast("Задача уже завершена. Сообщение осталось в черновике.")
   return
  }
  if(run==null){send();return}
  if(run.submitting!=null||importing)return
  val model=run.model?:return
  val text=draft.trim()
  if(text.isBlank()&&attachments.isEmpty())return
  if(agentCommandName(text)!=null){
   toast("Отправьте команду после завершения задачи")
   return
  }
  flushDraft()
  val input=Input(draft,attachments,mode)
  run.submitting=input
  scope.launch{
   try{
    if(!run.pipe.awaitInput())return@launch
    val sent=withContext(Dispatchers.IO){
     val frame=input.prepare(makePrompt(text,input.files,model,engine.folder(run.workspace)))
     run.inbox.add(input,frame)
     run.pipe.submit(frame)
    }
    if(!sent)error("OMP не принял сообщение. Черновик сохранён.")
   }catch(e:Exception){
    run.inbox.remove(input.id)
    if(run.submitting===input){
     run.submitting=null
     toast(e.message?:"Не удалось отправить сообщение")
    }
   }
  }
 }

 // Clear only the snapshot acknowledged by this run, even if the user switched chats.
 internal fun accepted(run:LiveRun,input:Input){
  if(runs[run.id]!==run||run.submitting!==input)return
  run.submitting=null
  run.waiting=run.waiting+input
  if(active.id==run.id){
   if(draft==input.text)draft=""
   draftFiles=draftFiles-input.files.toSet()
   saveDraft()
  }else{
   val body=prefs.getString("draft."+run.id,"").orEmpty()
   val files=prefs.draftAttachments(run.id)
   prefs.edit().storeDraft(run.id,if(body==input.text)"" else body,files-input.files.toSet()).apply()
  }
 }
 internal fun delivered(run:LiveRun,input:Input,previous:Line,next:Line){
  if(runs[run.id]!==run)return
  accepted(run,input)
  run.waiting=run.waiting-input
  run.reply=next
  run.checkpointAt=null
  // Delivery is asynchronous. Let the list follow only if the reader is still at the end.
  replace(chats.first{it.id==run.id}.continueWith(run.finishTurn(previous),input,next))
 }
 internal fun recoverWaiting(run:LiveRun){
  if(run.waiting.isEmpty())return
  val here=active.id==run.id
  val body=if(here)draft else prefs.getString("draft."+run.id,"").orEmpty()
  val files=if(here)attachments else prefs.draftAttachments(run.id)
  val merged=(run.waiting.map{it.text}+body).filter{it.isNotBlank()}.joinToString("\n\n")
  val all=(run.waiting.flatMap{it.files}+files).distinctBy{it.name}
  if(merged.length<=DraftLimit&&all.size<=AttachmentLimit){
   if(here){draft=merged;draftFiles=all;saveDraft()}
   else prefs.edit().storeDraft(run.id,merged,all).apply()
   toast("Неотправленные сообщения вернулись в черновик")
  }else{
   val chat=chats.first{it.id==run.id}
   replace(chat.copy(lines=chat.lines+run.waiting.map{it.line.copy(note="Не отправлено")}))
   toast("Черновик заполнен. Неотправленные сообщения сохранены в чате.")
  }
  run.waiting=emptyList()
 }
 fun send(){
  if(activeBusy){sendTo(activeRun,Delivery.Steer);return}
  if(importing){toast(ctx.getString(R.string.import_wait));return}
  if(oauth.busy){toast(ctx.getString(R.string.draft_oauth_busy));return}
  flushDraft()
  if(engine.updates.busy){toast("Дождитесь обновления OMP");return}
  val text=draft.trim()
  if(text.isEmpty()&&attachments.isEmpty())return
  val slot=(1..RunLimit).firstOrNull{n->runs.values.none{it.slot==n}}
  if(slot==null){sheet=PocketSheet.Runs;return}
  val model=current
  if(model==null || model.source !in accounts){
   if(accounts.isEmpty()){leaveProject();tab=Tabs.Providers;panel=PocketPanel.None;toast("Подключите провайдера. Черновик сохранён.")}else pickModels()
   return
  }
  if(!setup.ready){if(setup.error.isNotBlank())sheet=PocketSheet.Runtime else toast("Подождите, пока среда запустится");return}
  // Slash commands must stay at the start of the message for the RPC parser.
  val delegate=orchestration
  if(delegate){
   if(agentCommandName(text)!=null){toast("Для команды отключите Orchestration");return}
   orchestrationIssue?.let{toast(it);return}
  }
  val a=attachments;val original=draft
  val shown=requestBody(text,a)
  val row=Line("agent",model=model.name)
  val chat=active.copy(title=if(active.lines.isEmpty()&&active.title in listOf("","Файлы проекта","Черновик"))shown.lines().first().take(58) else active.pretty,
   lines=active.lines+Line("user",shown,attachments=a,orchestrated=delegate)+row,time=System.currentTimeMillis(),running=true,model=model.key,level=effort)
  if(!busy)try{
   ctx.startForegroundService(Intent(ctx,RunService::class.java).putExtra("chat",chat.id))
  }catch(e:IllegalStateException){
   toast("Android не разрешил фоновый запуск. Вернитесь в приложение и повторите.")
   return
  }catch(e:SecurityException){
   toast("Android запретил запуск службы OMP. Проверьте ограничения приложения.")
   return
  }
  val projectSend=composingInProject
  if(projectSend){
   previousChat=null
   fromProject=true
   prefs.edit().remove("projectDraft."+chat.projectId).apply()
   tab=Tabs.Chat
  }
  val fast=fastFor==model.key
  fastFor=null
  val run=LiveRun(chat,slot,model)
  if(projectSend)run.enteringReply=row.id
  filtering=false;filter=""
  runs[chat.id]=run
  draftExpanded=false;orchestration=false
  replace(chat);draft="";draftFiles=emptyList();saveDraft();goBottom++
  val access=Access(editing,approval,advancedTools,nativeMemory,searchRoute())
  val options=features.optionsFor(chat.workspaceId,access.editing,chat.projectId?.let{File(engine.workspace,it)})
  val thinking=showThinking
  var state=Collector(row,thinking)
  var latest:Input?=null
  scope.launch{
   var keys=emptyMap<String,String>()
   var err=""
   try{
    withContext(Dispatchers.IO){
     val v=vendor(model.source)
     keys=sessionKeys(v,access.search,vault::read)
     val prompt=features.request(text,a,makePrompt(text,a,model,engine.folder(chat.workspaceId),delegate))
     engine.withRunHome{home->
      // Let ultrathink request the maximum for this turn without changing the saved effort.
      val config=Connection(v,model,if(delegate)"inherit" else chat.level,keys,access,server,customIds,options(home).withSpeed(model,fast),customLimits)
      var last=0L
      run.pipe.run({engine.session(config,chat.id,chat.workspaceId,home)},prompt){frame->
       val type=frame.optString("type")
       val id=frame.optString("id")
       if(type=="response"&&id!="turn"&&id!="usage"){
        val input=run.inbox.find(id)?:return@run
        if(frame.optBoolean("success")&&frame.optJSONObject("data")?.optBoolean("agentInvoked",true)!=false){
         scope.launch{accepted(run,input)}
        }else{
         run.inbox.remove(id)
         val reason=keys.values.fold(frame.optString("error","OMP не принял сообщение").take(300)){msg,key->msg.sanitize(key)}
         scope.launch{
          if(run.submitting===input)run.submitting=null
          toast(runErrorMessage(reason))
         }
        }
        return@run
       }
       if(type=="message_start"){
        val message=frame.optJSONObject("message")
        if(message?.optString("role")=="user"){
         val input=run.inbox.takeUser(message)
         if(input!=null){
          val previous=state.line.redact(keys.values)
          val next=Line("agent",model=model.name)
          latest=input
          state=Collector(next,thinking)
          scope.launch{delivered(run,input,previous,next)}
         }
        }
       }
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
       if(now-last>=55||type=="tool_execution_start"||type=="tool_execution_end"||type=="message_end"||
        type=="agent_start"||type=="auto_retry_start"||type=="response"){
        last=now
        val reply=state.line.redact(keys.values)
        val progress=state.progress
        scope.launch{publish(run,reply,progress,type=="message_end"||type=="tool_execution_end")}
       }
      }
     }
    }
   }catch(e:Exception){err=e.message?.take(900)?:"Нет ответа от OMP"}
   finally{
    run.pipe.endInput()
    val stopped=run.pipe.stopped.get()
    val line=state.line
    val info=if(stopped)"Остановлено" else runErrorMessage(err.ifBlank{state.failure},line.steps.isNotEmpty())
    val result=run.finishTurn(line).copy(note=info,
     steps=line.steps.map{if(it.phase=="run")it.copy(phase="interrupted")else it}).redact(keys.values)
    runs.remove(chat.id)
    // Keep edits to the title and pin made during generation, even off screen.
    val saved=chats.first{it.id==chat.id}
    val finalWrite=saveThread(saved.withReply(result).copy(running=false))
    if(run.submitting!=null)toast("Сообщение осталось в черновике")
    if(info.isNotBlank()&&result.body.isBlank()&&!stopped)restoreFailedDraft(chat.id,latest?.text?:original,latest?.files?:a)
    recoverWaiting(run)
    filesKey++
    // Keep foreground priority through the atomic write, including concurrent finishes.
    finishingRuns++
    try{finalWrite.join()}finally{
     if(--finishingRuns==0&&!busy)ctx.stopService(Intent(ctx,RunService::class.java))
    }
    if(chat.id !in runs.keys&&chats.any{it.id==chat.id})
     RunService.finished(ctx,chat.id,visible,stopped,info.isNotBlank())
   }
  }
 }
 internal fun publish(run:LiveRun,reply:Line,progress:String,boundary:Boolean=false){
  if(runs[run.id]!==run||run.stopping)return
  run.progress=progress
  if(run.reply!=reply){
   run.reply=reply
   if(active.id==run.id)active=active.withReply(reply)
  }
  // Persist only the already redacted snapshot. A process death used to leave
  // an empty reply even after several minutes of successful streaming.
  val last=run.checkpointAt
  if(boundary||last==null||android.os.SystemClock.elapsedRealtime()-last>=2000L)checkpoint(run)
 }
 internal fun restoreFailedDraft(id:String,text:String,files:List<Attachment>){
  if(active.id==id){
   if(draft.isBlank()&&attachments.isEmpty()){draft=text;draftFiles=files;saveDraft()}
  }else if(prefs.getString("draft.$id","").isNullOrBlank()&&prefs.draftAttachments(id).isEmpty()){
   prefs.edit().storeDraft(id,text,files).apply()
  }
 }
}

private fun Pocket.makePrompt(text:String,files:List<Attachment>,model:Model,folder:File,orchestrated:Boolean=false):JSONObject{
 for(a in files)check(safeProjectEntry(folder,File(folder,a.name))){ctx.getString(R.string.draft_file_missing,a.name)}
 val body=promptBody(text,files,orchestrated)
 val obj=json("id" to "turn","type" to "prompt","message" to body)
 if(model.vision)obj.addPreviews(folder,files)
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
