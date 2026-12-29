package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

private val paragraphs=Regex("""\n\s*\n+""")
private val emphasis=Regex("""\*\*([^*\n]+)\*\*""")

@Composable internal fun ThoughtChain(row:Line,running:Boolean){
 var open by rememberSaveable(row.id){mutableStateOf(running)}
 val parts=remember(row.thoughts){row.thoughts.flatMap{it.text.split(paragraphs)}.filter{it.isNotBlank()}}
 if(parts.isEmpty())return
 Column(Modifier.fillMaxWidth()){
  Row(Modifier.clip(rounded(12)).clickable(role=Role.Button,onClick=touch{open=!open}).padding(top=10.dp,bottom=10.dp,end=9.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
   Glyph(R.drawable.ic_brain,Sky,19)
   Text("Ход решения",color=Ink,fontSize=14.sp,fontWeight=Medium)
   Text(parts.size.toString(),color=Muted,fontSize=13.sp)
   Glyph(R.drawable.ic_chevron_down,Muted,17,mod=Modifier.rotate(if(open)180f else 0f))
  }
  if(open)parts.forEachIndexed{i,part->ThoughtNode(part,i==0,i==parts.lastIndex,running&&i==parts.lastIndex)}
 }
}

@Composable private fun ThoughtNode(text:String,first:Boolean,last:Boolean,live:Boolean){
 val ink=Ink
 val line=Quiet.copy(alpha=.32f)
 val dot=if(live)Sky else Muted
 val body=remember(text,ink){buildAnnotatedString{
  var cursor=0
  for(m in emphasis.findAll(text)){
   append(text.substring(cursor,m.range.first))
   withStyle(SpanStyle(fontWeight=Medium,color=ink)){append(m.groupValues[1])}
   cursor=m.range.last+1
  }
  append(text.substring(cursor))
 }}
 Box(Modifier.fillMaxWidth().drawBehind{
  val x=9.5.dp.toPx();val y=6.dp.toPx()+10.sp.toPx()
  val r=if(live)4.dp.toPx() else 3.dp.toPx()
  if(!first)drawLine(line,Offset(x,0f),Offset(x,y-r*1.6f),1.25.dp.toPx())
  if(!last)drawLine(line,Offset(x,y+r*1.6f),Offset(x,size.height),1.25.dp.toPx())
  drawCircle(dot,r,Offset(x,y))
 }.padding(start=28.dp,top=6.dp,bottom=8.dp)){
  SelectionContainer{StreamText(body,live,Muted,14.sp,21.sp)}
 }
}

@Composable internal fun Journal(line:Line,showThoughts:Boolean){
 val groups=remember(line.thoughts,showThoughts){if(showThoughts)line.thoughts.groupBy{it.after} else emptyMap()}
 LazyColumn(Modifier.fillMaxWidth(),contentPadding=PaddingValues(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  for(i in -1..line.steps.size){
   groups[i]?.let{thoughts->item("thought:$i"){
    Column{
     Text(if(i<0)"Из истории · время не указано" else "Рассуждения",color=Sky,fontWeight=Medium,fontSize=13.sp)
     thoughts.forEachIndexed{idx,part->ThoughtNode(part.text,idx==0,idx==thoughts.lastIndex,false)}
    }
   }}
   if(i in line.steps.indices)item("step:$i"){ActionPanel(i,line.steps[i])}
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
