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
 val searchOnly=vm.filtering&&LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE
 if(vm.filtering)BackHandler{vm.filtering=false;vm.filter=""}
 ChatLayout(vm){
  if(!searchOnly)Row(Modifier.padding(17.dp,10.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Round(R.drawable.ic_panel_left,"Меню",onTap=drawer)
   RunningChats(vm,Modifier.weight(1f))
   Row(Modifier.pane(Surface2,24)){
    Round(R.drawable.ic_square_pen,"Новый чат",Color.Transparent,Ink,48,20){vm.newChat()}
    Round(R.drawable.ic_ellipsis_vertical,"Действия чата",Color.Transparent,Ink,48,21){vm.sheet=PocketSheet.Menu}
   }
  }
  if(!searchOnly)vm.project?.let{project->
   Row(Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable(onClick=touch{vm.projectPage=project.id;vm.tab=Tabs.Projects})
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
  Conversation(vm,Modifier.weight(1f)){compact->
   if(!searchOnly&&!vm.setup.ready){
    val s=vm.setup
    Row(Modifier.padding(horizontal=17.dp).fillMaxWidth().pane(Panel,18).clickable{vm.sheet=PocketSheet.Runtime}.padding(9.dp,8.dp),verticalAlignment=Alignment.CenterVertically){
     if(s.error.isNotEmpty())Glyph(R.drawable.ic_circle_alert,Alarm,17)
     else CircularProgressIndicator(modifier=Modifier.size(14.dp),strokeWidth=1.6.dp,color=Sky)
     Spacer(Modifier.width(9.dp))
     Text(s.label,Modifier.weight(1f),color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     if(s.percent>0)Text(s.percent.toString()+" %",color=Sky,fontSize=13.sp)
     Glyph(R.drawable.ic_chevron_right,Quiet,15)
    }
   }
   if(!searchOnly)Composer(vm,dictate,compact=compact)
  }
 }
}
@Composable fun Welcome(vm:Pocket){
 val chosen=remember(vm.chosen,vm.models,vm.accounts){vm.current?.takeIf{it.source in vm.accounts}}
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
     if(vm.accounts.isEmpty())vm.tab=Tabs.Providers else vm.pickModels()
    }
   }
  }else{
   Tag("Открыть файлы",icon=R.drawable.ic_folder){vm.panel=PocketPanel.Files}
  }
  if(vm.project==null)TextButton({vm.projectPage=null;vm.tab=Tabs.Projects},modifier=Modifier.padding(top=6.dp)){
   Text("Мои проекты",fontSize=15.sp,color=Sky)
  }
  Spacer(Modifier.height(46.dp))
 }
}
@Composable fun AgentMessage(vm:Pocket,row:Line,running:Boolean){
 val ctx=LocalContext.current
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
  if(row.steps.isNotEmpty()||row.thoughts.any{it.narration||vm.showThinking})ThoughtChain(vm,row,running)
  if(row.body.isNotBlank())Markdown(row.body,running){vm.openFile(it)}
  if(running){
   val run=vm.activeRun
   if(run?.pending!=null&&run.deferred){
    TextButton(onClick=touch{run.deferred=false}){Text("Ответить OMP",color=Sky)}
   }
  }else{
   if(row.note.isNotBlank())Group{SelectionContainer{Text(row.note,Modifier.padding(14.dp),color=if(row.note=="Остановлено")Muted else Alarm,fontSize=14.sp,lineHeight=20.sp)}}
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    if(row.body.isNotBlank()){
     Round(R.drawable.ic_copy,"Скопировать",Color.Transparent,Muted,48,18){copy(ctx,row.body)}
     Round(R.drawable.ic_share_2,"Поделиться",Color.Transparent,Muted,48,18){vm.shareChat(ctx,listOf(row),single=true)}
    }
    if(row.steps.isNotEmpty())Round(R.drawable.ic_list_tree,"Журнал действий",Color.Transparent,Muted,48,19){vm.openJournal(row)}
    Round(R.drawable.ic_rotate_ccw,"Вставить запрос в поле ввода",Color.Transparent,Muted,48,18){
     vm.insertRequest(row)
    }
    if(vm.showStats)Text(if(row.tokens>0)row.tokens.toString()+" ток." else row.model,Modifier.weight(1f),textAlign=TextAlign.End,color=Quiet,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   }
  }
 }
}
fun symbol(s:Step)=when(s.name){
 "todo"->R.drawable.ic_list_checks
 "web_search"->R.drawable.ic_globe
 "bash"->R.drawable.ic_square_terminal;"read"->R.drawable.ic_book_open;"edit","write"->R.drawable.ic_file_code_2;"glob","grep"->R.drawable.ic_search;else->R.drawable.ic_wrench
}
internal fun Step.searchLabel()=searchName(provider).let{if(it.isEmpty())"Поиск в интернете" else "Поиск · $it"}
fun summary(s:Step):String{
 if(s.name=="todo")return planAction(s.args)
 val type=when(s.name){"bash"->"Команда";"read"->"Чтение";"edit"->"Изменение";"write"->"Запись";"glob","grep"->"Поиск";"web_search"->s.searchLabel();else->s.name}
 val arg=runCatching{val o=JSONObject(s.args);listOf("path","file","command","pattern","query").firstNotNullOfOrNull{o.optString(it).ifBlank{null}}}.getOrDefault(s.args)
 return type+"  "+arg.orEmpty().take(120)
}
@Composable fun CodeBox(text:String,label:String,running:Boolean=false){
 val ctx=LocalContext.current
 Group{
  Row(Modifier.padding(start=14.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
   Text(label,Modifier.weight(1f),fontSize=12.sp,fontFamily=Mono,color=Sky,maxLines=1,overflow=TextOverflow.Ellipsis)
   Round(R.drawable.ic_copy,"Копировать код",Color.Transparent,Muted,48,17){copy(ctx,text)}
  }
  HorizontalDivider(color=LineColor)
  SelectionContainer{StreamText(remember(text){AnnotatedString(text)},running,Ink,13.sp,20.sp,Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),Mono)}
 }
}
@Composable internal fun Markdown(s:String,running:Boolean,open:(String)->Unit){
 val parts=remember(s){replyBlocks(s)}
 var web=0
 parts.forEachIndexed{i,part->
  val auto=if(part is ReplyBlock.Fence&&part.isWeb())web++<2 else false
  ReplyPart(part,running&&i==parts.lastIndex,auto,open)
 }
}

