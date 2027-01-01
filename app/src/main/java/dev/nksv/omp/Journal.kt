package dev.nksv.omp

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.json.JSONObject


// Both surfaces use the number of tool starts seen when the explanation arrived.
// A completion updates its own row; it must not move past a more recent event.
private sealed interface Event {
 data class Reason(val thought:Thought):Event
 data class Action(val index:Int,val step:Step):Event
}

@Composable private fun events(line:Line,showThoughts:Boolean):List<Event>{
 return remember(line.steps,line.thoughts,showThoughts){
  val groups=line.thoughts.filter{it.narration||showThoughts}.groupBy{it.after}
  buildList{
   for(i in -1..line.steps.size){
    groups[i]?.forEach{add(Event.Reason(it))}
    if(i in line.steps.indices)add(Event.Action(i,line.steps[i]))
   }
  }
 }
}

// Keep the clock local to this label. Streaming chunks and scrolling the row
// back into view must not restart it or recompose the transcript every second.
@Composable private fun TurnDuration(start:Long?,took:Long){
 if(start==null&&took<=0L)return
 val seconds=if(start==null)took/1000L else{
  val owner=LocalLifecycleOwner.current
  var elapsed by remember(start){mutableLongStateOf((System.currentTimeMillis()-start).coerceAtLeast(0L)/1000L)}
  LaunchedEffect(owner,start){
   owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
    while(true){
     val ms=(System.currentTimeMillis()-start).coerceAtLeast(0L)
     elapsed=ms/1000L
     delay(1000L-ms%1000L)
    }
   }
  }
  elapsed
 }
 Text(elapsedLabel(seconds*1000),color=Muted,fontSize=11.sp,maxLines=1)
}

@Composable internal fun ThoughtChain(vm:Pocket,row:Line,running:Boolean,onReadSteps:()->Unit){
 var open by rememberSaveable(row.id,vm.showSteps){mutableStateOf(vm.showSteps)}
 val motion=LocalLook.current.motion
 val animate=motion==Motion.FULL
 val duration=if(open)225 else 165
 var step by remember(row.id){mutableIntStateOf(0)}
 val owner=LocalLifecycleOwner.current
 if(running&&vm.liveWords&&LocalFiguresVisible.current)LaunchedEffect(owner,row.id){
  owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
   while(true){delay(6300);step++}
  }
 }
 val title=when{
  running->workLabel(vm.activeRun,row,vm.liveWords,step)
  row.interruptedTurn->bi("Работа прервана","Interrupted")
  row.note.isNotBlank()->bi("Журнал задачи","Task log")
  row.took>0->bi("Работал ","Worked for ")+elapsedLabel(row.took)
  else->bi("Журнал работы","Activity log")
 }
 val progress=animateFloatAsState(if(open)1f else 0f,if(animate)tween(duration) else snap(),label="journal")
 val face=lerp(Panel,Surface2,.68f)
 var pillWidth by remember{mutableIntStateOf(0)}
 // The painted capsule is smaller than the 48 dp hit target. As it expands,
 // only its edges move. Text and the timeline stay at their final line widths.
 Column(Modifier.fillMaxWidth().drawWithCache{
  val t=progress.value
  val width=pillWidth+(size.width-pillWidth)*t
  val inset=6.dp.toPx()*(1f-t)
  val radius=(18+3*t).dp.toPx()
  val x=if(layoutDirection==LayoutDirection.Ltr)0f else size.width-width
  val outline=Path().apply{addRoundRect(RoundRect(x,inset,x+width,size.height-inset,CornerRadius(radius)))}
  onDrawWithContent{
   drawPath(outline,face)
   // The morph is the tap feedback. Keep the 48 dp header interactive
   // without projecting a ripple over the entire expanded transcript.
   clipPath(outline){this@onDrawWithContent.drawContent()}
  }
 }){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.weight(1f,fill=open).semantics{contentDescription=bi("Ход решения","Activity timeline")}
    .clickable(interactionSource=null,indication=null,role=Role.Button,onClickLabel=if(open)bi("Свернуть","Collapse") else bi("Развернуть","Expand"),onClick=touch{
     if(!open)onReadSteps()
     open=!open
    })
    .heightIn(min=48.dp),contentAlignment=Alignment.CenterStart){
    Row(Modifier.onSizeChanged{pillWidth=it.width}.padding(horizontal=10.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
     ThinkingLabel(running,running&&row.steps.any{it.phase=="run"},face,title)
     if(running)TurnDuration(vm.activeRun?.turnStartedAt,0L)
     Glyph(R.drawable.ic_chevron_down,Muted,16,mod=Modifier.graphicsLayer{rotationZ=180f*progress.value})
    }
   }
   if(open)Box(Modifier.graphicsLayer{alpha=progress.value}){
    Round(R.drawable.ic_list_tree,bi("Открыть полный журнал","Open full log"),Color.Transparent,Muted,48,18){vm.openJournal(row)}
   }
  }
  AnimatedVisibility(open,
   enter=if(animate)expandVertically(tween(duration),expandFrom=Alignment.Top)+fadeIn(tween(150,55)) else EnterTransition.None,
   exit=if(animate)shrinkVertically(tween(duration),shrinkTowards=Alignment.Top)+fadeOut(tween(100)) else ExitTransition.None){
   ChainEvents(vm,row,running)
  }
 }
}

