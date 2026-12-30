package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable internal fun RunningChats(vm:Pocket,modifier:Modifier){
 Box(modifier.padding(horizontal=6.dp),contentAlignment=Alignment.Center){
  val run=vm.activeRun
  val usage=vm.active.lines.lastOrNull()?.usage
  if(!vm.busy&&usage==null)return@Box
  val hasMeter=run!=null||usage!=null
  val waiting=vm.runs.values.any{it.pending!=null}
  val density=LocalDensity.current
  var tip by remember(vm.active.id,vm.sheet){mutableStateOf(false)}
  val shape=rounded(24)
  val face=Modifier.widthIn(max=218.dp).shadow(3.dp,shape,clip=false).pane(Surface2,24)
  if(vm.busy){
   val label=run?.label?:if(waiting)"Нужен ответ" else "Задачи"
   Row(face.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    BoxWithConstraints(Modifier.weight(1f).clip(CircleShape).clickable(role=Role.Button,onClick=touch{vm.sheet=PocketSheet.Runs})
     .semantics{contentDescription="Активные задачи";stateDescription="$label, ${vm.runs.size} из $RunLimit"}
     .heightIn(min=48.dp).padding(start=12.dp,end=if(hasMeter)0.dp else 12.dp)){
     val wide=maxWidth>=with(density){133.sp.toDp()}
     Row(Modifier.align(Alignment.Center),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
      if(wide||waiting)Dot(if(waiting)Alarm else Sky,7)
      Text(label,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,fontSize=14.sp,fontWeight=Medium)
      if(wide||run==null)Text("${vm.runs.size}/$RunLimit",color=Muted,fontSize=12.sp,maxLines=1)
      Glyph(R.drawable.ic_chevron_down,Muted,14)
     }
    }
    if(hasMeter)ContextMeter(usage,Modifier.size(48.dp)){tip=!tip}
   }
  }else ContextMeter(usage,face.heightIn(min=48.dp).padding(horizontal=12.dp),summary=true){tip=!tip}
  if(tip){
   LaunchedEffect(Unit){delay(4000);tip=false}
   val message=remember(usage){
    if(usage==null)"OMP пока не сообщил размер контекста"
    else String.format(Locale.ROOT,"%,d из %,d токенов",usage.tokens,usage.contextWindow).replace(',',' ')
   }
   Popup(Alignment.TopCenter,IntOffset(0,with(density){55.dp.roundToPx()}),onDismissRequest={tip=false}){
    Text(message,Modifier.widthIn(max=286.dp).shadow(6.dp,rounded(14)).background(Panel).padding(horizontal=14.dp,vertical=10.dp),
     color=Ink,fontSize=14.sp,lineHeight=20.sp,fontWeight=Medium)
   }
  }
 }
}

@Composable private fun ContextMeter(usage:ContextUsage?,modifier:Modifier,summary:Boolean=false,tap:()->Unit){
 val fill=usage?.let{(it.tokens.toFloat()/it.contextWindow).coerceIn(0f,1f)}
 val percent=fill?.let{"${(100*it).roundToInt()}%"}
 val track=Muted.copy(alpha=.28f)
 val tint=if(fill!=null&&fill>=.9f)Alarm else Sky
 Row(modifier.clip(CircleShape).clickable(role=Role.Button,onClick=touch(tap)).semantics{
   contentDescription="Заполнение контекста"
   stateDescription=percent?:"Нет данных"
  },horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
  Canvas(Modifier.size(21.dp).padding(2.dp)){
   val width=3.dp.toPx()
   drawCircle(track,style=Stroke(width))
   if(fill!=null&&fill>0f)drawArc(tint,-90f,360f*fill,false,style=Stroke(width,cap=StrokeCap.Round))
   if(fill==null)drawCircle(track,1.8.dp.toPx())
  }
  if(summary)Text("Контекст $percent",Modifier.padding(start=8.dp),color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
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
    full->stringResource(R.string.tasks_full,RunLimit)
    !vm.busy->stringResource(R.string.tasks_complete)
    else->stringResource(R.string.tasks_available,RunLimit)
   },Modifier.padding(horizontal=5.dp),color=Muted,fontSize=14.sp,lineHeight=20.sp)
   if(!full)Primary("Новый чат",icon=R.drawable.ic_square_pen){vm.newChat()}
  }
 }
}