@Composable internal fun MarkdownDocument(text:String){
 val parts=remember(text){replyBlocks(text)}
 LazyColumn(Modifier.widthIn(max=920.dp).fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  items(parts.size){i->ReplyPart(parts[i],false,true,null)}
 }
}

private fun ReplyBlock.Fence.isWeb()=language.equals("html",true)||language.equals("svg",true)

@Composable private fun ReplyPart(part:ReplyBlock,live:Boolean,auto:Boolean,open:((String)->Unit)?){
 when(part){
  is ReplyBlock.Fence->{
   val interactive=open!=null&&part.language.equals("interactive",true)
   val math=part.language.equals("math",true)||part.language.equals("latex",true)
   val chart=part.language.equals("chart",true)
   val data=if(chart&&part.closed)remember(part.source){readChart(part.source)} else null
   when{
    live&&!part.closed&&(interactive||math||chart||part.isWeb())->Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
     Glyph(R.drawable.ic_activity,Sky,18)
     Text(when{math->"Набираю формулу";chart->"Строю график";else->"Готовлю предпросмотр"},Modifier.padding(start=9.dp),color=Muted,fontSize=14.sp)
    }
    part.closed&&interactive&&part.source.isNotBlank()->InteractiveFigure(part.source)
    part.closed&&math&&part.source.isNotBlank()->MathBlock(part.source)
    data!=null->ChartView(data)
    part.closed&&part.isWeb()&&part.source.isNotBlank()->WebFigure(part.source,part.language.equals("svg",true),auto)
    else->CodeBox(part.source,part.language.ifBlank{"код"},live&&!part.closed)
   }
  }
  is ReplyBlock.Table->InlineTable(part.rows)
  is ReplyBlock.FileLink->if(open!=null)Group{
   Item(fileIcon(part.path.substringAfterLast('.',"")),part.title,part.path.takeUnless{it==part.title}.orEmpty()){open(part.path)}
  }else Text("${part.title} (${part.path})",color=Ink)
  is ReplyBlock.Prose->MathProse(part.text,live)
 }
}


