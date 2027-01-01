package dev.nksv.omp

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
 "stale"->bi("Доступ изменился. Обновите список диалогов.","Sharing changed. Refresh the chat list.")
 "denied"->bi("Компьютер отклонил запрос. Проверьте права доступа.","Access denied. Check sharing permissions on the computer.")
 "busy"->bi("Компьютер занят. Повторите чуть позже.","The computer is busy. Try again shortly.")
 "storage"->bi("Не удалось обновить ключ устройства.","Could not update the device key.")
 "invalid"->bi("Не удалось проверить ответ компьютера.","Could not verify the computer’s response.")
 else->bi("Нет связи. Проверьте интернет и запустите Bivak Bridge на компьютере.","Offline. Check your connection and start Bivak Bridge on your computer.")
}

@Composable internal fun ComputerRooms(vm:Pocket,pc:BridgePair,prior:CollabSession?,busy:Boolean,
 history:Boolean,toggle:()->Unit,close:()->Unit,choose:(BridgeRoom)->Unit){
 var revision by remember{mutableIntStateOf(0)}
 var rooms by remember(revision){mutableStateOf<List<BridgeRoom>?>(null)}
 var error by remember(revision){mutableStateOf("")}
 var confirm by remember{mutableStateOf(false)}
 var removing by remember{mutableStateOf(false)}
 val list=rooms
 LaunchedEffect(pc.id,revision){
  try{rooms=BridgeClient.list(pc)}catch(e:BridgeFailure){error=bridgeError(e.code)}
 }
 BridgeHint(pc.host)
 if(error.isNotBlank())BridgeHint(error)
 else if(list==null)BridgeHint(bi("Проверяю подключение…","Checking connection…"))
 else if(list.isEmpty())BridgeHint(bi("Компьютер на связи. Введите /collab или /collab view в нужном диалоге OMP.",
  "Connected. Run /collab or /collab view in the OMP chat you want to open."))
 else{
  if(prior!=null&&list.none{it.sessionId==prior.sessionId})
   BridgeHint(bi("Этот диалог больше не опубликован. Откройте его на компьютере и выполните /collab.",
    "This chat is no longer shared. Open it on the computer and run /collab."))
  Section(bi("Открытые диалоги","Shared chats"))
  SettingGroup{
   list.sortedByDescending{it.sessionId==prior?.sessionId}.forEachIndexed{i,room->
    if(i>0)Rule()
    val access=if(room.access=="control")bi("Управление","Control") else bi("Только чтение","Read only")
    val detail=listOf(room.project,room.model,access,if(room.busy)bi("Работает","Working") else "").filter{it.isNotBlank()}.joinToString(" · ")
    Item(if(room.sessionId==prior?.sessionId)R.drawable.ic_archive_restore else R.drawable.ic_terminal,
     room.title.ifBlank{room.project.ifBlank{"OMP"}},detail){if(!busy&&!removing)choose(room)}
   }
  }
  Spacer(Modifier.height(14.dp))
  SettingGroup{HistoryChoice(history){if(!busy)toggle()}}
 }
 if(busy)BridgeHint(bi("Открываю диалог…","Opening chat…"))
 TextButton({revision++},enabled=!busy&&!removing&&(list!=null||error.isNotEmpty())){
  Glyph(R.drawable.ic_refresh_cw,Sky,16)
  Spacer(Modifier.width(6.dp))
  Text(bi("Обновить","Refresh"),color=Sky)
 }
 TextButton({confirm=true},enabled=!busy&&!removing){
  Text(bi("Забыть компьютер","Forget computer"),color=Alarm)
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
