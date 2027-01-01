package dev.nksv.omp

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex

private enum class ActivityType{Agents,Plan}

/** Rendered in the page overlay, outside both the list and the measured
 * composer. Expansion can change neither input position nor scroll range. */
@Composable internal fun ActivityPills(vm:Pocket,modifier:Modifier){
 if(!vm.activeBusy||vm.draftExpanded||vm.filtering)return
 val rowId=vm.lastLineId?:return
 val steps by remember(vm){derivedStateOf{vm.active.lines.lastOrNull()?.steps.orEmpty()}}
 val local=remember(steps){steps.flatMap{it.agents}.distinctBy{it.id}}
 val remote=if(vm.activeRemote)vm.collab.current else null
 val agents=remote?.agents.orEmpty()
 val plan=remember(steps){steps.lastOrNull{it.name=="todo"&&it.phase=="done"}?.tasks().orEmpty()}
 val tasks=remember(plan){plan.flatMap{it.tasks}.filter{it.status!="abandoned"}}
 val hasAgents=local.isNotEmpty()||agents.isNotEmpty()
 if(!hasAgents&&tasks.isEmpty())return
 key(vm.activeId,rowId){
  var expanded by remember{mutableStateOf<ActivityType?>(null)}
  var hub by remember{mutableStateOf(false)}
  if(hub&&remote!=null&&remote.pending==null)AgentHub(vm,remote){hub=false}
  if(expanded!=null)BackHandler{expanded=null}
  BoxWithConstraints(modifier.fillMaxWidth()){
   if(maxHeight<40.dp)return@BoxWithConstraints
   val width=maxWidth
   val height=minOf(320.dp,maxHeight-38.dp)
   if(hasAgents){
    val active=local.count{it.active}+agents.count{it.status=="running"}
    val all=local.size+agents.size
    ActivityPill(Modifier.align(Alignment.BottomStart),false,width,height,
     bi("Субагенты","Subagents"),if(active==all)"$all" else "$active/$all",R.drawable.ic_sparkles,
     expanded==ActivityType.Agents,{expanded=if(it)ActivityType.Agents else null}){
      local.forEach{agent->AgentDetail(agent)}
      if(remote!=null){
       agents.forEach{a->
        Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
         Text(a.name+" · "+a.statusLabel,color=Ink,fontSize=13.sp,fontWeight=Medium)
         if(a.detail.isNotBlank())Text(a.detail,color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
       }
       Text(bi("Управление субагентами","Manage subagents"),Modifier.clickable(onClick=touch{hub=true})
        .padding(vertical=10.dp),color=Sky,fontSize=13.sp)
      }
     }
   }
   if(tasks.isNotEmpty()){
    val done=tasks.count{it.status=="completed"}
    ActivityPill(Modifier.align(Alignment.BottomEnd),true,width,height,
     bi("Список задач","Task list"),"$done/${tasks.size}",R.drawable.ic_check_check,
     expanded==ActivityType.Plan,{expanded=if(it)ActivityType.Plan else null}){
      plan.forEach{phase->
       if(plan.size>1)Text(phase.name,color=Muted,fontSize=12.sp,fontWeight=Medium,modifier=Modifier.padding(vertical=4.dp))
       phase.tasks.filter{it.status!="abandoned"}.forEach{task->TaskTick(task)}
      }
     }
   }
  }
 }
}

@Composable private fun ActivityPill(modifier:Modifier,end:Boolean,width:Dp,height:Dp,
 title:String,count:String,icon:Int,open:Boolean,change:(Boolean)->Unit,details:@Composable ColumnScope.()->Unit){
 val motion=LocalLook.current.motion==Motion.FULL
 val anchor=if(end)Alignment.BottomEnd else Alignment.BottomStart
 val anim=if(motion)spring<IntSize>(dampingRatio=.86f,stiffness=470f) else snap()
 val reveal=if(motion)Modifier.animateContentSize(anim,alignment=anchor) else Modifier
 Column(modifier.zIndex(if(open)1f else 0f).shadow(3.dp,rounded(20)).pane(Surface2,20).then(reveal),
   horizontalAlignment=if(end)Alignment.End else Alignment.Start){
  if(open)Column(Modifier.width(width).heightIn(max=height).verticalScroll(rememberScrollState()).padding(start=15.dp,end=15.dp,top=10.dp)){
   details()
  }
  val drag=if(open)Modifier.pointerInput(Unit){
   var delta=0f
   detectVerticalDragGestures(onDragStart={delta=0f},onDragEnd={if(delta>26.dp.toPx())change(false)}){event,dy->
    event.consume();delta+=dy
   }
  }else Modifier
  Row((if(open)Modifier.width(width) else Modifier).then(drag)
   .clickable(role=Role.Button,onClick=touch{change(!open)}).semantics{contentDescription=title}
   .heightIn(min=37.dp).padding(horizontal=13.dp),
   horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
   if(open&&end)Text(title,Modifier.weight(1f),fontSize=13.sp,color=Ink,fontWeight=Medium)
   Glyph(icon,Sky,16)
   Text(count,fontSize=13.sp,color=Ink,fontWeight=Medium)
   if(open&&!end)Text(title,Modifier.weight(1f),fontSize=13.sp,color=Ink,fontWeight=Medium)
   if(open)Glyph(R.drawable.ic_chevron_down,Muted,15)
  }
 }
}

@Composable internal fun AgentDetail(agent:AgentStatus){
 var open by remember(agent.id){mutableStateOf(false)}
 val move=LocalLook.current.motion==Motion.FULL
 val degrees=animateFloatAsState(if(open)180f else 0f,if(move)tween(190) else snap(),label="agent details")
 val reveal=if(move)Modifier.animateContentSize(tween(190,easing=LinearOutSlowInEasing)) else Modifier
 Column(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=touch{open=!open}).then(reveal).padding(vertical=6.dp)){
  Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
   Glyph(if(agent.active)R.drawable.ic_sparkles else if(agent.state=="completed")R.drawable.ic_check else R.drawable.ic_circle_alert,
    if(agent.active)Sky else if(agent.state=="completed")Mint else Alarm,14)
   Text(agent.name,Modifier.weight(1f),color=Ink,fontSize=13.sp,fontWeight=Medium)
   if(agent.millis>0)Text(elapsedLabel(agent.millis),color=Muted,fontSize=11.sp)
   Glyph(R.drawable.ic_chevron_down,Muted,13,mod=Modifier.graphicsLayer{rotationZ=degrees.value})
  }
  if(agent.task.isNotBlank())Text(agent.task,color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=if(open)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
  if(agent.activity.isNotBlank()&&agent.active)Text(agent.activity,color=Sky,fontSize=12.sp,lineHeight=16.sp)
  if(open)Text(listOf(agent.model,agent.state).filter(String::isNotBlank).joinToString(" · "),color=Muted,fontSize=11.sp)
 }
}

