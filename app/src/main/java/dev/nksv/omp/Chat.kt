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


@Composable private fun searchOnly(vm:Pocket)=
 vm.filtering&&LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE

@Composable private fun hideHeader(vm:Pocket)=vm.draftExpanded||searchOnly(vm)||
 (LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE&&WindowInsets.isImeVisible)

@Composable internal fun ChatBackground(vm:Pocket){
 if(hideHeader(vm)||LocalLook.current.theme==ThemeMode.OLED)return
 val dark=Ground.luminance()<.5f
 val look=LocalLook.current
 val top=Ground
 val surface=when{
  look.theme==ThemeMode.SAVER||look.highContrast->Ground
  dark->lerp(Ground,Panel,.86f)
  else->Panel
 }
 val start=HeaderHeight
 val radius=(29*look.corners.factor).dp
 val shape=RoundedCornerShape(topStart=radius,topEnd=radius)
 // The wallpaper continues through the chat. Only the corners reveal the header behind it.
 val wallpaper=look.backdrop!=Backdrop.NONE
 val edge=Ink.copy(alpha=if(dark).075f else .09f)
 Box(Modifier.fillMaxSize().drawWithCache{
  val y=start.toPx().coerceAtMost(size.height)
  val r=min(radius.toPx(),size.width/2f)
  val outline=Path().apply{
   moveTo(0f,y+r)
   if(r>0f)arcTo(Rect(0f,y,2*r,y+2*r),180f,90f,false)
   lineTo(size.width-r,y)
   if(r>0f)arcTo(Rect(size.width-2*r,y,size.width,y+2*r),270f,90f,false)
  }
  val cap=Path().apply{addPath(outline);lineTo(size.width,0f);lineTo(0f,0f);close()}
  onDrawBehind{
   drawPath(cap,top)
   drawPath(outline,edge,style=Stroke(1.dp.toPx()))
  }
 }){
  if(!wallpaper)Box(Modifier.matchParentSize().padding(top=start).background(surface,shape))
 }
}

