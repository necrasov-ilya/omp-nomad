package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import org.json.JSONObject

internal fun planAction(args:String):String{
 val op=runCatching{JSONObject(args).optString("op")}.getOrNull()
 return when(op){
  "init"->bi("Составить план","Create plan")
  "append"->bi("Дополнить план","Add to plan")
  "view"->bi("Проверить план","Review plan")
  "start"->bi("Начать пункт плана","Start task")
  "done"->bi("Завершить пункт плана","Complete task")
  "rm","drop"->bi("Убрать пункт плана","Remove task")
  else->bi("Обновить план","Update plan")
 }
}

// Older archives kept only OMP's text summary, including its indented checklist.
internal fun Step.tasks():List<PlanPhase>{
 if(plan.isNotEmpty())return plan
 val phases=mutableListOf<PlanPhase>()
 var tasks=mutableListOf<PlanTask>()
 for(line in output.lineSequence()){
  if(line.startsWith("  ")&&!line.startsWith("   ")&&line.endsWith(':')){
   tasks=mutableListOf()
   phases.add(PlanPhase(line.trim().dropLast(1),tasks))
  }else if(line.startsWith("    - [X] ")||line.startsWith("    - [ ] ")){
   val status=when{
    line[7]=='X'->"completed"
    line.endsWith(" (in progress)")->"in_progress"
    line.endsWith(" (dropped)")->"abandoned"
    else->"pending"
   }
   tasks.add(PlanTask(line.drop(10).removeSuffix(" (in progress)").removeSuffix(" (dropped)"),status))
  }
 }
 return phases.filter{it.tasks.isNotEmpty()}
}

@Composable internal fun PlanCard(plan:List<PlanPhase>,inline:Boolean=false){
 val tasks=remember(plan){plan.flatMap{it.tasks}}
 if(tasks.isEmpty())return
 var expanded by remember{mutableStateOf(inline||tasks.size<=5)}
 val done=tasks.count{it.status=="completed"}
 val skipped=tasks.count{it.status=="abandoned"}
 val current=tasks.firstOrNull{it.status=="in_progress"}?:tasks.firstOrNull{it.status=="pending"}
 val progress=if(skipped==0)bi("$done из ${tasks.size}","$done of ${tasks.size}") else bi("$done из ${tasks.size} · снято $skipped","$done of ${tasks.size} · skipped $skipped")
 val complete=current==null&&done+skipped==tasks.size
 val tone=if(complete)Mint else Sky
 Column(if(inline)Modifier.fillMaxWidth() else Modifier.fillMaxWidth().pane(Panel,20)){
  Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=touch{expanded=!expanded}).heightIn(min=48.dp).padding(horizontal=14.dp,vertical=13.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
   Glyph(R.drawable.ic_list_checks,tone,19)
   Text(bi("План","Plan"),Modifier.weight(1f),fontWeight=Medium,color=Ink,fontSize=15.sp)
   Text(progress,fontSize=13.sp,color=Muted)
   Glyph(R.drawable.ic_chevron_down,Muted,17,mod=Modifier.rotate(if(expanded)180f else 0f))
  }
  Box(Modifier.padding(horizontal=15.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(LineColor)){
   Spacer(Modifier.fillMaxHeight().fillMaxWidth((done+skipped).toFloat()/tasks.size).background(tone))
  }
  Column(Modifier.padding(horizontal=15.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
   if(expanded)for(phase in plan){
    if(phase.name.isNotBlank()&&(plan.size>1||phase.name!="Tasks"))Text(phase.name,Modifier.padding(vertical=3.dp),color=Ink,fontSize=14.sp,lineHeight=19.sp,fontWeight=Medium)
    for(item in phase.tasks)TaskRow(item)
   }else if(current!=null)TaskRow(current)
  }
 }
}

@Composable private fun TaskRow(task:PlanTask){
 val (icon,tint,label)=when(task.status){
  "completed"->Triple(R.drawable.ic_circle_check,Mint,bi("Выполнено","Completed"))
  "in_progress"->Triple(R.drawable.ic_activity,Sky,bi("В работе","In progress"))
  "abandoned"->Triple(R.drawable.ic_circle_x,Quiet,bi("Снято","Skipped"))
  else->Triple(0,Quiet,bi("Ожидает","Pending"))
 }
 Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){stateDescription=label},horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Box(Modifier.size(19.dp),contentAlignment=Alignment.Center){
   if(icon!=0)Glyph(icon,tint,17) else Box(Modifier.size(13.dp).border(1.3.dp,tint,CircleShape))
  }
  Text(task.text,Modifier.weight(1f),fontSize=14.sp,lineHeight=20.sp,fontWeight=if(task.status=="in_progress")Medium else null,
   color=if(task.status=="in_progress")Ink else Muted,textDecoration=if(task.status=="abandoned")TextDecoration.LineThrough else null)
 }
}