@Composable private fun ChainEvents(vm:Pocket,row:Line,running:Boolean){
 val chain=events(row,vm.showThinking)
 val lastPlan=remember(row.steps){row.steps.indexOfLast{it.name=="todo"&&it.phase=="done"}}
 Column(Modifier.fillMaxWidth().padding(start=10.dp,end=8.dp,bottom=7.dp)){
  var index=0
  while(index<chain.size){
   val i=index
   val event=chain[i]
   index++
   when(event){
    is Event.Reason->key(row.id,i){
     val last=i==chain.lastIndex
     val live=running&&last&&row.body.isEmpty()
     if(event.thought.narration)ThoughtNode(event.thought.text,i==0,last,live,true)
     else ThinkingBlock(event.thought.text,i==0,last,live)
    }
    is Event.Action->{
     if(event.step.phase=="done"&&event.step.name in setOf("read","grep","glob","edit","write")){
      while(index<chain.size){
       val next=(chain[index] as? Event.Action)?.step?:break
       if(next.name!=event.step.name||next.phase!="done")break
       index++
      }
     }
     val count=index-i
     val total=if(count==1)event.step.elapsed else row.steps.subList(event.index,event.index+count).sumOf{it.elapsed}
     key(event.step.id,i){ActionNode(event.step,i==0,index==chain.size,event.index==lastPlan,count,total){vm.openJournal(row,event.index)}}
    }
   }
  }
 }
}

@Composable private fun ThinkingBlock(text:String,first:Boolean,last:Boolean,live:Boolean){
 var open by rememberSaveable{mutableStateOf(false)}
 Column(rail(first,last,15.dp,10.dp)){
  Row(Modifier.clip(rounded(12)).clickable(role=Role.Button,onClick=touch{open=!open})
   .heightIn(min=30.dp).padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically,
   horizontalArrangement=Arrangement.spacedBy(7.dp)){
   Glyph(R.drawable.ic_brain,if(live)Sky else Quiet,13)
   Text("Thinking",fontSize=12.sp,color=Muted,fontWeight=Medium)
   Glyph(R.drawable.ic_chevron_down,Quiet,12,mod=Modifier.rotate(if(open)180f else 0f))
  }
  if(open)Box(Modifier.padding(start=23.dp,end=5.dp,bottom=5.dp)){
   SelectionContainer{StreamText(linkedText(text),live,Muted,12.5.sp,17.sp)}
  }
 }
}

internal fun groupedAction(name:String,count:Int)=when(name){
 "read"->bi("Прочитано файлов · $count","Files read · $count")
 "edit"->bi("Правок · $count","Edits · $count")
 "write"->bi("Создано файлов · $count","Files created · $count")
 else->bi("Поисковых запросов · $count","Searches · $count")
}

@Composable private fun rail(first:Boolean,last:Boolean,center:Dp,gap:Dp):Modifier{
 val line=Quiet.copy(alpha=.32f)
 return Modifier.fillMaxWidth().drawBehind{
  val x=9.5.dp.toPx();val y=center.toPx()
  if(!first)drawLine(line,Offset(x,0f),Offset(x,y-gap.toPx()),1.25.dp.toPx())
  if(!last)drawLine(line,Offset(x,y+gap.toPx()),Offset(x,size.height),1.25.dp.toPx())
 }
}