@Composable private fun TaskTick(task:PlanTask){
 val done=task.status=="completed"
 val active=task.status=="in_progress"
 val motion=LocalLook.current.motion==Motion.FULL
 Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
  Crossfade(task.status,animationSpec=if(motion)tween(190) else snap(),label="task state"){status->
   Box(Modifier.size(16.dp),contentAlignment=Alignment.Center){
    when(status){
     "completed"->Glyph(R.drawable.ic_check,Mint,16)
     "in_progress"->{
      val rotation=if(motion)rememberInfiniteTransition(label="working").animateFloat(0f,360f,
       infiniteRepeatable(tween(4200,easing=LinearEasing)),label="agent spark") else null
      Glyph(R.drawable.ic_sparkles,Sky,16,mod=Modifier.graphicsLayer{rotationZ=rotation?.value?:0f})
     }
     else->Spacer(Modifier.size(10.dp).border(1.dp,Quiet,CircleShape))
    }
   }
  }
  val tone by animateColorAsState(if(done)Quiet else if(active)Sky else Ink,if(motion)tween(190) else snap(),label="task text")
  Text(task.text,Modifier.weight(1f),fontSize=13.sp,lineHeight=17.sp,color=tone,
   textDecoration=if(done)TextDecoration.LineThrough else null)
 }
}
