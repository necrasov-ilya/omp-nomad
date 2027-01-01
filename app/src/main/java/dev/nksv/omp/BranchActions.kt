package dev.nksv.omp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable internal fun ForkDialog(vm:Pocket){
 val request=vm.pendingFork?:return
 val retry=request.retry!=null
 val pulse=rememberPulse()
 val close={if(!vm.forking)vm.pendingFork=null}
 AlertDialog(onDismissRequest=close,containerColor=Panel,
  title={Text(if(retry)bi("Создать ответ заново?","Regenerate response?") else bi("Начать новую ветку?","Create a new branch?"),fontSize=18.sp,color=Ink)},
  text={
   Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
    Text(request.retry?.body?:request.source.pretty,Modifier.fillMaxWidth().pane(Surface2,14).padding(12.dp),
     fontSize=14.sp,lineHeight=19.sp,color=Ink,maxLines=3,overflow=TextOverflow.Ellipsis)
    Text(if(retry)bi("Запрос уйдёт в новую ветку. Старый ответ сохранится. Файлы общие, агент может повторно выполнить команды и правки.","Your request will be sent in a new branch. The previous answer is kept. Files are shared and the agent may rerun commands and edits.")
     else bi("История до этого сообщения включительно перейдёт в отдельный чат. Файлы останутся общими с исходным чатом.","Messages up to and including this one will be copied to a new chat. Files remain shared with the original chat."),
     fontSize=14.sp,lineHeight=20.sp,color=Muted)
    if(retry&&request.origin==request.source.id&&!vm.forking){
     TextButton(onClick=touch{
      val answer=vm.active.lines.find{it.id==request.child.forkAt}
      close()
      if(answer!=null)vm.insertRequest(answer)
     }){Text(bi("Вставить в черновик","Insert into draft"),color=Sky)}
    }
   }
  },
  confirmButton={
   TextButton(onClick={pulse(if(retry)Pulse.Send else Pulse.Confirm);vm.confirmFork(request)},enabled=!vm.forking){
    if(vm.forking)CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp,color=Sky)
    else Text(if(retry)bi("Повторить","Retry") else bi("Создать","Create"),color=Sky)
   }
  },
  dismissButton={TextButton(onClick={pulse(Pulse.Cancel);close()},enabled=!vm.forking){Text(bi("Отмена","Cancel"),color=Muted)}})
}

// Keep the branch point navigable in either direction without showing a tree
// under every message. The child retains its complete history after deletion.
@Composable internal fun BranchLink(vm:Pocket,targets:List<ThreadData>,parent:Boolean=false){
 if(targets.isEmpty())return
 var expanded by remember{mutableStateOf(false)}
 Box{
  Row(Modifier.clip(CircleShape).clickable(role=Role.Button,onClick=touch{
   if(targets.size==1)vm.open(targets.first()) else expanded=true
  }).heightIn(min=48.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,
   horizontalArrangement=Arrangement.spacedBy(6.dp)){
   Glyph(R.drawable.ic_git_branch,Muted,15)
   Text(when{
    parent->bi("Из чата «${targets.first().pretty}»","From “${targets.first().pretty}”")
    targets.size==1->bi("Открыть ветку","Open branch")
    else->bi("Ветки · ${targets.size}","Branches · ${targets.size}")
   },color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
   Glyph(R.drawable.ic_chevron_right,Quiet,14)
  }
  ActionBubble(bi("Ветки","Branches"),close={expanded=false},visible=expanded){
   targets.forEachIndexed{index,t->
    BubbleAction(R.drawable.ic_git_branch,"${index+1}. ${t.pretty}"){expanded=false;vm.open(t)}
   }
  }
 }
}
