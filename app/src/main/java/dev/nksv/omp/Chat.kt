@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.math.*

@Composable fun Chat(vm:Pocket,drawer:()->Unit,dictate:()->Unit){
 fun models(){if(vm.accounts.isEmpty())vm.tab=1 else vm.pickModels()}
 if(vm.filtering)BackHandler{vm.filtering=false;vm.filter=""}
 Column(Modifier.fillMaxSize()){
  Row(Modifier.padding(17.dp,10.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Round(R.drawable.ic_align_left,"Меню",onTap=drawer)
   Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
    Row(Modifier.clip(CircleShape).clickable(onClick=touch{models()}).padding(8.dp,6.dp),verticalAlignment=Alignment.CenterVertically){
     val m=vm.current
     Column(Modifier.weight(1f,false),horizontalAlignment=Alignment.CenterHorizontally){
      Text(if(m==null)"Выбрать модель" else shortModel(m.name),maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,fontSize=15.sp,fontWeight=Medium)
      if(m!=null)Text(vendor(m.source).name+if(vm.effort!="inherit")"  ·  "+levels[vm.effort] else "",color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     }
     Spacer(Modifier.width(4.dp));Glyph(R.drawable.ic_chevron_down,Muted,15)
    }
   }
   Row(Modifier.pane(Surface2,24)){
    Round(R.drawable.ic_square_pen,"Новый чат",Color.Transparent,Ink,46,20){vm.newChat()}
    Round(R.drawable.ic_ellipsis_vertical,"Действия чата",Color.Transparent,Ink,46,21){vm.sheet="menu"}
   }
  }
  vm.project?.let{project->
   Row(Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable(onClick=touch{vm.projectPage=project.id;vm.tab=3})
    .padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
    Glyph(R.drawable.ic_folder,Sky,16)
    Text(project.name,color=Sky,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
    Glyph(R.drawable.ic_chevron_right,Muted,15)
   }
  }
  if(vm.filtering)Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.weight(1f)){Field(vm.filter,"Найти сообщение",R.drawable.ic_search){vm.filter=it}}
   TextButton({vm.filtering=false;vm.filter=""}){Text("Готово",color=Sky)}
  }
  Box(Modifier.weight(1f)){
   if(vm.active.lines.isEmpty()) Welcome(vm) else key(vm.active.id){
    val rows=if(vm.filter.isBlank())vm.active.lines else vm.active.lines.filter{it.body.contains(vm.filter,true)}
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    val canScroll by remember{derivedStateOf{list.canScrollForward}}
    val dragging by remember{derivedStateOf{list.isScrollInProgress}}
    LaunchedEffect(list){
     snapshotFlow{list.canScrollForward to list.isScrollInProgress}.collect{(down,moving)->
      if(!down)follow=true else if(moving)follow=false
     }
    }
    LaunchedEffect(vm.goBottom,vm.filter){follow=vm.filter.isBlank();if(follow)list.scrollToItem(rows.size)else list.scrollToItem(0)}
    LaunchedEffect(rows.lastOrNull(),vm.replyId){
     if(follow&&!dragging&&vm.filter.isEmpty()&&rows.isNotEmpty())list.scrollToItem(rows.size)
    }
    LazyColumn(Modifier.fillMaxSize(),list,contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(19.dp+RowGap)){
     items(rows,key={it.id}){r->
      if(r.who=="user")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
       Box(Modifier.fillMaxWidth(.87f),contentAlignment=Alignment.CenterEnd){
        SelectionContainer{Text(r.body,Modifier.pane(Bubble,22).padding(horizontal=16.dp,vertical=12.dp+RowGap),color=Ink,fontSize=16.sp,lineHeight=23.sp)}
       }
      }else AgentMessage(vm,r,r.id==vm.active.lines.lastOrNull()?.id&&vm.busy)
     }
     if(rows.isEmpty())item{Message("Нет совпадений","Попробуйте другое слово")}
     item{Spacer(Modifier.height(2.dp))}
    }
    if(canScroll)Box(Modifier.align(Alignment.BottomCenter).padding(5.dp)){
     Round(R.drawable.ic_arrow_down,"В конец",Surface2,Ink,42,19){scope.launch{list.animateScrollToItem(rows.size);follow=true}}
    }
   }
  }
  if(!vm.setup.ready){
   val s=vm.setup
   Row(Modifier.padding(horizontal=17.dp).fillMaxWidth().clip(rounded(18)).clickable{vm.sheet="runtime"}.padding(9.dp,8.dp),verticalAlignment=Alignment.CenterVertically){
    if(s.error.isNotEmpty())Glyph(R.drawable.ic_circle_alert,Alarm,17)
    else CircularProgressIndicator(modifier=Modifier.size(14.dp),strokeWidth=1.6.dp,color=Sky)
    Spacer(Modifier.width(9.dp))
    Text(s.label,Modifier.weight(1f),color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    if(s.percent>0)Text(s.percent.toString()+" %",color=Sky,fontSize=13.sp)
    Glyph(R.drawable.ic_chevron_right,Quiet,15)
   }
  }
  Composer(vm,dictate)
 }
}
@Composable fun Welcome(vm:Pocket){
 val chosen=vm.current
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  Wordmark(Modifier.width(125.dp))
  Spacer(Modifier.height(28.dp))
  Text("Что соберём?",fontSize=28.sp,color=Ink,fontWeight=Medium,letterSpacing=(-.8).sp,textAlign=TextAlign.Center)
  Spacer(Modifier.height(10.dp))
  Text(when{vm.accounts.isEmpty()->"Подключи модель, чтобы начать диалог.";chosen==null->"Выбери модель для первого сообщения.";else->"Опиши задачу или добавь файлы проекта."},
    textAlign=TextAlign.Center,color=Muted,fontSize=15.sp,lineHeight=21.sp)
  Spacer(Modifier.height(26.dp))
  if(chosen==null||vm.accounts.isEmpty()){
   Box(Modifier.widthIn(max=300.dp)){
    Primary(if(vm.accounts.isEmpty())"Подключить провайдера" else "Выбрать модель",icon=if(vm.accounts.isEmpty())R.drawable.ic_layers else R.drawable.ic_zap){
     if(vm.accounts.isEmpty())vm.tab=1 else vm.pickModels()
    }
   }
  }else{
   Tag("Открыть файлы",icon=R.drawable.ic_folder){vm.panel="files"}
  }
  if(vm.project==null)TextButton({vm.projectPage=null;vm.tab=3},modifier=Modifier.padding(top=6.dp)){
   Text("Мои проекты",fontSize=15.sp,color=Sky)
  }
  Spacer(Modifier.height(46.dp))
 }
}
@Composable fun Composer(vm:Pocket,dictate:()->Unit){
 val keyboard=LocalSoftwareKeyboardController.current
 val focus=LocalFocusManager.current
 Column(Modifier.fillMaxWidth().padding(16.dp,4.dp)){
  if(vm.attachments.isNotEmpty())Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   vm.attachments.forEach{a->Tag(a.name.take(28),false,R.drawable.ic_x){vm.attachments=vm.attachments-a}}
  }
  if(vm.editing&&vm.approval==Approval.Full)Text("Полный доступ",color=Alarm,fontWeight=Medium,fontSize=12.sp,
   modifier=Modifier.align(Alignment.CenterHorizontally).clickable{vm.sheet="access"}.padding(8.dp))
  Row(Modifier.fillMaxWidth().pane(Surface2,28).padding(horizontal=4.dp,vertical=4.dp+RowGap/2),verticalAlignment=Alignment.Bottom){
   Round(R.drawable.ic_plus,"Добавить",Color.Transparent,Ink,46,25){vm.sheet="add"}
   if(vm.search.service!=SearchService.Off){
    val active=vm.search.resolve(vm.current)!=null
    Round(if(active)R.drawable.ic_globe else R.drawable.ic_cloud_off,"Поиск в интернете: ${vm.search.summary(vm.current)}",
     Color.Transparent,if(active)Blue else Muted,44,21){keyboard?.hide();focus.clearFocus();vm.sheet="search"}
   }
   BasicTextField(vm.draft,{vm.updateDraft(it)},Modifier.weight(1f).padding(vertical=11.dp,horizontal=3.dp),
    maxLines=6,textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=16.sp,lineHeight=23.sp),cursorBrush=SolidColor(Sky),
    decorationBox={inner->Box(Modifier.heightIn(min=24.dp),contentAlignment=Alignment.CenterStart){
     if(vm.draft.isEmpty())Text(if(vm.busy)"Следующее сообщение" else if(vm.attachments.isEmpty())"Задача для OMP" else "Что сделать с файлами?",color=Muted,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     inner()
    }})
   Box(Modifier.size(46.dp),contentAlignment=Alignment.Center){
    when{
     vm.busy->Round(R.drawable.ic_square,"Остановить",Ink,Ground,40,17){vm.stop()}
     vm.importing->CircularProgressIndicator(modifier=Modifier.size(20.dp),strokeWidth=2.dp,color=Sky)
     vm.draft.isNotBlank()||vm.attachments.isNotEmpty()->Round(R.drawable.ic_arrow_up,"Отправить",Blue,OnBlue,41,23){keyboard?.hide();focus.clearFocus();vm.send()}
     else->Round(R.drawable.ic_mic,"Диктовать",Color.Transparent,Ink,46,23,dictate)
    }
   }
  }
 }
}
@Composable fun AgentMessage(vm:Pocket,row:Line,running:Boolean){
 val ctx=LocalContext.current
 var expanded by remember{mutableStateOf(vm.showSteps)}
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
  if(vm.showThinking&&row.thinking.isNotBlank()){
   var visible by remember(row.id){mutableStateOf(running)}
   Column(Modifier.fillMaxWidth().pane(Panel,18)){
    Row(Modifier.fillMaxWidth().clickable(onClick=touch{visible=!visible}).padding(14.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
     Glyph(R.drawable.ic_brain,Sky,18)
     Text("Рассуждения",Modifier.weight(1f),fontSize=14.sp,color=Ink,fontWeight=Medium)
     Glyph(R.drawable.ic_chevron_down,Muted,17,mod=Modifier.rotate(if(visible)180f else 0f))
    }
    if(visible)SelectionContainer{Text(row.thinking,Modifier.padding(start=14.dp,end=14.dp,bottom=14.dp),fontSize=14.sp,lineHeight=21.sp,color=Muted)}
   }
  }
  if(row.steps.isNotEmpty()){
   val n=row.steps.size
   Row(Modifier.clip(rounded(9)).clickable{expanded=!expanded}.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
    val onlySearch=row.steps.singleOrNull()?.takeIf{it.name=="web_search"}
    val label=if(onlySearch!=null)onlySearch.searchLabel() else "$n "+when{n%100 in 11..14->"действий";n%10==1->"действие";n%10 in 2..4->"действия";else->"действий"}
    if(onlySearch!=null){Glyph(R.drawable.ic_globe,if(onlySearch.phase=="error")Alarm else Muted,16);Spacer(Modifier.width(6.dp))}
    Text(label+if(row.took>=1000)" за "+(row.took/1000).toString()+" с" else "",fontSize=14.sp,color=Muted)
    Glyph(R.drawable.ic_chevron_down,Muted,17,mod=Modifier.rotate(if(expanded)180f else 0f))
   }
   if(expanded||running)for(step in if(expanded)row.steps else row.steps.takeLast(1)){
    Row(Modifier.fillMaxWidth().clip(rounded(10)).clickable{vm.pickedLine=row;vm.sheet="steps"}.padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically){
     val status=when{
      step.phase=="error"->Alarm
      !LocalLook.current.colorSteps->Muted
      step.phase=="done"->Mint
      else->Sky
     }
     Glyph(symbol(step),status,17);Spacer(Modifier.width(10.dp))
     Text(summary(step),Modifier.weight(1f),color=Muted,fontSize=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
     Glyph(R.drawable.ic_chevron_right,Quiet,15)
    }
   }
  }
  if(row.body.isNotBlank())Markdown(row.body)
  if(running)Row(verticalAlignment=Alignment.CenterVertically){
   CircularProgressIndicator(modifier=Modifier.size(14.dp),color=Sky,strokeWidth=1.7.dp);Spacer(Modifier.width(9.dp));Text(vm.busyLabel,fontSize=14.sp,color=Muted)
  }
  if(row.note.isNotBlank())Group{SelectionContainer{Text(row.note,Modifier.padding(14.dp),color=if(row.note=="Остановлено")Muted else Alarm,fontSize=14.sp,lineHeight=20.sp)}}
  if(!running){
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    if(row.body.isNotBlank()){
     Round(R.drawable.ic_copy,"Скопировать",Color.Transparent,Muted,39,18){copy(ctx,row.body)}
     Round(R.drawable.ic_share_2,"Поделиться",Color.Transparent,Muted,39,18){share(ctx,row.body)}
    }
    if(row.steps.isNotEmpty())Round(R.drawable.ic_list_tree,"Журнал действий",Color.Transparent,Muted,39,19){vm.pickedLine=row;vm.sheet="steps"}
    Round(R.drawable.ic_rotate_ccw,"Вставить запрос в поле ввода",Color.Transparent,Muted,39,18){
     vm.active.lines.takeWhile{it.id!=row.id}.lastOrNull{it.who=="user"}?.let{vm.updateDraft(it.body.substringBefore("\n⌁ "))}
    }
    if(vm.showStats)Text(if(row.tokens>0)row.tokens.toString()+" ток." else row.model,Modifier.weight(1f),textAlign=TextAlign.End,color=Quiet,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   }
  }
 }
}
fun symbol(s:Step)=when(s.name){
 "web_search"->R.drawable.ic_globe
 "bash"->R.drawable.ic_square_terminal;"read"->R.drawable.ic_book_open;"edit","write"->R.drawable.ic_file_code_2;"glob","grep"->R.drawable.ic_search;else->R.drawable.ic_wrench
}
private fun Step.searchLabel()=searchName(provider).let{if(it.isEmpty())"Поиск в интернете" else "Поиск · $it"}
fun summary(s:Step):String{
 val type=when(s.name){"bash"->"Команда";"read"->"Чтение";"edit"->"Изменение";"write"->"Запись";"glob","grep"->"Поиск";"web_search"->s.searchLabel();else->s.name}
 val arg=runCatching{val o=JSONObject(s.args);listOf("path","file","command","pattern","query").firstNotNullOfOrNull{o.optString(it).ifBlank{null}}}.getOrDefault(s.args)
 return type+"  "+arg.orEmpty().take(120)
}
@Composable fun CodeBox(text:String,label:String){
 val ctx=LocalContext.current
 Group{
  Row(Modifier.padding(start=14.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
   Text(label,Modifier.weight(1f),fontSize=12.sp,fontFamily=Mono,color=Sky,maxLines=1,overflow=TextOverflow.Ellipsis)
   Round(R.drawable.ic_copy,"Копировать код",Color.Transparent,Muted,40,17){copy(ctx,text)}
  }
  HorizontalDivider(color=LineColor)
  SelectionContainer{Text(text,Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),fontFamily=Mono,fontSize=13.sp,lineHeight=20.sp,color=Ink)}
 }
}
@Composable fun Markdown(s:String){
 val fence=96.toChar().toString().repeat(3)
 val parts=remember(s){s.split(fence)}
 parts.forEachIndexed{i,p->
  if(i%2==1)CodeBox(p.substringAfter("\n",p).trimEnd(),p.substringBefore("\n","код").take(22))
  else if(p.isNotBlank()){
   val accent=Sky;val surface=Panel
   val txt=remember(p,accent,surface){buildAnnotatedString{
    p.trim().lines().forEachIndexed{idx,l->
     if(idx>0)append("\n")
     val head=l.startsWith("#")
     if(head)pushStyle(SpanStyle(fontWeight=Bold,fontSize=19.sp))
     val line=if(head)l.trimStart('#',' ') else if(l.startsWith("- "))"• "+l.drop(2) else l
     var k=0
     for(m in Regex("\\*\\*[^*\\n]+\\*\\*|\\x60[^\\x60\\n]+\\x60").findAll(line)){
      append(line.substring(k,m.range.first))
      val b=m.value.startsWith("*");val d=if(b)2 else 1
      withStyle(if(b)SpanStyle(fontWeight=Bold) else SpanStyle(fontFamily=Mono,color=accent,background=surface,fontSize=14.sp)){append(m.value.drop(d).dropLast(d))}
      k=m.range.last+1
     }
     append(line.drop(k))
     if(head)pop()
    }
   }}
   SelectionContainer{Text(txt,fontSize=16.sp,lineHeight=24.sp,color=Ink)}
  }
 }
}


@Composable fun ChatMenu(vm:Pocket){
 val ctx=LocalContext.current
 val a=vm.active
 Sheet(vm,a.pretty){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Item(R.drawable.ic_square_pen,"Новый чат",arrow=false){vm.newChat()}
   if(a.lines.isNotEmpty()){
    Rule()
    Item(R.drawable.ic_share_2,"Поделиться",arrow=false){vm.sheet="";share(ctx,a.lines.joinToString("\n\n"){(if(it.who=="user")"Вы" else "OMP")+"\n"+it.body}.take(140000))}
    Item(if(a.pinned)R.drawable.ic_pin_off else R.drawable.ic_pin,if(a.pinned)"Открепить" else "Закрепить",arrow=false){vm.replace(a.copy(pinned=!a.pinned));vm.sheet=""}
    Item(R.drawable.ic_pencil,"Переименовать",arrow=false){vm.sheet="rename"}
    Item(R.drawable.ic_search,"Найти в чате",arrow=false){vm.filtering=true;vm.sheet=""}
   }
   if(a.projectId!=null)Item(R.drawable.ic_message_square,"Чат вне проекта",arrow=false){vm.newChat(null)}
   Item(R.drawable.ic_folder,"Проекты"){vm.projectPage=a.projectId;vm.tab=3;vm.sheet=""}
   Item(R.drawable.ic_folder_open,"Файлы проекта"){vm.panel="files";vm.sheet=""}
   Item(R.drawable.ic_zap,"Команды и Magic Words"){vm.sheet="shortcuts"}
   SearchItem(vm)
   Item(R.drawable.ic_shield_check,"Доступ к командам",extra=if(vm.editing)vm.approval.label else "Чтение"){vm.sheet="access"}
   Item(R.drawable.ic_brain,"Рассуждения",toggle=vm.showThinking){vm.toggle("thinking",!vm.showThinking)}
   Item(R.drawable.ic_layers,"Провайдеры"){vm.tab=1;vm.sheet=""}
   Item(R.drawable.ic_settings,"Настройки"){vm.panel="settings";vm.sheet=""}
   if(!vm.busy&&vm.chats.any{it.id==a.id}){
    Rule()
    Item(R.drawable.ic_trash_2,"Удалить чат",tint=Alarm,arrow=false){vm.pendingDelete=a;vm.sheet=""}
   }
  }
 }
}
@Composable fun Rename(vm:Pocket){
 var s by remember{mutableStateOf(vm.active.pretty)}
 Sheet(vm,"Название чата"){
  Field(s,"Название"){s=it.take(100)}
  Spacer(Modifier.height(16.dp))
  Primary("Готово",s.isNotBlank()){vm.replace(vm.active.copy(title=s.trim()));vm.sheet=""}
 }
}
@Composable fun Steps(vm:Pocket){
 val r=vm.pickedLine?:return
 val latest=vm.active.lines.find{it.id==r.id}?:r
 Sheet(vm,"Журнал действий"){
  LazyColumn(Modifier.fillMaxWidth().heightIn(max=(LocalConfiguration.current.screenHeightDp*.72).dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
   itemsIndexed(latest.steps){i,s->
    Row(verticalAlignment=Alignment.CenterVertically){
     val label=if(s.name=="web_search")s.searchLabel() else s.name
     Glyph(symbol(s),Muted,18);Spacer(Modifier.width(10.dp));Text("${i+1}  $label",fontFamily=Mono,fontSize=15.sp,color=Ink,modifier=Modifier.weight(1f))
     val (txt,color)=when(s.phase){"run"->"В работе" to Sky;"done"->"Готово" to Mint;"error"->"Ошибка" to Alarm;else->"Прервано" to Quiet}
     Text(txt,color=color,fontSize=12.sp)
    }
    Spacer(Modifier.height(8.dp))
    if(s.name=="web_search"){
     val query=remember(s.args){runCatching{JSONObject(s.args).getString("query")}.getOrDefault(s.args)}
     SelectionContainer{Text(query,color=Ink,fontSize=16.sp,fontWeight=Medium)}
     if(s.output.isNotBlank())SearchResults(s.output)
    }else{
     CodeBox(s.args,"Входные данные")
     if(s.output.isNotBlank()){Spacer(Modifier.height(6.dp));CodeBox(s.output,"Результат")}
    }
   }
  }
 }
}

