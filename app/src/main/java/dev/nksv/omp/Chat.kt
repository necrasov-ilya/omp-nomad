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
 val top=HeaderTone
 val start=HeaderHeight
 val radius=(29*look.corners.factor).dp
 // The wallpaper continues through the chat. Only the corners reveal the header behind it.
 val edge=Ink.copy(alpha=if(dark).075f else .09f)
 Spacer(Modifier.fillMaxSize().drawWithCache{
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
 })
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
   val parent=vm.activeProjectId
   if(vm.fromProject&&parent!=null)Round(R.drawable.ic_arrow_left,bi("Назад в проект","Back to project")){vm.openProject(parent,focusInput=false)}
   else Round(R.drawable.ic_panel_left,bi("Меню","Menu"),onTap=drawer)
   HeaderContext(vm,Modifier.weight(1f).enterTurn(turn))
   Row(Modifier.pane(Surface2,24),verticalAlignment=Alignment.CenterVertically){
    Round(R.drawable.ic_square_pen,bi("Новый чат","New chat"),Color.Transparent,Sky){vm.newChat()}
    Spacer(Modifier.size(1.dp,22.dp).background(LineColor))
    Box{
     Round(R.drawable.ic_ellipsis_vertical,bi("Действия чата","Chat actions"),Color.Transparent){vm.sheet=PocketSheet.Menu}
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
   if(header&&vm.project==null)Spacer(Modifier.height(HeaderGap))
   if(header)vm.project?.let{project->
    Row(Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable(onClick=touch{vm.openProject(project.id,focusInput=false)})
     .heightIn(min=48.dp).padding(start=14.dp,end=14.dp,top=4.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
     ProjectBadge(project,small=true)
     Text(project.name,color=Sky,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
     Glyph(R.drawable.ic_chevron_right,Muted,15)
    }
   }
   if(vm.filtering&&!expanded)Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
    Box(Modifier.weight(1f)){Field(vm.filter,bi("Найти сообщение","Find a message"),R.drawable.ic_search){vm.filter=it}}
    TextButton({vm.filtering=false;vm.filter=""}){Text(bi("Готово","Done"),color=Sky)}
   }
  }){compact->
   if(header&&!vm.setup.ready&&!vm.activeRemote){
    val s=vm.setup
    Row(Modifier.padding(horizontal=17.dp).fillMaxWidth().pane(Panel,18).clickable{vm.sheet=PocketSheet.Runtime}.heightIn(min=48.dp).padding(9.dp,8.dp),verticalAlignment=Alignment.CenterVertically){
     if(s.error.isNotEmpty())Glyph(R.drawable.ic_circle_alert,Alarm,17)
     else if(!s.active)Glyph(R.drawable.ic_hard_drive,Sky,17)
     else CircularProgressIndicator(modifier=Modifier.size(14.dp),strokeWidth=1.6.dp,color=Sky)
     Spacer(Modifier.width(9.dp))
     val caption=listOf(s.label.ifBlank{bi("Скачать среду OMP","Download OMP runtime")},s.transferLabel(compact=true))
      .filter{it.isNotBlank()}.joinToString(" · ")
     Text(caption,Modifier.weight(1f),color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     if(s.percent>0)Text(s.percent.toString()+" %",color=Sky,fontSize=13.sp)
     Glyph(R.drawable.ic_chevron_right,Quiet,15)
    }
   }
   val remote=vm.collab.current
   if(!searchOnly||expanded){
    if(remote!=null&&(!expanded||!remote.writable)){
     LaunchedEffect(remote.writable){if(!remote.writable)vm.draftExpanded=false}
     CollabBar(vm,remote)
    }
    if(!vm.activeRemote||remote?.writable==true)Composer(vm,dictate,compact=compact)
   }
  }
 }
}
@Composable fun Welcome(vm:Pocket){
 vm.collab.current?.let{session->
  Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
   Glyph(R.drawable.ic_monitor_smartphone,Sky,28)
   Message(session.chat.pretty,session.model.ifBlank{session.label},hero=true)
  }
  return
 }
 val connected=vm.accounts.isNotEmpty()
 val ready=connected&&vm.current?.source in vm.accounts
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
  horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  PocketEmblem()
  if(ready)Message(bi("Что соберём?","What shall we build?"),hero=true)
  else Message(bi("Что соберём?","What shall we build?"),hero=true){
   EmptyAction(if(connected)bi("Выбрать модель","Choose a model") else bi("Подключить провайдера","Connect provider")){
    if(connected)vm.pickModels() else vm.tab=Tabs.Providers
   }
   if(vm.project==null)EmptyAction(bi("Мои проекты","My projects")){vm.projectPage=null;vm.tab=Tabs.Projects}
  }
 }
}
// Only animate sections that arrive while this message is on screen.
// Scrolling back to an old message must render it immediately at full size.
@Composable private fun ReplyEntrance(appeared:Boolean,content:@Composable ()->Unit){
 val motion=LocalLook.current.motion
 if(!appeared||motion==Motion.OFF){content();return}
 val visible=remember{MutableTransitionState(false).apply{targetState=true}}
 val grow=if(motion==Motion.FULL)expandVertically(tween(190,easing=LinearOutSlowInEasing),
  expandFrom=Alignment.Top,initialHeight={minOf(it,it/2)}) else EnterTransition.None
 AnimatedVisibility(visible,enter=fadeIn(tween(160))+grow,exit=ExitTransition.None){content()}
}