@Composable fun ChatMenu(vm:Pocket){
 val ctx=LocalContext.current
 val a=vm.active
 Sheet(vm,a.pretty){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Item(R.drawable.ic_folder_open,"Файлы проекта"){vm.panel=PocketPanel.Files;vm.sheet=PocketSheet.None}
   if(a.lines.isNotEmpty()){
    Rule()
    Item(R.drawable.ic_share_2,"Поделиться",arrow=false){vm.sheet=PocketSheet.None;vm.shareChat(ctx,a.lines)}
    Item(if(a.pinned)R.drawable.ic_pin_off else R.drawable.ic_pin,if(a.pinned)"Открепить" else "Закрепить",arrow=false){vm.replace(a.copy(pinned=!a.pinned));vm.sheet=PocketSheet.None}
    Item(R.drawable.ic_pencil,"Переименовать",arrow=false){vm.sheet=PocketSheet.Rename}
    Item(R.drawable.ic_search,"Найти в чате",arrow=false){vm.filtering=true;vm.sheet=PocketSheet.None}
   }
   if(a.projectId!=null)Item(R.drawable.ic_message_square,"Чат вне проекта",arrow=false){vm.newChat(null)}
   Item(R.drawable.ic_folder,"Проекты"){vm.projectPage=a.projectId;vm.tab=Tabs.Projects;vm.sheet=PocketSheet.None}
   Item(R.drawable.ic_zap,"Команды и Magic Words"){vm.sheet=PocketSheet.Shortcuts}
   SearchItem(vm)
   Item(R.drawable.ic_shield_check,"Доступ к командам",extra=if(vm.editing)vm.approval.label else "Чтение"){vm.sheet=PocketSheet.Access}
   Item(R.drawable.ic_brain,"Рассуждения",toggle=vm.showThinking){vm.toggle("thinking",!vm.showThinking)}
   Item(R.drawable.ic_layers,"Провайдеры"){vm.tab=Tabs.Providers;vm.sheet=PocketSheet.None}
   Item(R.drawable.ic_settings,"Настройки"){vm.tab=Tabs.Settings;vm.sheet=PocketSheet.None}
   if(!vm.activeBusy&&!vm.importing&&vm.chats.any{it.id==a.id}){
    Rule()
    Item(R.drawable.ic_trash_2,"Удалить чат",tint=Alarm,arrow=false){vm.pendingDelete=a;vm.sheet=PocketSheet.None}
   }
  }
 }
}
@Composable fun Rename(vm:Pocket){
 var s by remember{mutableStateOf(vm.active.pretty)}
 Sheet(vm,"Название чата"){
  Field(s,"Название"){s=it.take(100)}
  Spacer(Modifier.height(16.dp))
  Primary("Готово",s.isNotBlank()){vm.replace(vm.active.copy(title=s.trim()));vm.sheet=PocketSheet.None}
 }
}
@Composable fun Steps(vm:Pocket){
 val r=vm.pickedLine?:return
 val latest=vm.active.lines.find{it.id==r.id}?:r
 Sheet(vm,"Журнал действий"){Journal(latest,vm.showThinking,vm.journalStep)}
}

