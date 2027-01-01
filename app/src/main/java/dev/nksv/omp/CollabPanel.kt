package dev.nksv.omp

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject
import java.net.URI

@Composable internal fun CollabPanel(vm:Pocket,done:(()->Unit)?=null){
 val hub=vm.collab
 var link by remember{mutableStateOf("")}
 var persist by remember{mutableStateOf(true)}
 var scan by remember{mutableStateOf(false)}
 var joining by remember{mutableStateOf<CollabSession?>(null)}
 var remove by remember{mutableStateOf<CollabSession?>(null)}
 var inspecting by remember{mutableStateOf<CollabSession?>(null)}
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  scan=granted
  if(!granted)vm.toast(bi("Нет доступа к камере. Вставьте ссылку.","No camera access. Paste a link."))
 }
 val valid=remember(link){CollabLink.parse(link)}
 val pending=joining
 val previous=hub.all.filter{it!=pending}
 fun enter(session:CollabSession){
  if(vm.importing)return
  vm.open(session.chat)
  done?.invoke()
 }
 fun cancelJoin(){
  joining?.let{vm.remove(it.chat)}
  joining=null
 }
 DisposableEffect(Unit){
  onDispose{if(!vm.importing)cancelJoin()}
 }
 BackHandler(scan||pending!=null){if(scan)scan=false else cancelJoin()}
 LaunchedEffect(pending,pending?.phase,vm.importing){
  if(pending!=null&&pending.phase==RemotePhase.Live&&!vm.importing){
   if(persist)hub.remember(pending,link)
   link=""
   joining=null
   enter(pending)
  }
 }
 if(scan){
  CollabScanner(vm,{scan=false}){value->
   scan=false
   if(CollabLink.parse(value)==null)vm.toast(bi("Это не ссылка OMP Collab","Not an OMP Collab link"))
   else link=value
  }
  return
 }
 Column(Modifier.fillMaxSize()){
  if(done==null)Head("Collab",onBack={vm.panel=PocketPanel.None})
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
   verticalArrangement=Arrangement.spacedBy(12.dp)){
   Text(bi("В терминале OMP на компьютере выполните /collab для управления или /collab view для просмотра.",
    "Run /collab in the OMP terminal on your computer for control or /collab view for read-only access."),
    color=Ink,fontSize=15.sp,lineHeight=22.sp)
   if(pending==null){
    Field(link,bi("Ссылка или код комнаты","Room link or code"),password=true){link=it.trim().take(4096)}
    if(link.isNotBlank()){
     val relay=valid?.let{URI(it.endpoint).rawAuthority}
     Text(when{
      valid==null->bi("Проверьте ссылку HTTPS или WSS","Check the HTTPS or WSS link")
      valid.writable->"$relay  ·  "+bi("Управление","Control")
      else->"$relay  ·  "+bi("Только чтение","Read only")
     },fontSize=13.sp,color=if(valid==null)Alarm else Muted)
    }
    Group{
     Item(R.drawable.ic_scan_text,bi("Сканировать QR-код","Scan QR code")){permission.launch(Manifest.permission.CAMERA)}
     Rule()
     Item(R.drawable.ic_shield_check,bi("Запомнить ссылку","Remember link"),toggle=persist,arrow=false){persist=!persist}
    }
    Primary(bi("Подключиться","Connect"),enabled=valid!=null&&!vm.importing){joining=hub.create(link)}
   }else{
    Text(pending.label,color=Sky,fontSize=15.sp)
    if(pending.notice.isNotBlank())Text(pending.notice,color=Alarm,fontSize=14.sp)
    TextButton(onClick=::cancelJoin){Text(bi("Назад","Back"),color=Muted)}
   }
   if(previous.isNotEmpty()){
    Section(bi("Сеансы","Sessions"))
    Group{
     previous.forEachIndexed{i,s->
      if(i!=0)Rule()
      RemoteRow(s,{enter(s)}){
       if(s.phase==RemotePhase.Live&&s.agents.isNotEmpty()){
        Round(R.drawable.ic_sparkles,bi("Субагенты","Subagents"),Color.Transparent,Sky,48,18){inspecting=s}
       }
       if(s.phase==RemotePhase.Live){
        Round(R.drawable.ic_cloud_off,bi("Отключиться","Disconnect"),Color.Transparent,Muted,48,18){s.disconnect()}
       }
       Round(R.drawable.ic_trash_2,bi("Забыть","Forget"),Color.Transparent,Muted,48,18){remove=s}
      }
     }
    }
   }
   if(done==null)Group{
    Item(R.drawable.ic_monitor_smartphone,bi("Показывать в чатах","Show in chats"),arrow=false,toggle=hub.showInChat){hub.toggle()}
   }
   Text(bi("Ссылка даёт доступ к переписке. Сохранённые ссылки шифруются ключом Android. Команды и изменения файлов выполняются на компьютере.",
    "Anyone with the link can read the chat. Saved links are encrypted with Android Keystore. Commands and file edits run on your computer."),
    fontSize=13.sp,lineHeight=19.sp,color=Muted)
   Spacer(Modifier.height(20.dp))
  }
 }
 inspecting?.let{s->AgentHub(vm,s){inspecting=null}}
 remove?.let{s->Confirm(bi("Забыть сеанс?","Forget session?"),
  bi("Ссылка и черновик удалятся с телефона. OMP продолжит работу на компьютере.",
   "The link and draft will be removed from this phone. OMP will keep running on the computer."),
  bi("Забыть","Forget"),{remove=null}){vm.remove(s.chat);remove=null}}
}

