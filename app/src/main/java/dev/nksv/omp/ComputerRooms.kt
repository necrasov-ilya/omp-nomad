package dev.nksv.omp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable internal fun TitleLine(text:String){
 Text(text,Modifier.padding(top=6.dp).semantics{heading()},color=Ink,textAlign=TextAlign.Center,
  fontSize=22.sp,lineHeight=28.sp,fontWeight=Bold)
}

@Composable internal fun BridgeHint(text:String){
 Text(text,Modifier.padding(start=8.dp,end=8.dp,top=8.dp,bottom=18.dp),color=Muted,
  textAlign=TextAlign.Center,fontSize=14.sp,lineHeight=20.sp)
}

@Composable internal fun HistoryChoice(enabled:Boolean,click:()->Unit){
 Item(R.drawable.ic_history,bi("Хранить историю на телефоне","Keep history on this phone"),
  toggle=enabled,arrow=false,action=click)
}

internal fun bridgeError(code:String)=when(code){
 "expired"->bi("Время вышло. Создайте новый QR-код на Mac.","This code expired. Create a new QR code on your Mac.")
 "occupied"->bi("В открытом терминале выполните /collab, чтобы продолжить здесь.","Run /collab in the open terminal to continue here.")
 "unavailable"->bi("Проверьте выбранную папку и доступ к диалогу в Bridge.","Check the selected folder and chat access in Bridge.")
 "asleep"->bi("Можно продолжить с последнего сообщения.","Continue from your last message.")
 "starting"->bi("OMP ещё запускается. Обновите список через несколько секунд.","OMP is starting. Refresh in a few seconds.")
 "retired"->bi("Создайте на компьютере новый QR-код с адресом relay.bivak.workers.dev.",
  "Generate a new QR code on your computer using relay.bivak.workers.dev.")
 "stale"->bi("Доступ изменился. Обновите список диалогов.","Sharing changed. Refresh the chat list.")
 "denied"->bi("Компьютер отклонил запрос. Проверьте права доступа.","Access denied. Check sharing permissions on the computer.")
 "busy"->bi("Компьютер занят. Повторите чуть позже.","The computer is busy. Try again shortly.")
 "storage"->bi("Не удалось обновить ключ устройства.","Could not update the device key.")
 "invalid"->bi("Не удалось проверить ответ компьютера.","Could not verify the computer’s response.")
 else->bi("Проверьте сеть и убедитесь, что Mac не спит и Bivak Bridge запущен.",
  "Check your network. Make sure your Mac is awake and Bivak Bridge is running.")
}

@Composable internal fun ConnectionCard(host:String,error:String,connected:Boolean=false,busy:Boolean=false,
 enabled:Boolean=true,action:()->Unit){
 val retired=error=="retired"
 val waiting=error.isEmpty()&&!connected
 val tint=when{connected->Mint;waiting->Sky;else->Alarm}
 val title=when{
  busy->bi("Открываю диалог…","Opening chat…")
  waiting->bi("Ищу диалоги…","Finding chats…")
  connected->bi("На связи","Connected")
  retired->bi("Адрес устарел","Address changed")
  error=="denied"->bi("Доступ закрыт","Access denied")
  error=="busy"->bi("Компьютер занят","Computer busy")
  else->bi("Нет связи","Disconnected")
 }
 Group{
  Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Box(Modifier.size(42.dp).background(tint.copy(alpha=.12f),rounded(14)),contentAlignment=Alignment.Center){
     Glyph(when{retired->R.drawable.ic_server;error.isNotEmpty()->R.drawable.ic_cloud_off
      else->R.drawable.ic_monitor_smartphone},tint,23)
    }
    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
     Text(title,Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Ink,fontSize=17.sp,lineHeight=22.sp,fontWeight=Bold)
     Text(host,color=Muted,fontSize=13.sp,lineHeight=18.sp)
    }
    if(waiting||busy){
     if(LocalMotion.current)CircularProgressIndicator(Modifier.size(20.dp),color=Sky,strokeWidth=2.dp)
    }else if(connected&&enabled)Round(R.drawable.ic_refresh_cw,bi("Обновить","Refresh"),tint=Sky,onTap=action)
   }
   if(error.isNotEmpty()){
    Text(bridgeError(error),color=Muted,fontSize=14.sp,lineHeight=20.sp)
    if(retired)Primary(bi("Привязать заново","Pair again"),enabled=enabled,icon=R.drawable.ic_scan_text,onTap=action)
    else Primary(bi("Повторить подключение","Retry connection"),enabled=enabled,icon=R.drawable.ic_refresh_cw,onTap=action)
   }
  }
 }
}

