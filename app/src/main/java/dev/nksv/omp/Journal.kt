package dev.nksv.omp

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.json.JSONObject

private val paragraphs=Regex("""\n\s*\n+""")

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
 Text(if(start==null&&seconds==0L)"<1 с" else "$seconds с",color=Muted,fontSize=13.sp,maxLines=1)
}

@Composable internal fun ThoughtChain(vm:Pocket,row:Line,running:Boolean,onReadSteps:()->Unit){
 var open by rememberSaveable(row.id,vm.showSteps){mutableStateOf(vm.showSteps)}
 val motion=LocalLook.current.motion
 val animate=motion==Motion.FULL
 val duration=if(open)225 else 165
 val progress=animateFloatAsState(if(open)1f else 0f,if(animate)tween(duration) else snap(),label="journal")
 val face=lerp(Panel,Surface2,.68f)
 var pillWidth by remember{mutableIntStateOf(0)}
 val press=remember{MutableInteractionSource()}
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
   // The ripple belongs to the whole morphing surface, not the rectangular
   // text slot. Clipping the drawing only keeps the full 48 dp touch target.
   clipPath(outline){this@onDrawWithContent.drawContent()}
  }
 }.indication(press,LocalIndication.current)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.weight(1f,fill=open)
    .clickable(press,null,role=Role.Button,onClickLabel=if(open)"Свернуть" else "Развернуть",onClick=touch{
     if(!open)onReadSteps()
     open=!open
    })
    .heightIn(min=48.dp),contentAlignment=Alignment.CenterStart){
    Row(Modifier.onSizeChanged{pillWidth=it.width}.padding(start=13.dp,end=11.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Glyph(R.drawable.ic_brain,Sky,18)
     Text("Ход решения",Modifier.weight(1f,false),color=Ink,fontSize=14.sp,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
     TurnDuration(if(running)vm.activeRun?.turnStartedAt else null,row.took)
     Glyph(R.drawable.ic_chevron_down,Muted,16,mod=Modifier.graphicsLayer{rotationZ=180f*progress.value})
    }
   }
   if(open)Box(Modifier.graphicsLayer{alpha=progress.value}){
    Round(R.drawable.ic_list_tree,"Открыть полный журнал",Color.Transparent,Muted,48,18){vm.openJournal(row)}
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
 Column(Modifier.fillMaxWidth().padding(start=13.dp,end=12.dp,bottom=11.dp)){
  chain.forEachIndexed{i,event->
   val first=i==0
   val last=i==chain.lastIndex
   when(event){
    is Event.Reason->{
     val parts=remember(event.thought.text){event.thought.text.split(paragraphs).filter(String::isNotBlank)}
     parts.forEachIndexed{j,text->
      val end=last&&j==parts.lastIndex
      ThoughtNode(text,first&&j==0,end,running&&end&&row.body.isEmpty(),event.thought.narration)
     }
    }
    is Event.Action->ActionNode(event.step,first,last,event.index==lastPlan){vm.openJournal(row,event.index)}
   }
  }
 }
}

@Composable private fun rail(first:Boolean,last:Boolean,center:Dp,gap:Dp):Modifier{
 val line=Quiet.copy(alpha=.32f)
 return Modifier.fillMaxWidth().drawBehind{
  val x=9.5.dp.toPx();val y=center.toPx()
  if(!first)drawLine(line,Offset(x,0f),Offset(x,y-gap.toPx()),1.25.dp.toPx())
  if(!last)drawLine(line,Offset(x,y+gap.toPx()),Offset(x,size.height),1.25.dp.toPx())
 }
}

@Composable private fun ActionNode(step:Step,first:Boolean,last:Boolean,showPlan:Boolean,onDetails:()->Unit){
 val tint=when{
  step.phase=="error"->Alarm
  !LocalLook.current.colorSteps->Muted
  step.phase=="done"->Mint
  step.phase=="run"->Sky
  else->Quiet
 }
 val plan=if(showPlan)remember(step){step.tasks()} else emptyList()
 Column(rail(first,last,24.dp,13.dp)){
  Row(Modifier.fillMaxWidth().clip(rounded(10)).clickable(role=Role.Button,onClickLabel="Открыть в журнале",onClick=touch(onDetails))
   .heightIn(min=48.dp).padding(end=4.dp),horizontalArrangement=Arrangement.spacedBy(9.dp)){
   Box(Modifier.size(19.dp,48.dp),contentAlignment=Alignment.Center){Glyph(symbol(step),tint,17)}
   Text(remember(step){summary(step)},Modifier.weight(1f).align(Alignment.CenterVertically),
    color=if(step.phase=="error")Alarm else Ink,fontSize=14.sp,lineHeight=20.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
   Glyph(R.drawable.ic_chevron_right,Quiet,15,mod=Modifier.align(Alignment.CenterVertically))
  }
  if(plan.isNotEmpty())Box(Modifier.padding(start=28.dp,bottom=8.dp)){PlanCard(plan)}
 }
}

@Composable private fun ThoughtNode(text:String,first:Boolean,last:Boolean,live:Boolean,narration:Boolean){
 val dot=if(live||narration)Sky else Muted
 val body=linkedText(text)
 val center=with(androidx.compose.ui.platform.LocalDensity.current){6.dp+10.sp.toDp()}
 Box(rail(first,last,center,6.dp).drawBehind{
  drawCircle(dot,if(live)4.dp.toPx() else 3.dp.toPx(),Offset(9.5.dp.toPx(),center.toPx()))
 }.padding(start=28.dp,top=6.dp,bottom=8.dp)){
  SelectionContainer{StreamText(body,live,if(narration)Ink else Muted,14.sp,21.sp)}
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
      Text(when{event.thought.narration->"Комментарий";event.thought.after<0->"Из истории · время не указано";else->"Рассуждения"},color=Sky,fontWeight=Medium,fontSize=13.sp)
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
 val title=when{search->step.searchLabel();todo->"План";else->step.name}
 val (status,tint)=when(step.phase){"run"->"В работе" to Sky;"done"->"Готово" to Mint;"error"->"Ошибка" to Alarm;else->"Прервано" to Quiet}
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
  DataSection(if(search)"Запрос" else "Входные данные",input,false)
  val plan=if(todo)remember(step){step.tasks()} else emptyList()
  if(plan.isNotEmpty()){
   HorizontalDivider(color=LineColor)
   PlanCard(plan,inline=true)
  }
  if(step.output.isNotBlank()&&(plan.isEmpty()||step.phase=="error")){
   HorizontalDivider(color=LineColor)
   DataSection("Результат",step.output,search)
  }
 }
}

@Composable private fun DataSection(label:String,body:String,links:Boolean){
 val ctx=LocalContext.current
 Column(Modifier.padding(start=14.dp,end=9.dp,bottom=13.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Text(label,Modifier.weight(1f),color=Muted,fontSize=13.sp)
   Round(R.drawable.ic_copy,"Скопировать: $label",Color.Transparent,Muted,40,16){copy(ctx,body)}
  }
  if(links)SearchResults(body) else SelectionContainer{Text(body,Modifier.fillMaxWidth().padding(end=5.dp),fontFamily=Mono,fontSize=13.sp,lineHeight=19.sp,color=Ink)}
 }
}
