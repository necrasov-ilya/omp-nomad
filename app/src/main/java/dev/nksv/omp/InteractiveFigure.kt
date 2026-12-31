package dev.nksv.omp

import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun FigureCard(title:String,icon:Int,open:()->Unit,
 openLabel:String="Открыть визуализацию",source:(()->Unit)?=null,detail:@Composable ()->Unit){
 Row(Modifier.fillMaxWidth().pane(Panel,18),verticalAlignment=Alignment.CenterVertically){
  Row(Modifier.weight(1f).clickable(role=Role.Button,onClickLabel=openLabel,onClick=touch(open))
   .heightIn(min=62.dp).padding(start=12.dp,end=if(source==null)12.dp else 0.dp,top=9.dp,bottom=9.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
   Box(Modifier.size(32.dp).background(Sky.copy(alpha=.11f),CircleShape),contentAlignment=Alignment.Center){
    Glyph(icon,Sky,17)
   }
   Column(Modifier.weight(1f)){
    Text(title,color=Ink,fontWeight=Medium,fontSize=14.sp,lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
    detail()
   }
   Text("Открыть",Modifier.semantics{contentDescription=openLabel}.background(Surface2,CircleShape).padding(10.dp,6.dp),color=Sky,
    fontSize=13.sp,lineHeight=17.sp,fontWeight=Medium,maxLines=1)
  }
  if(source!=null)Round(R.drawable.ic_code_xml,"Показать исходник",Color.Transparent,Muted,48,17,source)
 }
}

private enum class FigureScreen{Card,Viewer,Code}

@Composable internal fun InteractiveFigure(source:String,kind:FigureKind){
 // Permission to execute is local to this exact card and is never saved in history.
 key(source,kind){
  val ctx=LocalContext.current
  val title=remember{figureTitle(source,kind)}
  var screen by remember{mutableStateOf(FigureScreen.Card)}
  val showCode:()->Unit={screen=FigureScreen.Code}
  val code=screen==FigureScreen.Code
  FigureCard(title,if(kind==FigureKind.Svg)R.drawable.ic_image else R.drawable.ic_panels_top_left,
   open={screen=FigureScreen.Viewer},source=showCode){
   Text(if(kind==FigureKind.Svg)"SVG · JavaScript" else "HTML · JavaScript",color=Muted,
    fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
  }
  if(screen!=FigureScreen.Card)ReaderWindow(if(code)"Исходник" else title,{screen=FigureScreen.Card},{
   if(!code)Round(R.drawable.ic_code_xml,"Показать исходник",onTap=showCode)
   else if(source.length<=figureSourceLimit)Round(R.drawable.ic_copy,"Скопировать исходник"){copy(ctx,source)}
  }){
   if(code)SourceText(source,true) else FigureViewer(source,kind)
  }
 }
}

@Composable private fun ColumnScope.FigureViewer(source:String,kind:FigureKind){
 val panel=Panel;val ink=Ink;val accent=Sky
 val installed=remember{WebView.getCurrentWebViewPackage()!=null}
 val supported=remember{installed&&runCatching{supportsFigures()}.getOrDefault(false)}
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 var foreground by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
 var run by remember{mutableIntStateOf(1)}
 val page=if(installed&&foreground&&run>0)key(panel,ink,accent){
  produceState<FigurePage?>(null){
   value=withContext(Dispatchers.Default){
    figurePage(source,supported,ink.toArgb(),panel.toArgb(),accent.toArgb(),panel.luminance()<.5f,kind==FigureKind.Svg)
   }
  }.value
 }else null
 val session=if(page is FigurePage.Document)remember(page,run){FigureSession(page,supported)}else null
 val current by rememberUpdatedState(session)
 DisposableEffect(lifecycle){
  val observer=LifecycleEventObserver{_,event->
   if(event==Lifecycle.Event.ON_PAUSE){
    // No frame is guaranteed before the app goes to the background.
    foreground=false;run=0;current?.close()
   }
   if(event==Lifecycle.Event.ON_RESUME)foreground=true
  }
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer)}
 }
 val problem=when{
  !installed->"Установите Android System WebView."
  page is FigurePage.Invalid->page.reason
  page==FigurePage.DrawOnStart->"Для запуска JavaScript обновите Android System WebView."
  else->session?.error
 }
 if(session!=null&&problem==null)DisposableEffect(session){onDispose{session.close()}}
 Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
  when{
   problem!=null->Column(Modifier.verticalScroll(rememberScrollState())){
    Message("Не удалось открыть визуализацию",problem)
   }
   run==0->TextButton(onClick=touch{run=1}){Text("Запустить заново",color=Sky)}
   session!=null->key(session){
    AndroidView(factory={session.mount(it)},modifier=Modifier.fillMaxSize(),onRelease={it.removeAllViews()})
   }
   else->CircularProgressIndicator(color=Sky)
  }
 }
 if(session!=null&&supported){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
   TextButton(onClick=touch{run++}){
    Glyph(R.drawable.ic_rotate_ccw,Sky,17);Spacer(Modifier.width(6.dp));Text("Заново",color=Sky)
   }
   if(problem==null)TextButton(onClick=touch{run=0}){
    Glyph(R.drawable.ic_circle_stop,Sky,17);Spacer(Modifier.width(6.dp));Text("Остановить",color=Sky)
   }
  }
 }else if(session!=null)Text("Для запуска JavaScript обновите Android System WebView.",
  Modifier.padding(14.dp,8.dp),fontSize=13.sp,color=Muted)
}