@Composable internal fun ComputerRooms(vm:Pocket,pc:BridgePair,prior:CollabSession?,busy:Boolean,
 history:Boolean,toggle:()->Unit,close:()->Unit,pairAgain:()->Unit,start:(String?)->Unit={},directory:BridgeDirectory=vm.collab.directory,choose:(BridgeRoom)->Unit){
 var revision by remember(pc.id){mutableIntStateOf(0)}
 var confirm by remember(pc.id){mutableStateOf(false)}
 var removing by remember(pc.id){mutableStateOf(false)}
 var filter by remember(pc.id){mutableStateOf("")}
 val enabled=!busy&&!removing
 val state=directory[pc]
 val list=state.catalog
 LaunchedEffect(pc.id,revision){
  try{directory.refresh(pc,force=revision>0)}catch(_:BridgeFailure){}
 }
 Column(Modifier.fillMaxWidth()){
  val project=list?.project.orEmpty()
  ConnectionCard(project.ifBlank{if(pc.retired)pc.host else bi("Bivak Bridge · Mac","Bivak Bridge · Mac")},
   state.error,list!=null&&state.error.isEmpty(),busy,enabled&&!state.refreshing){if(state.error=="retired")pairAgain() else revision++}
  if(list!=null){
   val ready=enabled&&state.error.isEmpty()
   val rows=list.rooms
   val saved=list.history
   if(list.canCreate){
    Spacer(Modifier.height(12.dp))
    Primary(bi("Новый диалог","New chat"),enabled=ready,icon=R.drawable.ic_square_pen){start(null)}
   }
   if(rows.size+saved.size>8){
    Spacer(Modifier.height(12.dp))
    Field(filter,bi("Поиск по диалогам","Search chats"),lines=1){filter=it}
   }
   val visible=rows.filter{it.title.contains(filter,true)||it.project.contains(filter,true)}
   val past=saved.filter{it.title.contains(filter,true)||it.project.contains(filter,true)}
   if(visible.isNotEmpty()){
    Section(bi("Сейчас открыты","Live now"))
    SettingGroup{
     visible.sortedByDescending{it.sessionId==prior?.sessionId}.forEachIndexed{i,room->
      if(i>0)Rule()
      val title=room.title.ifBlank{room.project.ifBlank{bi("Новый диалог","New chat")}}
      val detail=listOfNotNull(room.project.takeIf{it.isNotBlank()&&it!=title&&it!=project},room.model.ifBlank{null},
       if(room.access=="view")bi("Только чтение","Read only") else null,
       if(room.busy)bi("Работает","Working") else null).joinToString(" · ")
      Item(if(room.busy)R.drawable.ic_sparkles else R.drawable.ic_terminal,title,detail){if(ready)choose(room)}
     }
    }
   }
   if(past.isNotEmpty()){
    Section(bi("Недавние на Mac","Recent on Mac"))
    var count by remember(pc.id,filter){mutableIntStateOf(10)}
    SettingGroup{
     past.take(count).forEachIndexed{i,room->
      if(i>0)Rule()
      val detail=listOfNotNull(room.project.takeIf{it.isNotBlank()&&it!=project},room.model.ifBlank{null},
       if(room.busy)bi("Открыт в терминале","Open in Terminal") else null).joinToString(" · ")
      Item(R.drawable.ic_history,room.title.ifBlank{room.project.ifBlank{"OMP"}},detail){
       if(ready){if(room.busy)vm.toast(bridgeError("occupied")) else start(room.sessionId)}
      }
     }
     if(count<past.size){
      Rule()
      Item(R.drawable.ic_plus,bi("Показать ещё","Show more"),arrow=false){count+=10}
     }
    }
   }
   if(past.isEmpty()&&visible.isEmpty()){
    Text(when{
     filter.isNotBlank()->bi("Ничего не найдено","No matches")
     list.canCreate->bi("Начните диалог здесь или откройте доступ из терминала командой /collab.","Start a chat here or share one from Terminal with /collab.")
     else->bi("Для новых диалогов выберите папку и разрешите управление в Bivak Bridge на Mac. Для просмотра откройте доступ в OMP командой /collab view.","To start chats, choose a folder and allow control in Bivak Bridge on your Mac. To view a chat, run /collab view in OMP.")
    },Modifier.padding(start=5.dp,end=5.dp,top=16.dp),color=Muted,fontSize=14.sp,lineHeight=20.sp)
   }
  }
  Section(bi("Устройство","Device"))
  SettingGroup{
   if(list!=null){
    HistoryChoice(history){if(enabled)toggle()}
    Rule()
   }
   Item(R.drawable.ic_trash_2,bi("Забыть компьютер","Forget computer"),tint=Alarm,arrow=false){if(enabled)confirm=true}
  }
 }
 if(confirm)Confirm(bi("Забыть компьютер?","Forget computer?"),
  bi("Ключ удалится с телефона. Сохранённые диалоги останутся для чтения. Для полного отзыва доступа удалите телефон в Bivak Bridge на Mac.",
   "The key will be removed from this phone. Saved chats stay readable. To revoke access, remove this phone in Bivak Bridge on your Mac."),
  bi("Забыть","Forget"),{confirm=false}){
   confirm=false;removing=true
   vm.scope.launch{
    try{
     withContext(Dispatchers.IO){vm.computers.remove(pc.id)}
     vm.collab.forgetComputer(pc.id)
     close()
    }catch(e:BridgeFailure){vm.toast(bridgeError(e.code))}finally{removing=false}
   }
  }
}
