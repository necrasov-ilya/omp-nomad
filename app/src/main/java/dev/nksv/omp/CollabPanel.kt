package dev.nksv.omp

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject
import java.net.URI

private enum class CollabInput { Scan, Manual, Review }

// A terminal sending three pixels to the phone. Draw in the current palette,
// at integer pixel boundaries, so the mark stays sharp at small densities.
@Composable private fun PairingMark(){
 val accent=Sky
 val frame=Ink
 Canvas(Modifier.size(150.dp,78.dp)){
  val unit=kotlin.math.floor(size.width/50f)
  val x=(size.width-unit*50f)/2f
  val y=(size.height-unit*26f)/2f
  fun block(left:Int,top:Int,w:Int,h:Int,color:Color=accent){
   drawRect(color,Offset(x+left*unit,y+top*unit),Size(w*unit,h*unit))
  }
  fun device(left:Int,top:Int,w:Int,h:Int,color:Color){
   block(left+1,top,w-2,1,color)
   block(left+1,top+h-1,w-2,1,color)
   block(left,top+1,1,h-2,color)
   block(left+w-1,top+1,1,h-2,color)
   block(left+1,top+1,w-2,h-2,accent.copy(.09f))
  }
  drawRect(Brush.radialGradient(listOf(accent.copy(.14f),Color.Transparent),radius=size.height*.5f))
  device(3,4,22,15,frame)
  block(13,19,2,2,frame)
  block(9,21,10,1,frame)
  for(i in 0..4)block(8+minOf(i,4-i),9+i,2,1)
  block(14,13,5,1)
  listOf(.4f,.7f,1f).forEachIndexed{i,a->block(27+i*3,11,2,2,accent.copy(a))}
  device(37,4,10,18,accent)
  block(41,5,2,1)
  block(40,19,4,1)
  block(39,12,1,1)
  block(40,13,1,1)
  for(i in 0..3)block(41+i,14-i,1,1)
 }
}

@Composable private fun TerminalCommand(command:String,label:String){
 val ctx=LocalContext.current
 val narrow=LocalConfiguration.current.screenWidthDp<350||LocalDensity.current.fontScale>1.18f
 var copied by remember{mutableStateOf(false)}
 LaunchedEffect(copied){if(copied){kotlinx.coroutines.delay(1500);copied=false}}
 val action=bi("Скопировать команду","Copy command")
 Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClickLabel=action,onClick=touch{
  copy(ctx,command)
  copied=true
 }).heightIn(min=50.dp).padding(horizontal=16.dp,vertical=8.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Column(Modifier.weight(1f)){
   Text(command,fontFamily=Mono,fontSize=14.sp,color=Ink,fontWeight=Medium,softWrap=false,maxLines=1)
   if(narrow)Text(label,color=Muted,fontSize=13.sp,lineHeight=18.sp)
  }
  if(!narrow)Text(label,color=Muted,fontSize=13.sp,lineHeight=18.sp)
  Glyph(if(copied)R.drawable.ic_check else R.drawable.ic_copy,if(copied)Sky else Muted,17,
   if(copied)bi("Скопировано","Copied") else null)
 }
}

@Composable private fun SessionActions(session:CollabSession,inspect:()->Unit,forget:()->Unit){
 var expanded by remember{mutableStateOf(false)}
 Box{
  Round(R.drawable.ic_ellipsis,bi("Действия с сеансом","Session actions"),Color.Transparent,Muted){expanded=true}
  DropdownMenu(expanded=expanded,onDismissRequest={expanded=false},containerColor=Panel){
   if(session.phase==RemotePhase.Live){
    if(session.agents.isNotEmpty())DropdownMenuItem(
     text={Text(bi("Субагенты","Subagents"))},leadingIcon={Glyph(R.drawable.ic_sparkles,Sky,18)},
     onClick={expanded=false;inspect()})
    DropdownMenuItem(text={Text(bi("Отключиться","Disconnect"))},
     leadingIcon={Glyph(R.drawable.ic_cloud_off,Muted,18)},onClick={expanded=false;session.disconnect()})
   }
   DropdownMenuItem(text={Text(bi("Забыть","Forget"),color=Alarm)},
    leadingIcon={Glyph(R.drawable.ic_trash_2,Alarm,18)},onClick={expanded=false;forget()})
  }
 }
}

