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
 "retired"->bi("Создайте на компьютере новый QR-код с адресом relay.bivak.workers.dev.",
  "Generate a new QR code on your computer using relay.bivak.workers.dev.")
 "stale"->bi("Доступ изменился. Обновите список диалогов.","Sharing changed. Refresh the chat list.")
 "denied"->bi("Компьютер отклонил запрос. Проверьте права доступа.","Access denied. Check sharing permissions on the computer.")
 "busy"->bi("Компьютер занят. Повторите чуть позже.","The computer is busy. Try again shortly.")
 "storage"->bi("Не удалось обновить ключ устройства.","Could not update the device key.")
 "invalid"->bi("Не удалось проверить ответ компьютера.","Could not verify the computer’s response.")
 else->bi("Проверьте интернет на обоих устройствах. На компьютере запустите Bivak Bridge и дождитесь сообщения «Bridge connected».",
  "Check the connection on both devices. Start Bivak Bridge on your computer and wait for “Bridge connected”.")
}

@Composable internal fun ConnectionCard(host:String,error:String,connected:Boolean=false,busy:Boolean=false,
 enabled:Boolean=true,action:()->Unit){
 val retired=error=="retired"
 val waiting=error.isEmpty()&&!connected
 val tint=when{connected->Mint;waiting->Sky;else->Alarm}
 val title=when{
  busy->bi("Открываю диалог…","Opening chat…")
  waiting->bi("Подключаюсь…","Connecting…")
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
 history:Boolean,toggle:()->Unit,close:()->Unit,pairAgain:()->Unit,choose:(BridgeRoom)->Unit){
 var revision by remember(pc.id){mutableIntStateOf(0)}
 var rooms by remember(pc.id,revision){mutableStateOf<List<BridgeRoom>?>(null)}
 var error by remember(pc.id,revision){mutableStateOf("")}
 var confirm by remember(pc.id){mutableStateOf(false)}
 var removing by remember(pc.id){mutableStateOf(false)}
 val enabled=!busy&&!removing
 val list=rooms
 LaunchedEffect(pc.id,revision){
  try{rooms=BridgeClient.list(pc)}catch(e:BridgeFailure){error=e.code}
 }
 Column(Modifier.fillMaxWidth()){
  ConnectionCard(pc.host,error,list!=null,busy,enabled){if(error=="retired")pairAgain() else revision++}
  if(list!=null){
   Section(bi("Открытые диалоги","Shared chats"))
   if(list.isEmpty()||prior!=null&&list.none{it.sessionId==prior.sessionId}){
    val hint=if(prior!=null)bi("Доступ к этому диалогу закрыт. Чтобы открыть его снова, выполните команду в OMP на компьютере.",
     "This chat is no longer shared. Run a command in OMP on your computer to share it again.")
    else bi("Чтобы открыть диалог на телефоне, выполните команду в OMP на компьютере.",
     "To open a chat on your phone, run a command in OMP on your computer.")
    Text(hint,Modifier.padding(start=5.dp,end=5.dp,bottom=10.dp),color=Muted,fontSize=14.sp,lineHeight=20.sp)
    Group{
     TerminalCommand("/collab",bi("Управление","Control"))
     HorizontalDivider(Modifier.padding(horizontal=16.dp),color=LineColor)
     TerminalCommand("/collab view",bi("Только чтение","Read only"))
    }
    if(list.isNotEmpty())Spacer(Modifier.height(12.dp))
   }
   if(list.isNotEmpty())SettingGroup{
    list.sortedByDescending{it.sessionId==prior?.sessionId}.forEachIndexed{i,room->
     if(i>0)Rule()
     val title=room.title.ifBlank{room.project.ifBlank{"OMP"}}
     val access=if(room.access=="control")bi("Управление","Control") else bi("Только чтение","Read only")
     val detail=listOf(room.project.takeUnless{it==title}.orEmpty(),room.model,access,if(room.busy)bi("Работает","Working") else "").filter{it.isNotBlank()}.joinToString(" · ")
     Item(if(room.sessionId==prior?.sessionId)R.drawable.ic_archive_restore else R.drawable.ic_terminal,
      title,detail){if(enabled)choose(room)}
    }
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
  bi("Ключ удалится с телефона. Сохранённые диалоги останутся для чтения. Чтобы отозвать код, выполните bivak-bridge reset на компьютере.",
   "The key will be removed from this phone. Saved chats stay readable. To revoke the code, run bivak-bridge reset on the computer."),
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