@Composable private fun AwaitingReply(){
 val active=LocalLook.current.motion==Motion.FULL&&LocalFiguresVisible.current
 val phase=if(active)rememberInfiniteTransition(label="waiting").animateFloat(0f,1f,
  infiniteRepeatable(tween(1000,easing=LinearEasing)),label="dots") else null
 Row(Modifier.height(24.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
  repeat(3){i->
   Box(Modifier.graphicsLayer{
    val t=phase?.value
    val pulse=if(t==null)1f-i*.32f else .5f+.5f*cos((t-i*.15f)*2f*PI.toFloat())
    alpha=.32f+.68f*pulse
    if(t!=null)translationY=-2.dp.toPx()*pulse
   }){Dot(Sky,6)}
  }
 }
}

@Composable fun AgentMessage(vm:Pocket,row:Line,running:Boolean,onReadSteps:()->Unit){
 val ctx=LocalContext.current
 ReplyHaptics(vm,row,running)
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
  val chain=row.steps.isNotEmpty()||row.thoughts.any{it.narration||vm.showThinking}
  val started=remember(row.id){running}
  val awaitingSteps=remember(row.id){running&&!chain}
  val awaitingText=remember(row.id){running&&row.body.isBlank()}
  if(chain)ReplyEntrance(awaitingSteps){ThoughtChain(vm,row,running,onReadSteps)}
  if(row.body.isNotBlank())Markdown(row.body,running,row.interruptedTurn,awaitingText){vm.openFile(it)}
  if(running){
   val run=vm.activeRun
   if(run?.pending!=null&&run.deferred){
    TextButton(onClick=touch{run.deferred=false}){Text(bi("Ответить OMP","Reply to OMP"),color=Sky)}
   }else if(!chain&&row.body.isBlank()){
    AwaitingReply()
   }
  }else{
   if(row.note.isNotBlank())Group{
    val stopped=row.note=="Остановлено"||row.note=="Stopped"
    SelectionContainer{Text(if(stopped)bi("Остановлено","Stopped") else row.note,Modifier.padding(14.dp),color=if(stopped)Muted else Alarm,fontSize=14.sp,lineHeight=20.sp)}
   }
   ReplyEntrance(started){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
     if(row.body.isNotBlank()){
      Round(R.drawable.ic_copy,bi("Скопировать","Copy"),Color.Transparent,Muted,48,18){copy(ctx,row.body)}
      Round(R.drawable.ic_share_2,bi("Поделиться","Share"),Color.Transparent,Muted,48,18){vm.shareChat(ctx,listOf(row),single=true)}
     }
     if(row.steps.isNotEmpty())Round(R.drawable.ic_list_tree,bi("Журнал действий","Activity log"),Color.Transparent,Muted,48,19){vm.openJournal(row)}
     if(!vm.activeBusy&&!vm.activeRemote){
      Round(R.drawable.ic_rotate_ccw,bi("Создать ответ заново","Regenerate response"),Color.Transparent,Muted,44,17){vm.forkChat(vm.active,row,true)}
      Round(R.drawable.ic_git_branch,bi("Создать ветку отсюда","Branch from here"),Color.Transparent,Muted,44,17){vm.forkChat(vm.active,row)}
     }
     if(vm.showStats)Text(if(row.tokens>0)row.tokens.toString()+bi(" ток."," tokens") else row.model,Modifier.weight(1f),textAlign=TextAlign.End,color=Quiet,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
  }
 }
}
@Composable fun CodeBox(text:String,label:String,running:Boolean=false){
 val ctx=LocalContext.current
 Group{
  Row(Modifier.padding(start=14.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
   Text(label,Modifier.weight(1f),fontSize=12.sp,fontFamily=Mono,color=Sky,maxLines=1,overflow=TextOverflow.Ellipsis)
   Round(R.drawable.ic_copy,bi("Копировать код","Copy code"),Color.Transparent,Muted,48,17){copy(ctx,text)}
  }
  HorizontalDivider(color=LineColor)
  SelectionContainer{StreamText(remember(text){AnnotatedString(text)},running,Ink,13.sp,20.sp,Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),Mono)}
 }
}
@Composable internal fun Markdown(s:String,running:Boolean,interrupted:Boolean=false,fresh:Boolean=false,open:(String)->Unit){
 val parts=remember(s){replyBlocks(s)}
 val existing=remember{if(fresh)0 else parts.size}
 parts.forEachIndexed{i,part->
  // Preserve the object identity of completed blocks, including tables.
  val block=remember(part){part}
  CompositionLocalProvider(LocalNewInk provides (i>=existing)){
   ReplyPart(block,running&&i==parts.lastIndex,open,interrupted)
  }
 }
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
     Text(when{math->bi("Набираю формулу","Writing an equation");chart->bi("Строю график","Plotting chart");else->bi("Готовлю визуализацию","Preparing visualization")},Modifier.padding(start=9.dp),color=Muted,fontSize=14.sp)
    }
    part.closed&&figure!=null&&part.source.isNotBlank()->InteractiveFigure(part.source,figure)
    part.closed&&math&&part.source.isNotBlank()->MathBlock(part.source)
    data!=null->ChartView(data,part.source)
    part.closed&&open==null&&part.language.lowercase() in listOf("html","svg")&&part.source.isNotBlank()->WebFigure(part.source,part.language.equals("svg",true),true)
    else->CodeBox(part.source,part.language.ifBlank{bi("код","code")},live&&!part.closed)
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
 ActionBubble(bi("Действия чата","Chat actions"),end=true,close=close,visible=vm.sheet==PocketSheet.Menu){
  if(vm.busy)BubbleAction(R.drawable.ic_activity,bi("Активные задачи","Active tasks")){vm.sheet=PocketSheet.Runs}
  if(!chat.remote)BubbleAction(R.drawable.ic_folder_open,bi("Файлы проекта","Project files")){close();vm.panel=PocketPanel.Files}
  if(chat.lines.isNotEmpty()){
   BubbleAction(R.drawable.ic_search,bi("Найти в чате","Search chat")){close();vm.filtering=true}
   BubbleAction(R.drawable.ic_share_2,bi("Поделиться","Share")){close();vm.shareChat(ctx,chat.lines)}
   if(!chat.remote&&!vm.activeBusy&&!vm.importing)BubbleAction(R.drawable.ic_git_branch,bi("Новая ветка","New branch")){close();vm.forkChat(chat)}
  }
  if(vm.chats.any{it.id==chat.id}){
   Rule()
   ManageChat(vm,chat,close,rename={vm.sheet=PocketSheet.Rename})
  }
 }
}

@Composable internal fun ManageChat(vm:Pocket,chat:ThreadData,close:()->Unit,rename:()->Unit,extra:@Composable ()->Unit={}){
 BubbleAction(if(chat.pinned)R.drawable.ic_pin_off else R.drawable.ic_pin,if(chat.pinned)bi("Открепить","Unpin") else bi("Закрепить","Pin")){
  close()
  vm.chats.firstOrNull{it.id==chat.id}?.let{vm.replace(it.copy(pinned=!it.pinned))}
 }
 BubbleAction(R.drawable.ic_pencil,bi("Переименовать","Rename")){close();rename()}
 extra()
 if(chat.id !in vm.runs&&!vm.importing){
  BubbleAction(R.drawable.ic_trash_2,if(chat.remote)bi("Забыть сеанс","Forget session") else bi("Удалить чат","Delete chat"),Alarm){close();vm.pendingDelete=chat}
 }
}

@Composable fun Rename(vm:Pocket,chat:ThreadData=vm.active,close:()->Unit={vm.sheet=PocketSheet.None}){
 var s by remember(chat.id){mutableStateOf(chat.pretty)}
 Sheet(vm,bi("Название чата","Chat name"),close){
  Field(s,bi("Название","Name")){s=it.take(100)}
  Spacer(Modifier.height(16.dp))
  Primary(bi("Готово","Done"),s.isNotBlank()){
   vm.chats.firstOrNull{it.id==chat.id}?.let{vm.replace(it.copy(title=s.trim()))}
   close()
  }
 }
}
@Composable fun Steps(vm:Pocket){
 val r=vm.pickedLine?:return
 val latest=vm.active.lines.find{it.id==r.id}?:r
 Sheet(vm,bi("Журнал действий","Activity log")){Journal(latest,vm.showThinking,vm.journalStep)}
}