@Composable internal fun CollabPanel(vm:Pocket,done:(()->Unit)?=null){
 val hub=vm.collab
 var link by remember{mutableStateOf("")}
 var input by remember{mutableStateOf(CollabInput.Scan)}
 fun resetInput(){link="";input=CollabInput.Scan}
 var persist by remember{mutableStateOf(true)}
 var scan by remember{mutableStateOf(false)}
 var joining by remember{mutableStateOf<CollabSession?>(null)}
 var remove by remember{mutableStateOf<CollabSession?>(null)}
 var inspecting by remember{mutableStateOf<CollabSession?>(null)}
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  scan=granted
  if(!granted){
   input=CollabInput.Manual
   vm.toast(bi("Нет доступа к камере. Вставьте ссылку.","No camera access. Paste a link."))
  }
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
 BackHandler(scan||pending!=null||input!=CollabInput.Scan){
  when{scan->scan=false;pending!=null->cancelJoin();else->resetInput()}
 }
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
   else {link=value;input=CollabInput.Review}
  }
  return
 }
 val back=LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Head("Collab",onBack={
   when{
    pending!=null->cancelJoin()
    input!=CollabInput.Scan->resetInput()
    done==null->vm.panel=PocketPanel.None
    else->back?.onBackPressed()
   }
  })
  Column(Modifier.widthIn(max=520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
    .padding(horizontal=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
   PairingMark()
   val review=input==CollabInput.Review
   Text(if(review&&pending==null)bi("Подтвердите подключение","Confirm connection")
    else bi("Подключить компьютер","Connect a computer"),Modifier.padding(top=6.dp).semantics{heading()},
    color=Ink,textAlign=TextAlign.Center,fontSize=22.sp,lineHeight=28.sp,fontWeight=Bold)
   if(pending==null){
    if(!review){
     val hint=if(input==CollabInput.Manual)bi("Выполните команду в OMP на компьютере и вставьте ссылку или код комнаты.",
      "Run a command in OMP on your computer, then paste the room link or code.")
     else bi("Выполните одну из команд в OMP на компьютере и отсканируйте QR-код.",
      "Run one of these commands in OMP on your computer, then scan the QR code.")
     Text(hint,Modifier.padding(start=8.dp,end=8.dp,top=6.dp,bottom=18.dp),color=Muted,textAlign=TextAlign.Center,
      fontSize=14.sp,lineHeight=20.sp)
     Group{
      TerminalCommand("/collab",bi("Управление","Control"))
      HorizontalDivider(Modifier.padding(horizontal=16.dp),color=LineColor)
      TerminalCommand("/collab view",bi("Только чтение","Read only"))
     }
    }
    Spacer(Modifier.height(18.dp))
    val scanLabel=bi("Сканировать QR-код","Scan QR code")
    val manualLabel=bi("Ввести ссылку или код","Enter link or code")
    val startScan={permission.launch(Manifest.permission.CAMERA)}
    if(input==CollabInput.Scan){
     Primary(scanLabel,icon=R.drawable.ic_scan_text,onTap=startScan)
    }else{
     if(input==CollabInput.Manual){
      Field(link,bi("Ссылка или код комнаты","Room link or code"),password=true){link=it.trim().take(4096)}
     }
     if(link.isNotBlank()){
      val relay=valid?.let{URI(it.endpoint).rawAuthority}
      Text(when{
       valid==null->bi("Проверьте ссылку или код комнаты","Check the room link or code")
       valid.writable->"$relay  ·  "+bi("Управление","Control")
       else->"$relay  ·  "+bi("Только чтение","Read only")
      },Modifier.padding(vertical=10.dp).semantics{liveRegion=LiveRegionMode.Polite},textAlign=TextAlign.Center,
       fontSize=14.sp,lineHeight=19.sp,color=if(valid==null)Alarm else Ink)
     }
     if(valid!=null)Primary(bi("Подключиться","Connect"),enabled=!vm.importing){
      if(joining==null)joining=hub.create(link)
     }
    }
    val manual=input==CollabInput.Manual
    TextButton(onClick=touch{
     if(manual)startScan() else {link="";input=CollabInput.Manual}
    },modifier=Modifier.heightIn(min=48.dp)){
     Glyph(if(manual)R.drawable.ic_scan_text else R.drawable.ic_keyboard,Sky,17)
     Spacer(Modifier.width(7.dp))
     Text(if(manual)scanLabel else manualLabel,color=Sky,fontWeight=Medium,fontSize=14.sp)
    }
   }else{
    Text(pending.label,Modifier.padding(vertical=14.dp).semantics{liveRegion=LiveRegionMode.Polite},color=Sky,fontSize=15.sp)
    if(pending.notice.isNotBlank())Text(pending.notice,color=Alarm,fontSize=14.sp,textAlign=TextAlign.Center)
    TextButton(onClick=::cancelJoin){Text(bi("Назад","Back"),color=Muted)}
   }
   Column(Modifier.fillMaxWidth().padding(top=8.dp)){
    if(previous.isNotEmpty()){
     Section(bi("Сеансы","Sessions"))
     SettingGroup{
      previous.forEachIndexed{i,s->
       if(i!=0)Rule()
       key(s.chat.id){
        RemoteRow(s,{enter(s)}){SessionActions(s,{inspecting=s},{remove=s})}
       }
      }
     }
     Spacer(Modifier.height(16.dp))
    }
    if(pending==null||done==null)SettingGroup{
     if(pending==null)Item(R.drawable.ic_shield_check,bi("Запомнить ссылку","Remember link"),
      toggle=persist,arrow=false){persist=!persist}
     if(done==null){
      if(pending==null)Rule()
      Item(R.drawable.ic_monitor_smartphone,bi("Показывать в чатах","Show in chats"),arrow=false,toggle=hub.showInChat){hub.toggle()}
     }
    }
    Text(bi("Ссылка открывает доступ к переписке. Сохранённые ссылки шифруются ключом Android. Команды и изменения файлов выполняются на компьютере.",
     "Anyone with the link can read the chat. Saved links are encrypted with Android Keystore. Commands and file edits run on your computer."),
     Modifier.padding(start=8.dp,end=8.dp,top=12.dp,bottom=24.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
   }
  }
 }
 inspecting?.let{s->AgentHub(vm,s){inspecting=null}}
 remove?.let{s->Confirm(bi("Забыть сеанс?","Forget session?"),
  bi("Ссылка и черновик удалятся с телефона. OMP продолжит работу на компьютере.",
   "The link and draft will be removed from this phone. OMP will keep running on the computer."),
  bi("Забыть","Forget"),{remove=null}){vm.remove(s.chat);remove=null}}
}

@Composable private fun RemoteRow(s:CollabSession,open:()->Unit,end:@Composable ()->Unit={}){
 Row(Modifier.fillMaxWidth().settingTile().clickable(role=Role.Button,onClick=touch(open)).padding(start=15.dp,end=4.dp).heightIn(min=62.dp),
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
