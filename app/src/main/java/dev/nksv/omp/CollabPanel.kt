package dev.nksv.omp

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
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
import kotlinx.coroutines.*

private enum class CollabInput { Computers, Scan, Manual, Review, Rooms }

// Keep the outgoing page stable during Back, including its own device and scroll.
private data class CollabPage(
 val input:CollabInput,val pairing:Boolean,val camera:Boolean,val device:BridgePair?,val joining:CollabSession?
):Comparable<CollabPage>{
 private val depth get()=when{
  joining!=null->7
  camera->4
  input==CollabInput.Computers->0
  input==CollabInput.Scan->if(pairing)2 else 1
  input==CollabInput.Manual->3
  input==CollabInput.Review->5
  else->6
 }
 override fun compareTo(other:CollabPage)=depth.compareTo(other.depth)
}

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

@Composable internal fun TerminalCommand(command:String,label:String){
 val ctx=LocalContext.current
 val narrow=command.length>14||LocalConfiguration.current.screenWidthDp<350||LocalDensity.current.fontScale>1.18f
 var copied by remember{mutableStateOf(false)}
 LaunchedEffect(copied){if(copied){kotlinx.coroutines.delay(1500);copied=false}}
 val action=bi("Скопировать команду","Copy command")
 Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClickLabel=action,onClick=touch{
  copy(ctx,command)
  copied=true
 }).heightIn(min=50.dp).padding(horizontal=16.dp,vertical=8.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Column(Modifier.weight(1f)){
   Text(command,fontFamily=Mono,fontSize=14.sp,lineHeight=19.sp,color=Ink,fontWeight=Medium)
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
   if(session.history&&!session.archived)DropdownMenuItem(
    text={Text(bi("Оставить в истории","Keep in history"))},
    leadingIcon={Glyph(R.drawable.ic_archive,Muted,18)},onClick={expanded=false;session.keepCopy()})
   DropdownMenuItem(text={Text(bi("Забыть","Forget"),color=Alarm)},
    leadingIcon={Glyph(R.drawable.ic_trash_2,Alarm,18)},onClick={expanded=false;forget()})
  }
 }
}