@Composable fun Chat(vm:Pocket,drawer:()->Unit,dictate:()->Unit){
 val turn=rememberNewTurn(vm)
 val searchOnly=searchOnly(vm)
 val header=!hideHeader(vm)
 val expanded=vm.draftExpanded
 val floating=header&&LocalLook.current.theme==ThemeMode.OLED
 val radius=(29*LocalLook.current.corners.factor).dp
 if(vm.filtering)BackHandler{vm.filtering=false;vm.filter=""}
 @Composable fun actions(){
  HeaderRow(if(floating)Modifier else Modifier.background(HeaderTone)){
   val parent=vm.active.projectId
   if(vm.fromProject&&parent!=null)Round(R.drawable.ic_arrow_left,"Назад в проект"){vm.openProject(parent,focusInput=false)}
   else Round(R.drawable.ic_panel_left,"Меню",onTap=drawer)
   RunningChats(vm,Modifier.weight(1f).enterTurn(turn))
   Row(Modifier.pane(Surface2,24),verticalAlignment=Alignment.CenterVertically){
    Round(R.drawable.ic_square_pen,"Новый чат",Color.Transparent){vm.newChat()}
    Spacer(Modifier.size(1.dp,22.dp).background(LineColor))
    Box{
     Round(R.drawable.ic_ellipsis_vertical,"Действия чата",Color.Transparent){vm.sheet=PocketSheet.Menu}
     ChatMenu(vm)
    }
   }
  }
 }
 ChatLayout(vm){
  // The rounded canvas starts at the edge of the toolbar, not below the gap.
  // On OLED the whole toolbar floats over the scrolling page.
  if(header&&!floating)actions()
  val canvas=if(header&&!floating)Modifier.clip(RoundedCornerShape(topStart=radius,topEnd=radius)) else Modifier
  Conversation(vm,Modifier.weight(1f).then(canvas),turn,topBar={
   if(floating)actions()
   if(header)Spacer(Modifier.height(HeaderGap))
   if(header)vm.project?.let{project->
    Row(Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable(onClick=touch{vm.openProject(project.id,focusInput=false)})
     .heightIn(min=48.dp).padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
     ProjectBadge(project,small=true)
     Text(project.name,color=Sky,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
     Glyph(R.drawable.ic_chevron_right,Muted,15)
    }
   }
   if(vm.filtering&&!expanded)Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
    Box(Modifier.weight(1f)){Field(vm.filter,"Найти сообщение",R.drawable.ic_search){vm.filter=it}}
    TextButton({vm.filtering=false;vm.filter=""}){Text("Готово",color=Sky)}
   }
  }){compact->
   if(header&&!vm.setup.ready){
    val s=vm.setup
    Row(Modifier.padding(horizontal=17.dp).fillMaxWidth().pane(Panel,18).clickable{vm.sheet=PocketSheet.Runtime}.heightIn(min=48.dp).padding(9.dp,8.dp),verticalAlignment=Alignment.CenterVertically){
     if(s.error.isNotEmpty())Glyph(R.drawable.ic_circle_alert,Alarm,17)
     else CircularProgressIndicator(modifier=Modifier.size(14.dp),strokeWidth=1.6.dp,color=Sky)
     Spacer(Modifier.width(9.dp))
     Text(s.label,Modifier.weight(1f),color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     if(s.percent>0)Text(s.percent.toString()+" %",color=Sky,fontSize=13.sp)
     Glyph(R.drawable.ic_chevron_right,Quiet,15)
    }
   }
   if(!searchOnly||expanded)Composer(vm,dictate,compact=compact)
  }
 }
}
@Composable fun Welcome(vm:Pocket){
 val connected=vm.accounts.isNotEmpty()
 val ready=connected&&vm.current?.source in vm.accounts
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
  horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  if(ready)Message("Что соберём?",hero=true)
  else Message("Что соберём?",hero=true){
   EmptyAction(if(connected)"Выбрать модель" else "Подключить провайдера"){
    if(connected)vm.pickModels() else vm.tab=Tabs.Providers
   }
   if(vm.project==null)EmptyAction("Мои проекты"){vm.projectPage=null;vm.tab=Tabs.Projects}
  }
 }
}
@Composable fun AgentMessage(vm:Pocket,row:Line,running:Boolean,onReadSteps:()->Unit){
 val ctx=LocalContext.current
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
  val chain=row.steps.isNotEmpty()||row.thoughts.any{it.narration||vm.showThinking}
  if(chain)ThoughtChain(vm,row,running,onReadSteps)
  if(row.body.isNotBlank())Markdown(row.body,running,row.interruptedTurn){vm.openFile(it)}
  if(running){
   val run=vm.activeRun
   if(run?.pending!=null&&run.deferred){
    TextButton(onClick=touch{run.deferred=false}){Text("Ответить OMP",color=Sky)}
   }else if(!chain&&row.body.isBlank()){
    Row(Modifier.height(24.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
     Dot(Sky,6)
     Dot(Sky.copy(alpha=.65f),6)
     Dot(Sky.copy(alpha=.35f),6)
    }
   }
  }else{
   if(row.note.isNotBlank())Group{SelectionContainer{Text(row.note,Modifier.padding(14.dp),color=if(row.note=="Остановлено")Muted else Alarm,fontSize=14.sp,lineHeight=20.sp)}}
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    if(row.body.isNotBlank()){
     Round(R.drawable.ic_copy,"Скопировать",Color.Transparent,Muted,48,18){copy(ctx,row.body)}
     Round(R.drawable.ic_share_2,"Поделиться",Color.Transparent,Muted,48,18){vm.shareChat(ctx,listOf(row),single=true)}
    }
    if(row.steps.isNotEmpty())Round(R.drawable.ic_list_tree,"Журнал действий",Color.Transparent,Muted,48,19){vm.openJournal(row)}
    if(!vm.activeBusy){
     Round(R.drawable.ic_rotate_ccw,"Создать ответ заново",Color.Transparent,Muted,44,17){vm.forkChat(vm.active,row,true)}
     Round(R.drawable.ic_git_branch,"Создать ветку отсюда",Color.Transparent,Muted,44,17){vm.forkChat(vm.active,row)}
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
@Composable internal fun Markdown(s:String,running:Boolean,interrupted:Boolean=false,open:(String)->Unit){
 val parts=remember(s){replyBlocks(s)}
 parts.forEachIndexed{i,part->ReplyPart(part,running&&i==parts.lastIndex,open,interrupted)}
}

@Composable internal fun MarkdownDocument(text:String){
 val parts=remember(text){replyBlocks(text)}
 LazyColumn(Modifier.widthIn(max=920.dp).fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  items(parts.size){i->ReplyPart(parts[i],false,null)}
 }
}

@Composable private fun ReplyPart(part:ReplyBlock,live:Boolean,open:((String)->Unit)?,interrupted:Boolean=false){
 when(part){
  is ReplyBlock.Fence->{
   val figure=part.figureKind(inChat=open!=null)
   val math=part.language.equals("math",true)||part.language.equals("latex",true)
   val chart=part.language.equals("chart",true)
   // A restored checkpoint can end halfway through a document or at the very
   // widget that caused the process to exit. Never replay that code on startup.
   if(interrupted&&(figure!=null||chart)){
    InterruptedFigure(part.source)
    return
   }
   val data=if(chart&&part.closed)remember(part.source){readChart(part.source)} else null
   when{
    live&&!part.closed&&(figure!=null||math||chart)->Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
     Glyph(R.drawable.ic_activity,Sky,18)
     Text(when{math->"Набираю формулу";chart->"Строю график";else->"Готовлю визуализацию"},Modifier.padding(start=9.dp),color=Muted,fontSize=14.sp)
    }
    part.closed&&figure!=null&&part.source.isNotBlank()->InteractiveFigure(part.source,figure)
    part.closed&&math&&part.source.isNotBlank()->MathBlock(part.source)
    data!=null->ChartView(data,part.source)
    part.closed&&open==null&&part.language.lowercase() in listOf("html","svg")&&part.source.isNotBlank()->WebFigure(part.source,part.language.equals("svg",true),true)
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


@Composable private fun ChatMenu(vm:Pocket){
 val ctx=LocalContext.current
 val chat=vm.active
 val close={vm.sheet=PocketSheet.None}
 ActionBubble("Действия чата",end=true,close=close,visible=vm.sheet==PocketSheet.Menu){
  BubbleAction(R.drawable.ic_folder_open,"Файлы проекта"){close();vm.panel=PocketPanel.Files}
  if(chat.lines.isNotEmpty()){
   BubbleAction(R.drawable.ic_search,"Найти в чате"){close();vm.filtering=true}
   BubbleAction(R.drawable.ic_share_2,"Поделиться"){close();vm.shareChat(ctx,chat.lines)}
   if(!vm.activeBusy&&!vm.importing)BubbleAction(R.drawable.ic_git_branch,"Новая ветка"){close();vm.forkChat(chat)}
  }
  if(vm.chats.any{it.id==chat.id}){
   Rule()
   ManageChat(vm,chat,close,rename={vm.sheet=PocketSheet.Rename})
  }
 }
}

@Composable internal fun ManageChat(vm:Pocket,chat:ThreadData,close:()->Unit,rename:()->Unit,extra:@Composable ()->Unit={}){
 BubbleAction(if(chat.pinned)R.drawable.ic_pin_off else R.drawable.ic_pin,if(chat.pinned)"Открепить" else "Закрепить"){
  close()
  vm.chats.firstOrNull{it.id==chat.id}?.let{vm.replace(it.copy(pinned=!it.pinned))}
 }
 BubbleAction(R.drawable.ic_pencil,"Переименовать"){close();rename()}
 extra()
 if(chat.id !in vm.runs&&!vm.importing){
  BubbleAction(R.drawable.ic_trash_2,"Удалить чат",Alarm){close();vm.pendingDelete=chat}
 }
}

@Composable fun Rename(vm:Pocket,chat:ThreadData=vm.active,close:()->Unit={vm.sheet=PocketSheet.None}){
 var s by remember(chat.id){mutableStateOf(chat.pretty)}
 Sheet(vm,"Название чата",close){
  Field(s,"Название"){s=it.take(100)}
  Spacer(Modifier.height(16.dp))
  Primary("Готово",s.isNotBlank()){
   vm.chats.firstOrNull{it.id==chat.id}?.let{vm.replace(it.copy(title=s.trim()))}
   close()
  }
 }
}
@Composable fun Steps(vm:Pocket){
 val r=vm.pickedLine?:return
 val latest=vm.active.lines.find{it.id==r.id}?:r
 Sheet(vm,"Журнал действий"){Journal(latest,vm.showThinking,vm.journalStep)}
}