@Composable private fun ActionNode(step:Step,first:Boolean,last:Boolean,showPlan:Boolean,count:Int,total:Long,onDetails:()->Unit){
 val tint=when{
  step.phase=="error"->Alarm
  !LocalLook.current.colorSteps->Muted
  step.phase=="done"->Mint
  step.phase=="run"->Sky
  else->Quiet
 }
 val plan=if(showPlan)remember(step){step.tasks()} else emptyList()
 val shade by animateColorAsState(tint,if(LocalLook.current.motion==Motion.FULL)tween(220) else snap(),label="tool phase")
 Column(rail(first,last,16.dp,10.dp)){
  Row(Modifier.fillMaxWidth().clip(rounded(10)).clickable(role=Role.Button,onClickLabel=bi("Открыть в журнале","Open in log"),onClick=touch(onDetails))
   .heightIn(min=32.dp).padding(end=2.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){
   Box(Modifier.size(19.dp,32.dp),contentAlignment=Alignment.Center){
    Glyph(if(step.phase=="error")R.drawable.ic_circle_alert else symbol(step),shade,14)
    if(step.phase=="run")Dot(shade,4)
   }
   Text(remember(step,count,Language.english){if(count>1)groupedAction(step.name,count) else summary(step)},Modifier.weight(1f).align(Alignment.CenterVertically),
    color=if(step.phase=="error")Alarm else Ink,fontSize=12.5.sp,lineHeight=17.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
   if(total>0)Text(elapsedLabel(total),Modifier.align(Alignment.CenterVertically),color=Quiet,fontSize=11.sp)
   Glyph(R.drawable.ic_chevron_right,Quiet,12,mod=Modifier.align(Alignment.CenterVertically))
  }
  if(plan.isNotEmpty())Column(Modifier.padding(start=24.dp,bottom=4.dp)){
   plan.flatMap{it.tasks}.forEach{item->
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
     if(item.status=="completed")Glyph(R.drawable.ic_check,Mint,12) else Dot(Quiet,4)
     Text(item.text,fontSize=12.sp,lineHeight=16.sp,color=Muted)
    }
   }
  }
 }
}

@Composable private fun ThoughtNode(text:String,first:Boolean,last:Boolean,live:Boolean,narration:Boolean){
 val dot=if(live||narration)Sky else Muted
 val body=linkedText(text)
 val center=with(androidx.compose.ui.platform.LocalDensity.current){4.dp+8.sp.toDp()}
 Box(rail(first,last,center,6.dp).drawBehind{
  drawCircle(dot,if(live)4.dp.toPx() else 3.dp.toPx(),Offset(9.5.dp.toPx(),center.toPx()))
 }.padding(start=24.dp,top=3.dp,bottom=4.dp)){
  SelectionContainer{StreamText(body,live,if(narration)Ink else Muted,12.5.sp,17.sp)}
 }
}

@Composable internal fun Journal(line:Line,showThoughts:Boolean,step:Int){
 val chain=events(line,showThoughts)
 val start=if(step<0)0 else chain.indexOfFirst{it is Event.Action&&it.index==step}.coerceAtLeast(0)
 val state=rememberLazyListState(initialFirstVisibleItemIndex=start)
 LazyColumn(Modifier.fillMaxWidth(),state,contentPadding=PaddingValues(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  chain.forEachIndexed{i,event->
   when(event){
    is Event.Reason->item("thought:$i"){
     Column{
      Text(when{event.thought.narration->bi("Комментарий","Comment");event.thought.after<0->bi("Из истории · время не указано","History · time unavailable");else->bi("Рассуждения","Reasoning")},color=Sky,fontWeight=Medium,fontSize=13.sp)
      ThoughtNode(event.thought.text,true,true,false,event.thought.narration)
     }
    }
    is Event.Action->item("step:${event.index}"){ActionPanel(event.index,event.step)}
   }
  }
 }
}

@Composable private fun ActionPanel(index:Int,step:Step){
 val search=step.name=="web_search"
 val todo=step.name=="todo"
 val title=when{search->step.searchLabel();todo->bi("План","Plan");else->summary(step)}
 val (status,tint)=when(step.phase){"run"->bi("В работе","Running") to Sky;"done"->bi("Готово","Done") to Mint;"error"->bi("Ошибка","Error") to Alarm;else->bi("Прервано","Interrupted") to Quiet}
 Group(Surface2){
  Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
   Glyph(symbol(step),Ink,18)
   Text("${index+1}  $title",Modifier.weight(1f),fontSize=15.sp,fontWeight=Medium,color=Ink,maxLines=2,overflow=TextOverflow.Ellipsis)
   Text(status,color=tint,fontSize=13.sp)
  }
  HorizontalDivider(color=LineColor)
  val input=remember(step.args){when{
   search->runCatching{JSONObject(step.args).getString("query")}.getOrDefault(step.args)
   else->step.args
  }}
  if(todo)Text(remember(step.args){planAction(step.args)},fontSize=14.sp,color=Ink,modifier=Modifier.padding(start=14.dp,top=12.dp))
  if(step.elapsed>0)Text(step.name+" · "+elapsedLabel(step.elapsed),Modifier.padding(start=14.dp,top=8.dp),fontSize=12.sp,color=Muted)
  if(step.agents.isNotEmpty())Column(Modifier.padding(horizontal=14.dp)){step.agents.forEach{AgentDetail(it)}}
  DataSection(if(search)bi("Запрос","Query") else bi("Входные данные","Input"),input,false)
  val plan=if(todo)remember(step){step.tasks()} else emptyList()
  if(plan.isNotEmpty()){
   HorizontalDivider(color=LineColor)
   PlanCard(plan,inline=true)
  }
  if(step.output.isNotBlank()&&(plan.isEmpty()||step.phase=="error")){
   HorizontalDivider(color=LineColor)
   DataSection(bi("Результат","Result"),step.output,search)
  }
 }
}

@Composable private fun DataSection(label:String,body:String,links:Boolean){
 val ctx=LocalContext.current
 Column(Modifier.padding(start=14.dp,end=9.dp,bottom=13.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Text(label,Modifier.weight(1f),color=Muted,fontSize=13.sp)
   Round(R.drawable.ic_copy,bi("Скопировать: $label","Copy $label"),Color.Transparent,Muted,40,16){copy(ctx,body)}
  }
  if(links)SearchResults(body) else SelectionContainer{Text(body,Modifier.fillMaxWidth().padding(end=5.dp),fontFamily=Mono,fontSize=13.sp,lineHeight=19.sp,color=Ink)}
 }
}
