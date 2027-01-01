package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
 val run=vm.activeRun
 val usage=vm.active.lines.lastOrNull()?.usage
 val waiting=vm.runs.values.any{it.pending!=null}
 val density=LocalDensity.current
 Row(modifier.padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
  Box(Modifier.weight(1f).padding(end=4.dp),contentAlignment=Alignment.Center){
   if(vm.busy){
    val label=run?.label?:if(waiting)bi("Нужен ответ","Input needed") else bi("Задачи","Tasks")
    Row(Modifier.widthIn(max=218.dp).fillMaxWidth().pane(Surface2,24)
     .clickable(role=Role.Button,onClick=touch{vm.sheet=PocketSheet.Runs})
     .semantics{contentDescription=bi("Активные задачи","Active tasks");stateDescription="$label, ${vm.runs.size}"}
     .heightIn(min=48.dp).padding(horizontal=10.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
     if(waiting)Dot(Alarm,7)
     Text(label,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,fontSize=13.sp,fontWeight=Medium)
     if(vm.runs.size>1)Text(vm.runs.size.toString(),color=Muted,fontSize=12.sp,maxLines=1)
     Glyph(R.drawable.ic_chevron_down,Muted,14)
    }
   }
  }
  if(run==null&&usage==null)return@Row
  var tip by remember(vm.active.id,vm.sheet,vm.busy){mutableStateOf(false)}
  Box{
   ContextMeter(usage,Modifier.size(48.dp).pane(Surface2,24)){tip=!tip}
  if(tip){
   LaunchedEffect(Unit){delay(4000);tip=false}
   val message=remember(usage){
    if(usage==null)bi("OMP пока не сообщил размер контекста","Context size not available yet")
    else String.format(Locale.ROOT,bi("%,d из %,d токенов","%,d of %,d tokens"),usage.tokens,usage.contextWindow).replace(',',' ')
   }
   Popup(Alignment.TopCenter,IntOffset(0,with(density){55.dp.roundToPx()}),onDismissRequest={tip=false}){
    Text(message,Modifier.widthIn(max=286.dp).shadow(6.dp,rounded(14)).background(Panel).padding(horizontal=14.dp,vertical=10.dp),
     color=Ink,fontSize=14.sp,lineHeight=20.sp,fontWeight=Medium)
   }
   }
  }
 }
}

@Composable private fun ContextMeter(usage:ContextUsage?,modifier:Modifier,tap:()->Unit){
 val fill=usage?.let{(it.tokens.toFloat()/it.contextWindow).coerceIn(0f,1f)}
 val percent=fill?.let{"${(100*it).roundToInt()}%"}
 val track=Muted.copy(alpha=.28f)
 val tint=if(fill!=null&&fill>=.9f)Alarm else Sky
 Row(modifier.clickable(role=Role.Button,onClick=touch(tap)).semantics{
   contentDescription=bi("Заполнение контекста","Context usage")
   stateDescription=percent?:bi("Нет данных","No data")
  },horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
  Canvas(Modifier.size(19.dp).padding(2.dp)){
   val width=3.dp.toPx()
   drawCircle(track,style=Stroke(width))
   if(fill!=null&&fill>0f)drawArc(tint,-90f,360f*fill,false,style=Stroke(width,cap=StrokeCap.Round))
   if(fill==null)drawCircle(track,1.8.dp.toPx())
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
 Sheet(vm,bi("Активные задачи","Active tasks")){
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
         Text(run.label+if(run.id==vm.active.id)bi(" · Этот чат"," · This chat") else "",color=if(run.pending!=null)Alarm else Muted,fontSize=13.sp,lineHeight=18.sp)
        }
        Glyph(R.drawable.ic_chevron_right,Quiet,16)
       }
       if(!run.stopping)Round(R.drawable.ic_square,bi("Остановить задачу ${run.slot}","Stop task ${run.slot}"),Color.Transparent,Alarm,48,17){run.stop()}
      }
     }
    }
   }
   if(!vm.busy)Text(stringResource(R.string.tasks_complete),Modifier.padding(horizontal=5.dp),color=Muted,fontSize=14.sp)
   ChoiceBar(listOf(bi("Автоматически","Automatic"),bi("Без ограничений","Unlimited")),if(vm.unlimitedRuns)1 else 0){
    vm.allowUnlimitedRuns(it==1)
   }
   Text(if(vm.unlimitedRuns)bi("Android может остановить задачи при нехватке памяти.","Android can stop tasks when memory is low.")
    else bi("При нехватке памяти новые задачи подождут в очереди.","New tasks wait in the queue when memory is low."),
    Modifier.padding(horizontal=5.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
   vm.runtime.exitReason?.let{Text(it,Modifier.padding(horizontal=5.dp),color=Alarm,fontSize=13.sp)}
   Primary(bi("Новый чат","New chat"),icon=R.drawable.ic_square_pen){vm.newChat()}
  }
 }
}
