package dev.nksv.omp

import android.webkit.WebView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable internal fun Figure(title:String,source:String,expandLabel:String,full:Boolean,expand:(Boolean)->Unit,
 inline:@Composable ()->Unit,viewer:@Composable ColumnScope.()->Unit){
 var code by remember(source){mutableStateOf(false)}
 Column(Modifier.fillMaxWidth().pane(Panel,18).then(if(full||code)Modifier.clearAndSetSemantics{} else Modifier)){
  Row(Modifier.fillMaxWidth().padding(start=14.dp,end=3.dp),verticalAlignment=Alignment.CenterVertically){
   Text(title,Modifier.weight(1f),color=Ink,fontWeight=Medium,fontSize=14.sp,lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
   Round(R.drawable.ic_code_xml,bi("Показать исходник","Show source"),Color.Transparent,Muted,48,17){code=true}
   Round(R.drawable.ic_expand,expandLabel,Color.Transparent,Muted,48,17){expand(true)}
  }
  inline()
 }
 if(full)ReaderWindow(title,{expand(false)},{
  Round(R.drawable.ic_code_xml,bi("Показать исходник","Show source")){code=true}
 },viewer)
 if(code)FigureSource(source){code=false}
}

@Composable private fun FigureSource(source:String,close:()->Unit){
 val ctx=LocalContext.current
 ReaderWindow(bi("Исходник","Source"),close,{
  if(source.length<=figureSourceLimit)Round(R.drawable.ic_copy,bi("Скопировать исходник","Copy source")){copy(ctx,source)}
 }){SourceText(source,true)}
}

@Composable internal fun InterruptedFigure(source:String){
 var show by remember(source){mutableStateOf(false)}
 Group{Item(R.drawable.ic_code_xml,bi("Исходник визуализации","Visualization source")){show=true}}
 if(show)FigureSource(source){show=false}
}

internal val LocalWebContentReady=compositionLocalOf{true}
internal val LocalFiguresVisible=compositionLocalOf{true}

// AndroidView normally receives MOVE in the final pass, after the drawer
// and LazyColumn may have intercepted it. Ask for the initial pass before
// the slop-crossing move. Never consume events here: WebView needs them.
private fun Modifier.figureGestures(session:FigureSession,full:Boolean)=pointerInput(session,full){
 awaitEachGesture{
  val down=awaitFirstDown(pass=PointerEventPass.Initial)
  val host=session.touchHost?:return@awaitEachGesture
  val slop=viewConfiguration.touchSlop
  var captured=false
  try{
   while(true){
    val changes=awaitPointerEvent(PointerEventPass.Initial).changes
    if(changes.none{it.pressed})break
    if(captured)continue
    if(!full&&changes.size==1){
     val delta=changes.first().position-down.position
     if(maxOf(abs(delta.x),abs(delta.y))<slop)continue
     // A vertical swipe on an inline card still scrolls the conversation.
     if(abs(delta.y)>abs(delta.x))break
    }
    host.requestDisallowInterceptTouchEvent(true)
    captured=true
   }
  }finally{
   if(captured)host.requestDisallowInterceptTouchEvent(false)
  }
 }
}

@Composable internal fun InteractiveFigure(source:String,kind:FigureKind){
 key(source,kind){
  val title=remember{figureTitle(source,kind)}
  var full by remember{mutableStateOf(false)}
  var visible by remember{mutableStateOf(false)}
  var seen by remember{mutableStateOf(false)}
  var height by remember{mutableIntStateOf(240)}
  val lifecycle=LocalLifecycleOwner.current.lifecycle
  var foreground by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
  var generation by remember{mutableIntStateOf(0)}
  val ready=LocalWebContentReady.current||full
  val installed=remember(ready){ready&&runCatching{WebView.getCurrentWebViewPackage()!=null}.getOrDefault(false)}
  val supported=remember(installed){installed&&runCatching{supportsFigures()}.getOrDefault(false)}
  val panel=Panel;val ink=Ink;val accent=Sky
  // Keep the effect and remember slots stable while the first layout and the
  // asynchronous parser transition the card from placeholder to a live WebView.
  val prepare=installed&&(seen||full)
  val pageState=produceState<FigurePage?>(null,prepare,panel,ink,accent){
   value=null
   if(prepare)value=withContext(Dispatchers.Default){
    figurePage(source,supported,ink.toArgb(),panel.toArgb(),accent.toArgb(),panel.luminance()<.5f,kind==FigureKind.Svg)
   }
  }
  val page=pageState.value
  val canMount=LocalFiguresVisible.current&&foreground&&(visible||full)
  // Release the WebView outside the viewport, but keep the result of this
  // document. Losing an error here toggles its height between 88 and 240 dp
  // at the keyboard edge, bringing the failed script back on screen in a loop.
  val session=remember(page){
   if(page is FigurePage.Document)FigureSession(page,supported){if(!full)height=it} else null
  }
  val current by rememberUpdatedState(session)
  DisposableEffect(lifecycle){
   val observer=LifecycleEventObserver{_,event->
    if(event==Lifecycle.Event.ON_PAUSE){
     // No frame is guaranteed before the app goes to the background.
     foreground=false;generation++;current?.close()
    }
    if(event==Lifecycle.Event.ON_RESUME)foreground=true
   }
   lifecycle.addObserver(observer)
   onDispose{lifecycle.removeObserver(observer)}
  }
  val problem=when{
   !ready->null
   !installed->bi("Установите Android System WebView.","Install Android System WebView.")
   page is FigurePage.Invalid->page.reason
   page==FigurePage.DrawOnStart->bi("Для запуска JavaScript обновите Android System WebView.","Update Android System WebView to run JavaScript.")
   else->session?.error
  }
  DisposableEffect(session,problem,canMount){onDispose{if(canMount)session?.close()}}
  @Composable fun display(modifier:Modifier){
   Box(modifier,contentAlignment=Alignment.Center){
    when{
     problem!=null->Text(problem,Modifier.padding(14.dp),fontSize=14.sp,color=Muted)
     canMount&&session!=null->key(session,generation){
      AndroidView(factory={session.mount(it)},modifier=Modifier.fillMaxSize().figureGestures(session,full),
       onRelease={it.removeAllViews()})
     }
     else->CircularProgressIndicator(Modifier.size(24.dp),color=Sky,strokeWidth=2.dp)
    }
   }
  }
  Figure(title,source,bi("Развернуть визуализацию","Expand visualization"),full,{full=it},inline={
   // A LazyColumn item can contain a whole answer. Skip invisible figures
   // inside long messages, keeping the last measured height for scrolling.
   BoxWithConstraints(Modifier.fillMaxWidth().onGloballyPositioned{
    visible=!it.boundsInWindow().isEmpty
    if(visible)seen=true
   }){
    val aspect=(page as? FigurePage.Document)?.aspect
    val space=when{
     problem!=null->Modifier.fillMaxWidth().heightIn(min=88.dp)
     aspect!=null->Modifier.fillMaxWidth().height((maxWidth/aspect).coerceIn(88.dp,960.dp))
     else->Modifier.fillMaxWidth().height(height.dp)
    }
    if(problem!=null||(!full&&canMount))display(space) else Spacer(space)
   }
   if(!supported&&session!=null&&problem==null)Text(bi("Для запуска JavaScript обновите Android System WebView.","Update Android System WebView to run JavaScript."),
    Modifier.padding(14.dp,8.dp),fontSize=13.sp,color=Muted)
  }){display(Modifier.fillMaxSize())}
 }
}