@Composable internal fun CollabPanel(vm:Pocket,done:(()->Unit)?=null,computers:Boolean=false){
 // Opening a task from a notification can retire the entire panel mid-scan.
 val owner=remember{vm.panel}
 val active=vm.panel==owner
 val hub=vm.collab
 val devices=vm.computers
 val scope=rememberCoroutineScope()
 val prior=remember{hub.all.find{it.chat.id==vm.reconnectFrom}}
 val origin=remember{if(computers||prior==null&&devices.all.isNotEmpty())CollabInput.Computers else CollabInput.Scan}
 var selected by remember{mutableStateOf(devices.all.find{it.id==prior?.computer})}
 var input by remember{mutableStateOf(if(selected!=null)CollabInput.Rooms else origin)}
 var link by remember{mutableStateOf("")}
 var persist by remember{mutableStateOf(prior?.savedLink?:false)}
 var history by remember{mutableStateOf(prior?.history?:vm.prefs.getBoolean("collab.keep",true))}
 var scan by remember{mutableStateOf(false)}
 var joining by remember{mutableStateOf<CollabSession?>(null)}
 var remove by remember{mutableStateOf<CollabSession?>(null)}
 var inspecting by remember{mutableStateOf<CollabSession?>(null)}
 var requesting by remember{mutableStateOf<Job?>(null)}
 var failure by remember{mutableStateOf("")}
 var pairing by remember{mutableStateOf(false)}
 val valid=remember(link){CollabLink.parse(link)}
 val pair=remember(link){BridgeInvite.parse(link)}
 var checkPin by remember{mutableStateOf("")}
 val pending=joining
 val previous=hub.all.filter{it.admitted&&!it.archived}
 val back=LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
 fun cancelJoin(){
  requesting?.cancel();requesting=null;checkPin=""
  joining?.let{hub.forget(it.chat.id)}
  joining=null
 }
 fun navigate(page:CollabInput){
  cancelJoin()
  link="";failure="";input=page
 }
 fun pairAgain(){
  pairing=true
  navigate(CollabInput.Scan)
  scan=true
 }
 fun goBack(){
  when{
   scan->scan=false
   pending!=null||requesting!=null->cancelJoin()
   input==CollabInput.Review||input==CollabInput.Manual->navigate(CollabInput.Scan)
   input!=origin->{pairing=false;navigate(origin)}
   pairing->{pairing=false}
   done==null->vm.panel=PocketPanel.None
   else->back?.onBackPressed()
  }
 }
 fun enter(s:CollabSession){
  if(vm.importing)return
  vm.open(s.chat)
  done?.invoke()
 }
 fun request(block:suspend ()->Unit){
  if(requesting!=null||joining!=null||vm.importing)return
  failure=""
  requesting=scope.launch(start=CoroutineStart.LAZY){
   try{block()}catch(e:BridgeFailure){failure=bridgeError(e.code)}
   finally{if(requesting===coroutineContext[Job])requesting=null}
  }
  requesting?.start()
 }
 fun enroll(invite:BridgeInvite){
  request{
   val claim=withContext(Dispatchers.Default){invite.start(android.os.Build.MODEL?:"Android")}
   checkPin=claim.pin
   try{
    val device=claim.await()
    withContext(Dispatchers.IO){devices.save(device)}
    selected=device;link="";input=CollabInput.Rooms;pairing=false
   }finally{if(checkPin==claim.pin)checkPin=""}
  }
 }
 LaunchedEffect(active,pair,input){
  if(active&&input==CollabInput.Review&&pair!=null&&requesting==null)enroll(pair)
 }
 fun openOnMac(pc:BridgePair,id:String?,start:Boolean){
  request{
   hub.awaitHeaders()
   val existing=id?.let{hub.matching(pc.id,it,history)}
   if(existing!=null&&(existing.history==history||!existing.history&&history)){
    if(history&&!existing.history)hub.retain(existing)
    val fresh=hub.directory[pc].catalog?.rooms?.find{it.sessionId==id}
    if(existing.phase==RemotePhase.Live&&fresh!=null&&existing.writable!=(fresh.access=="control"))existing.disconnect()
    if(existing.phase!=RemotePhase.Live)hub.ensure(existing.chat.id,retry=start,allowResume=start)
    enter(existing)
    return@request
   }
   val room=if(start)hub.directory.launch(pc,id).sessionId else requireNotNull(id)
   val raw=hub.directory.resolve(pc,room)
   currentCoroutineContext().ensureActive()
   if(devices.all.none{it.id==pc.id})throw BridgeFailure("denied")
   link=raw
   joining=hub.create(raw,expectedSession=room)?:throw BridgeFailure("invalid")
  }
 }
 DisposableEffect(Unit){
  onDispose{vm.reconnectFrom=null;cancelJoin()}
 }
 BackHandler(active&&(scan||pending!=null||input!=origin||pairing||requesting!=null)){goBack()}
 LaunchedEffect(active,pending,pending?.phase,vm.importing){
  if(active&&pending!=null&&pending.phase==RemotePhase.Live&&!vm.importing){
   val pc=selected?.takeIf{input==CollabInput.Rooms}
   val admitted=hub.finishJoin(pending,link,persist&&pc==null,history,prior?.chat?.id,pc?.id)
   joining=null
   link=""
   enter(admitted)
  }
 }
 val page=CollabPage(input,pairing,scan,selected?.takeIf{input==CollabInput.Rooms},pending)
 SectionContent(page,Modifier.fillMaxSize(),stacked=true){shown->
  if(shown.camera){
   // AnimatedContent retains the outgoing page. Dispose the camera immediately
   // so its preview, callbacks and BackHandler never outlive the scan.
   CollabScanner(vm,{scan=false},activePage=active&&scan&&shown==page){value->
    if(scan&&vm.panel==owner&&shown==page){
     scan=false
     val code=value.trim()
     if(CollabLink.parse(code)==null&&BridgeInvite.parse(code)==null)
      vm.toast(bi("Нужен QR-код OMP или Bivak Bridge","Expected an OMP or Bivak Bridge QR code"))
     else{failure="";link=code;input=CollabInput.Review}
    }
   }
   return@SectionContent
  }
  val directory=shown.input==CollabInput.Computers
  val pending=shown.joining
  Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
   Head(when(shown.input){
    CollabInput.Computers->bi("Компьютеры","Computers")
    CollabInput.Rooms->shown.device?.name.orEmpty()
    else->if(shown.pairing||pair!=null)"Bivak Bridge" else "Collab"
   },onBack=::goBack)
   Column(Modifier.widthIn(max=520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
    .padding(start=16.dp,end=16.dp,bottom=28.dp),horizontalAlignment=Alignment.CenterHorizontally) content@{
    if(pending!=null){
     PairingMark()
     Text(pending.label,Modifier.padding(vertical=14.dp).semantics{liveRegion=LiveRegionMode.Polite},color=Sky,fontSize=15.sp)
     if(pending.notice.isNotBlank())Text(pending.notice,color=Alarm,fontSize=14.sp,textAlign=TextAlign.Center)
     TextButton(onClick=::cancelJoin){Text(bi("Назад","Back"),color=Muted)}
     return@content
    }
    if(directory){
     if(devices.all.isEmpty()){
      PairingMark()
      Spacer(Modifier.height(14.dp))
     }
     Column(Modifier.fillMaxWidth()){
      if(devices.all.isNotEmpty()){
       Section(bi("Мои устройства","My devices"))
       SettingGroup{
        devices.all.forEachIndexed{i,pc->
         if(i>0)Rule()
         Item(R.drawable.ic_monitor_smartphone,pc.name,when{
          previous.any{it.computer==pc.id&&it.phase==RemotePhase.Live}->bi("На связи","Connected")
          hub.directory[pc].error.isNotEmpty()->bi("Нет связи","Offline")
          else->hub.directory[pc].catalog?.project?.takeIf{it.isNotBlank()}?:bi("Открыть диалоги","Browse chats")
         }){
          selected=pc;navigate(CollabInput.Rooms)
         }
        }
       }
       Section(bi("Подключение","Connect"))
      }
      SettingGroup{
       Item(R.drawable.ic_monitor_smartphone,bi("Привязать компьютер","Pair computer"),
        bi("Новые и сохранённые диалоги OMP","New and saved OMP chats")){
        pairing=true;navigate(CollabInput.Scan)
       }
       Rule()
       Item(R.drawable.ic_scan_text,bi("Подключиться к диалогу","Connect to chat"),
        bi("Один диалог по QR-коду или ссылке OMP","One chat via an OMP link or QR code")){
        pairing=false;navigate(CollabInput.Scan)
       }
      }
      val other=previous.filter{it.computer==null}
      if(other.isNotEmpty()){
       Section(bi("Диалоги Collab","Collab chats"))
       SettingGroup{
        other.forEachIndexed{i,s->
         if(i!=0)Rule()
         key(s.chat.id){RemoteRow(s,{enter(s)}){SessionActions(s,{inspecting=s},{remove=s})}}
        }
       }
      }
      if(computers){
       Section(bi("Настройки","Preferences"))
       SettingGroup{
        Item(R.drawable.ic_messages_square,bi("Показывать в чатах","Show in chats"),arrow=false,toggle=hub.showInChat){hub.toggle()}
        Rule()
        HistoryChoice(history){history=!history;vm.prefs.edit().putBoolean("collab.keep",history).apply()}
       }
       Text(bi("История новых диалогов шифруется на телефоне. После отключения её можно открыть для чтения.",
        "New chat history is encrypted on this phone and stays readable after you disconnect."),
        Modifier.padding(start=5.dp,end=5.dp,top=8.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
      }
     }
    }else if(shown.input==CollabInput.Rooms){
     shown.device?.let{pc->
      ComputerRooms(vm,pc,prior,requesting!=null,history,{history=!history},{navigate(origin)},::pairAgain,
       start={id->openOnMac(pc,id,true)}){room->openOnMac(pc,room.sessionId,false)}
     }
    }else{
     val initial=shown.input==CollabInput.Scan
     val manual=shown.input==CollabInput.Manual
     val scanLabel=bi("Сканировать QR-код","Scan QR code")
     val manualLabel=bi("Ввести ссылку или код","Enter link or code")
     if(!manual)PairingMark()
     TitleLine(when{
      pair!=null->pair.name
      !initial&&!manual->bi("Подтвердите подключение","Confirm connection")
      shown.pairing->bi("Привязать компьютер","Pair computer")
      prior!=null->bi("Новая ссылка на диалог","New chat link")
      else->bi("Открыть диалог OMP","Open an OMP chat")
     })
     if(initial){
      if(shown.pairing){
       BridgeHint(bi("Откройте Bivak Bridge в строке меню Mac. Выберите «Добавить телефон» и отсканируйте код.",
        "Open Bivak Bridge in the Mac menu bar. Choose Add phone and scan the code."))
       SettingGroup{
        Item(R.drawable.ic_scan_text,bi("QR-код действует две минуты","QR code expires in two minutes"),arrow=false){}
        Rule()
        Item(R.drawable.ic_shield_check,bi("Подтвердите совпадение цифр на Mac","Confirm the matching digits on your Mac"),arrow=false){}
       }
      }else{
       BridgeHint(bi("Выполните команду в нужном диалоге на компьютере. Ссылка действует, пока открыт доступ.",
        "Run a command in the chat on your computer. The link works while sharing is on."))
       Group{
        TerminalCommand("/collab",bi("Управление","Control"))
        HorizontalDivider(Modifier.padding(horizontal=16.dp),color=LineColor)
        TerminalCommand("/collab view",bi("Только чтение","Read only"))
       }
      }
      Spacer(Modifier.height(18.dp))
      Primary(scanLabel,icon=R.drawable.ic_scan_text){scan=true}
     }else{
      if(manual&&checkPin.isEmpty()){
       Spacer(Modifier.height(14.dp))
       Field(link,bi("Ссылка или код","Link or code"),password=true){link=it.trim().take(4096);failure=""}
      }
      if(link.isNotBlank()&&pair==null){
       val relay=valid?.let{URI(it.endpoint).rawAuthority}
       Text(when{
        link.startsWith("bivak://pair/")->bi("Создайте новый код в Bivak Bridge на Mac","Generate a new code in Bivak Bridge on your Mac")
        valid==null->bi("Проверьте ссылку или код","Check the link or code")
        valid.writable->"$relay  ·  "+bi("Управление","Control")
        else->"$relay  ·  "+bi("Только чтение","Read only")
       },Modifier.padding(vertical=12.dp).semantics{liveRegion=LiveRegionMode.Polite},textAlign=TextAlign.Center,
        fontSize=14.sp,lineHeight=19.sp,color=if(valid==null)Alarm else Ink)
      }
      if(pair!=null){
       if(manual&&checkPin.isBlank())Text(pair.name+"  ·  "+pair.host,Modifier.padding(vertical=12.dp),color=Ink,fontSize=14.sp)
       if(checkPin.isNotBlank()){
        Text(checkPin.take(3)+" "+checkPin.takeLast(3),Modifier.padding(vertical=22.dp).semantics{liveRegion=LiveRegionMode.Polite},
         fontSize=36.sp,fontFamily=Mono,fontWeight=Medium,color=Sky)
        BridgeHint(bi("Сверьте эти цифры с кодом на Mac. Если они совпадают, подтвердите привязку в Bivak Bridge.",
         "Compare these digits with the code on your Mac. Confirm in Bivak Bridge only if they match."))
        TextButton(onClick={cancelJoin();navigate(CollabInput.Scan)}){Text(bi("Отменить","Cancel"),color=Muted)}
       }else if(requesting==null){
        BridgeHint(bi("Проверьте код подтверждения на обоих устройствах.","Check the confirmation code on both devices."))
        if(failure.isEmpty())Primary(bi("Привязать","Pair")){enroll(pair)}
        else Primary(scanLabel,icon=R.drawable.ic_scan_text){navigate(CollabInput.Scan);scan=true}
       }
      }else if(valid!=null){
       SettingGroup{
        HistoryChoice(history){history=!history}
        Rule()
        Item(R.drawable.ic_shield_check,bi("Запомнить ссылку","Remember link"),toggle=persist,arrow=false){persist=!persist}
       }
       BridgeHint(bi("Команды и изменения файлов выполняются на компьютере. Новая ссылка на другой диалог откроется отдельно.",
        "Commands and file changes run on the computer. A link to a different chat opens separately."))
       Primary(bi("Подключиться","Connect"),enabled=!vm.importing){
        if(joining==null)joining=hub.create(link)
       }
      }
     }
     if(checkPin.isEmpty()&&requesting==null)TextButton(onClick=touch{
      if(manual)scan=true else navigate(CollabInput.Manual)
     },modifier=Modifier.heightIn(min=48.dp)){
      Glyph(if(manual)R.drawable.ic_scan_text else R.drawable.ic_keyboard,Sky,17)
      Spacer(Modifier.width(7.dp))
      Text(if(manual)scanLabel else manualLabel,color=Sky,fontWeight=Medium,fontSize=14.sp)
     }
     if(initial&&!shown.pairing&&!computers&&prior==null){
      if(devices.all.isNotEmpty())SettingGroup{
       devices.all.forEach{pc->Item(R.drawable.ic_monitor_smartphone,pc.name){selected=pc;navigate(CollabInput.Rooms)}}
      }else TextButton({pairing=true}){Text(bi("Привязать через Bivak Bridge","Pair via Bivak Bridge"),color=Muted)}
     }
    }
    if(failure.isNotEmpty())Text(failure,Modifier.padding(vertical=10.dp).semantics{liveRegion=LiveRegionMode.Polite},color=Alarm,fontSize=14.sp)
   }
  }
 }
 inspecting?.let{s->AgentHub(vm,s){inspecting=null}}
 remove?.let{s->Confirm(bi("Забыть сеанс?","Forget session?"),
  bi("История, ссылка и черновик удалятся с телефона. OMP продолжит работу на компьютере.",
   "History, link and draft will be removed from this phone. OMP will keep running on the computer."),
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

@Composable private fun Modifier.weightlessScroll()=this.fillMaxWidth().heightIn(max=450.dp).verticalScroll(rememberScrollState())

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
 if(blocked){
  val ended=session.phase in setOf(RemotePhase.Offline,RemotePhase.Ended)
  val pc=session.computer?.let{id->vm.computers.all.find{it.id==id}}
  val stamp=remember(session.lastContact){
   java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(session.lastContact))
  }
  Column(Modifier.padding(horizontal=12.dp,vertical=6.dp).fillMaxWidth().pane(Surface2,22).padding(horizontal=14.dp,vertical=10.dp)){
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
    Glyph(if(ended)R.drawable.ic_archive else R.drawable.ic_monitor_smartphone,Sky,18)
    Column(Modifier.weight(1f)){
     Text(if(session.archived&&pc==null)bi("В истории · только чтение","History · read only") else session.label,color=Ink,fontSize=14.sp)
     Text(listOfNotNull(pc?.name,session.model.ifBlank{null},if(ended)stamp else null).joinToString(" · ").ifBlank{session.chat.pretty},
      color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
    if(pc!=null&&session.phase==RemotePhase.Live){
     Round(R.drawable.ic_refresh_cw,bi("Обновить права","Refresh permissions"),Color.Transparent,Muted){
      session.disconnect()
      vm.collab.ensure(session.chat.id,retry=true)
     }
    }else if(!ended)Round(R.drawable.ic_ellipsis,bi("Компьютеры","Computers"),Color.Transparent,Muted){vm.panel=PocketPanel.Computers}
   }
   if(pc!=null&&ended){
    val asleep=session.problem=="asleep"
    if(session.problem.isNotEmpty()&&!asleep)Text(bridgeError(session.problem),Modifier.padding(top=6.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
    TextButton({vm.collab.ensure(session.chat.id,retry=true,allowResume=true)}){
     Text(if(asleep)bi("Продолжить на Mac","Resume on Mac") else bi("Подключиться снова","Reconnect"),color=Sky)
    }
   }else if(ended)Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
    if(session.hasLink)TextButton({
     if(!session.reconnect())vm.collab.ensure(session.chat.id,retry=true)
    }){Text(bi("Повторить","Retry"),color=Sky)}
    TextButton({vm.reconnectFrom=session.chat.id;vm.panel=PocketPanel.Collab}){
     Text(if(session.hasLink)bi("Новая ссылка","New link") else bi("Подключиться снова","Reconnect"),color=Sky)
    }
   }
  }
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