@Composable private fun RemoteRow(s:CollabSession,open:()->Unit,end:@Composable ()->Unit={}){
 Row(Modifier.fillMaxWidth().clickable(onClick=touch(open)).padding(start=15.dp,end=4.dp).heightIn(min=62.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Glyph(R.drawable.ic_monitor_smartphone,if(s.phase==RemotePhase.Live)Sky else Muted,19)
  Column(Modifier.weight(1f).padding(vertical=9.dp)){
   Text(s.chat.pretty,color=Ink,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   Text(listOf(s.label,s.model).filter{it.isNotBlank()}.joinToString(" · "),color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
  }
  end()
 }
}

@Composable internal fun RemotePicker(vm:Pocket,local:()->Unit){
 val sessions=vm.collab.all
 var carry by remember{mutableStateOf(false)}
 fun choose(chat:ThreadData){
  val text=vm.draft.takeIf{carry&&vm.active.id!=chat.id}
  vm.open(chat)
  if(!text.isNullOrBlank()&&vm.active.id==chat.id&&text!=vm.draft)vm.insertRemoteDraft(text)
 }
 ChoiceBar(listOf(bi("На устройстве","On device"),bi("Удалённо","Remote")),1){
  if(it==0){
   if(vm.active.remote){
    if(vm.importing)return@ChoiceBar
    choose(ThreadData())
    vm.pickModels()
   }
   local()
  }
 }
 Spacer(Modifier.height(10.dp))
 Column(Modifier.weightlessScroll()){
  if(vm.draft.isNotBlank())Item(R.drawable.ic_copy,bi("Скопировать текст черновика","Copy draft text"),arrow=false,toggle=carry){carry=!carry}
  sessions.forEach{s->RemoteRow(s,{choose(s.chat)}){if(s.chat.id==vm.active.id)Glyph(R.drawable.ic_check,Sky,18)}}
  Item(R.drawable.ic_plus,bi("Подключить сеанс","Connect session")){
   vm.sheet=PocketSheet.None
   vm.panel=PocketPanel.Collab
  }
 }
}

@Composable private fun Modifier.weightlessScroll()=this.fillMaxWidth().heightIn(max=450.dp).verticalScroll(rememberScrollState())

private fun Pocket.insertRemoteDraft(text:String){
 val merged=if(draft.isBlank())text else draft+"\n"+text
 if(merged.length>DraftLimit)toast(bi("Черновик слишком большой","Draft is too large")) else updateDraft(merged)
}

@Composable internal fun CollabBar(vm:Pocket,session:CollabSession){
 val blocked=!session.writable
 session.recoverable?.let{saved->
  Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){
    Text(bi("Доставка не подтверждена","Delivery unconfirmed"),color=Alarm,fontSize=13.sp)
    Text(saved.text.ifBlank{bi("Изображения","Images")},maxLines=1,overflow=TextOverflow.Ellipsis,color=Muted,fontSize=12.sp)
   }
   TextButton({session.recover(saved)}){Text(bi("В черновик","Restore draft"),color=Sky)}
   Round(R.drawable.ic_x,bi("Убрать копию","Discard backup"),Color.Transparent,Muted,42,18){session.dismiss(saved)}
  }
 }
 if(session.notice.isNotBlank())Text(session.notice,Modifier.padding(horizontal=18.dp),color=Alarm,fontSize=13.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
 if(blocked)Row(Modifier.padding(horizontal=12.dp,vertical=6.dp).fillMaxWidth().pane(Surface2,24)
   .clickable(onClick=touch{
    if(session.phase in setOf(RemotePhase.Offline,RemotePhase.Ended)){
     if(!session.reconnect())vm.panel=PocketPanel.Collab
    }else if(vm.collab.showInChat)vm.pickModels()
   }).heightIn(min=50.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,
   horizontalArrangement=Arrangement.spacedBy(8.dp)){
   Glyph(R.drawable.ic_monitor_smartphone,Sky,18)
   Text(session.chat.pretty,color=Ink,fontSize=14.sp,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
   Text(session.label,color=Muted,fontSize=13.sp)
   if(session.phase==RemotePhase.Ended)Glyph(R.drawable.ic_refresh_cw,Sky,15)
  }
 if(vm.tab==Tabs.Chat&&vm.panel==PocketPanel.None&&vm.sheet==PocketSheet.None)
  session.pending?.let{request->key(request){RemoteDialog(vm,session,request)}}
}

@Composable private fun RemoteDialog(vm:Pocket,session:CollabSession,q:JSONObject){
 val editor=q.optString("kind")=="editor"
 var text by remember{mutableStateOf(q.optString("prefill"))}
 val cancel={session.answer(q,null)}
 Sheet(vm,session.chat.pretty,close=cancel){
  Column(Modifier.weightlessScroll()){
   Text(q.optString("title"),fontWeight=Medium,color=Ink,fontSize=16.sp)
   val help=q.optString("helpText")
   if(help.isNotEmpty())Text(help,color=Muted,fontSize=13.sp)
   if(editor){
    Spacer(Modifier.height(12.dp))
    Field(text,bi("Ответ","Reply"),lines=7){text=it.take(DraftLimit)}
    Spacer(Modifier.height(10.dp))
    Primary(bi("Отправить","Send")){session.answer(q,text)}
   }else{
    val options=q.optJSONArray("options")
    val initial=q.optInt("initialIndex",0)
    val checked=q.optJSONArray("checkedIndices").texts().toSet()
    for(i in 0 until (options?.length()?:0)){
     val obj=options?.optJSONObject(i)
     val name=obj?.optString("label")?:options?.optString(i).orEmpty()
     val mark=when{
      i>=q.optInt("markableCount",Int.MAX_VALUE)->false
      q.optString("selectionMarker")=="radio"->i==initial
      else->i.toString() in checked
     }
     Item(if(mark)R.drawable.ic_check else R.drawable.ic_arrow_right,name,obj?.optString("description").orEmpty(),arrow=false){session.answer(q,name)}
    }
   }
   TextButton(onClick=cancel){Text(bi("Отменить","Cancel"),color=Muted)}
  }
 }
}

internal val RemoteAgent.statusLabel get()=when(status){
 "running"->bi("В работе","Working")
 "idle"->bi("Свободен","Idle")
 "parked"->bi("Приостановлен","Paused")
 "aborted"->bi("Остановлен","Stopped")
 else->status
}

@Composable internal fun AgentHub(vm:Pocket,session:CollabSession,dismiss:()->Unit){
 var id by remember{mutableStateOf("")}
 var draft by remember(id){mutableStateOf("")}
 val agent=session.agents.find{it.id==id}
 Sheet(vm,agent?.name?:bi("Субагенты","Subagents"),close=dismiss){
  Column(Modifier.weightlessScroll().animateContentSize()){
   if(agent==null)session.agents.forEach{a->
    Item(R.drawable.ic_sparkles,a.name,listOf(a.statusLabel,a.detail).filter{it.isNotBlank()}.joinToString(" · ")){id=a.id}
   }else{
    TextButton({id=""}){Text(bi("Все субагенты","All subagents"),color=Muted)}
    Text(agent.detail.ifBlank{agent.statusLabel},color=Ink,fontSize=14.sp)
    if(session.writable){
     Spacer(Modifier.height(8.dp))
     Field(draft,bi("Сообщение субагенту","Message subagent"),lines=3){draft=it.take(DraftLimit)}
     Row{
      TextButton({if(session.agentCommand(agent,"chat",draft))draft=""},enabled=draft.isNotBlank()){Text(bi("Отправить","Send"),color=Sky)}
      val stop=agent.status=="running"
      TextButton({session.agentCommand(agent,if(stop)"kill" else "revive")}){
       Text(if(stop)bi("Остановить","Stop") else bi("Возобновить","Revive"),color=if(stop)Alarm else Sky)
      }
     }
    }
    if(agent.transcript){
     LaunchedEffect(agent.id){session.fetch(agent,true)}
     TextButton({session.fetch(agent)},enabled=!session.reading){Text(bi("Обновить журнал","Refresh log"),color=Sky)}
     session.transcript?.let{Text(it.ifBlank{bi("Пустой журнал","Empty log")},color=Muted,fontSize=13.sp,lineHeight=18.sp)}
    }
   }
  }
 }
}

@Composable internal fun RemoteSendSheet(vm:Pocket,dismiss:()->Unit){
 val origin=remember{vm.active.id}
 val text=remember{vm.draft}
 val choices=remember{vm.collab.all.filter{it.chat.id!=origin&&it.writable}.map{it to it.generation}}
 Sheet(vm,bi("Отправить в…","Send to…"),close=dismiss){
  Text(text,Modifier.padding(horizontal=12.dp,vertical=5.dp),color=Muted,fontSize=14.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
  Column(Modifier.weightlessScroll()){
   for((s,epoch) in choices)RemoteRow(s,{
    if(!vm.collab.forward(origin,text,s,epoch))
     vm.toast(bi("Сеанс или черновик изменился. Сообщение не отправлено.","Session or draft changed. Message not sent."))
    dismiss()
   }){Glyph(R.drawable.ic_arrow_up,Sky,16)}
  }
 }
}
