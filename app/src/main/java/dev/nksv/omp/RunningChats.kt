package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable internal fun RunningChats(vm:Pocket,modifier:Modifier){
 Box(modifier,contentAlignment=Alignment.Center){
  if(!vm.busy)return@Box
  val waiting=vm.runs.values.count{it.pending!=null}
  val label=if(waiting>0)"Нужен ответ" else "Задачи"
  Row(Modifier.padding(horizontal=4.dp).clip(CircleShape).clickable(role=Role.Button,onClick=touch{vm.sheet="runs"})
   .semantics{contentDescription="Активные задачи"}.heightIn(min=46.dp).padding(horizontal=10.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
   Dot(if(waiting>0)Alarm else Sky,8)
   Text(label,Modifier.weight(1f,false),maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,fontSize=14.sp,fontWeight=Medium)
   Text("${vm.runs.size}/$RunLimit",color=Muted,fontSize=13.sp,maxLines=1)
   Glyph(R.drawable.ic_chevron_down,Muted,15)
  }
 }
}

@Composable internal fun RunIndicator(run:LiveRun){
 val waiting=run.pending!=null
 Row(Modifier.semantics{contentDescription=run.label},verticalAlignment=Alignment.CenterVertically){
  if(waiting)Glyph(R.drawable.ic_circle_alert,Alarm,17) else Dot(Sky)
 }
}

@Composable internal fun RunSheet(vm:Pocket){
 Sheet(vm,"Активные задачи"){
  Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)){
   if(vm.busy)Group(Surface2){
    vm.runs.values.sortedBy{it.slot}.forEachIndexed{i,run->
     val chat=vm.chats.first{it.id==run.id}
     if(i>0)Rule()
     key(run.token){
      Row(Modifier.fillMaxWidth().padding(end=6.dp),verticalAlignment=Alignment.CenterVertically){
       Row(Modifier.weight(1f).clickable(onClick=touch{vm.open(chat)}).padding(horizontal=14.dp,vertical=15.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Text(run.slot.toString(),fontFamily=Mono,color=if(run.pending!=null)Alarm else Sky,fontSize=16.sp)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
         Text(chat.pretty,color=Ink,fontWeight=Medium,fontSize=15.sp,lineHeight=20.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
         Text(run.label+if(run.id==vm.active.id)" · Этот чат" else "",color=if(run.pending!=null)Alarm else Muted,fontSize=13.sp,lineHeight=18.sp)
        }
        Glyph(R.drawable.ic_chevron_right,Quiet,16)
       }
       if(!run.stopping)Round(R.drawable.ic_square,"Остановить задачу ${run.slot}",Color.Transparent,Alarm,48,17){run.stop()}
      }
     }
    }
   }
   val full=vm.runs.size==RunLimit
   Text(when{
    full->"Все три места заняты. Дождитесь ответа или остановите одну из задач."
    !vm.busy->"Все задачи завершены. Ответы сохранены в чатах."
    else->"Можно запустить до трёх задач, по одной в каждом чате."
   },Modifier.padding(horizontal=5.dp),color=Muted,fontSize=14.sp,lineHeight=20.sp)
   if(!full)Primary("Новый чат",icon=R.drawable.ic_square_pen){vm.newChat()}
  }
 }
}
