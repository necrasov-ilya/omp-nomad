package dev.nksv.omp

import android.webkit.WebView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val figureHeight=246.dp

@Composable internal fun InteractiveFigure(source:String){
 val panel=Panel;val ink=Ink;val accent=Sky
 // Never restore permission to run from saved chat state, or carry it to new markup.
 key(source,panel,ink,accent){
  val ctx=LocalContext.current
  var expanded by remember{mutableStateOf(false)}
  var code by remember{mutableStateOf(false)}
  var run by remember{mutableIntStateOf(0)}
  var visible by remember{mutableStateOf(false)}
  val lifecycle=LocalLifecycleOwner.current.lifecycle
  var foreground by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
  val showCode:()->Unit={run=0;code=true}
  val close:()->Unit={if(code)code=false else{expanded=false;if(!visible)run=0}}
  val showing=foreground&&!code&&(visible||expanded)
  val active=run>0
  val installed=remember{WebView.getCurrentWebViewPackage()!=null}
  val supported=installed&&remember{supportsFigures()}
  val page=if(showing&&installed)key(active){
   produceState<FigurePage?>(null){
    value=withContext(Dispatchers.Default){figurePage(source,active,ink.toArgb(),panel.toArgb(),accent.toArgb(),panel.luminance()<.5f)}
   }.value
  }else null
  val session=if(page is FigurePage.Document)remember(page,run){FigureSession(page,active)}else null
  val runningSession by rememberUpdatedState(if(active)session else null)
  DisposableEffect(lifecycle){
   val observer=LifecycleEventObserver{_,event->
    if(event==Lifecycle.Event.ON_PAUSE){
     // The next Compose frame might not arrive until the activity resumes.
     foreground=false;run=0;runningSession?.close()
    }
    if(event==Lifecycle.Event.ON_RESUME)foreground=true
   }
   lifecycle.addObserver(observer)
   onDispose{lifecycle.removeObserver(observer)}
  }
  val problem=when{
   !installed->"Установите Android System WebView."
   page is FigurePage.Invalid->page.reason
   else->session?.error
  }
  if(session!=null&&problem==null)DisposableEffect(session){onDispose{session.close()}}

  @Composable fun sourceButton(){
   Round(R.drawable.ic_code_xml,"Показать исходник",Color.Transparent,Muted,48,18,showCode)
  }
  @Composable fun ColumnScope.figure(){
   Box(Modifier.fillMaxWidth().then(if(expanded)Modifier.weight(1f) else Modifier.height(figureHeight)),contentAlignment=Alignment.Center){
    when{
     problem!=null->Message(if(active)"Виджет остановлен" else "Предпросмотр недоступен",problem)
     session!=null->key(session){
      AndroidView(factory={session.mount(it,expanded)},modifier=Modifier.fillMaxSize(),onRelease={it.removeAllViews()})
      if(!active&&!expanded)Box(Modifier.matchParentSize().clickable(role=Role.Button,onClickLabel="Развернуть предпросмотр",onClick=touch{expanded=true}))
     }
     page==FigurePage.DrawOnStart->Column(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
      Glyph(R.drawable.ic_activity,Sky,28)
      Text("Графика появится после запуска",Modifier.padding(top=10.dp),fontSize=14.sp,color=Muted,textAlign=TextAlign.Center)
     }
     else->CircularProgressIndicator(color=Sky)
    }
   }
   HorizontalDivider(color=LineColor)
   Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
    when{
     active->{
      TextButton(onClick=touch{run++},modifier=Modifier.weight(1f)){
       Glyph(R.drawable.ic_rotate_ccw,Sky,18);Spacer(Modifier.width(6.dp));Text("Заново",color=Sky)
      }
      TextButton(onClick=touch{run=0},modifier=Modifier.weight(1f)){
       Glyph(R.drawable.ic_circle_stop,Sky,18);Spacer(Modifier.width(6.dp));Text("Остановить",color=Sky)
      }
     }
     problem!=null->TextButton(onClick=touch(showCode),modifier=Modifier.fillMaxWidth()){Text("Открыть исходник",color=Sky)}
     !supported->Text("Для запуска обновите Android System WebView.",Modifier.padding(14.dp,8.dp),fontSize=14.sp,color=Muted)
     page!=null->TextButton(onClick=touch{run++},modifier=Modifier.fillMaxWidth()){
      Icon(Icons.Filled.PlayArrow,null,Modifier.size(20.dp),tint=Sky)
      Spacer(Modifier.width(6.dp));Text("Запустить JavaScript",color=Sky)
     }
    }
   }
  }
  Box(Modifier.onGloballyPositioned{
   visible=!it.boundsInWindow().isEmpty
   if(!visible&&!expanded)run=0
  }){
   Group{
    Row(Modifier.fillMaxWidth().padding(start=15.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
     Text("Интерактив",Modifier.weight(1f),fontSize=13.sp,fontWeight=Medium,color=Sky,maxLines=1,overflow=TextOverflow.Ellipsis)
     sourceButton()
     Round(R.drawable.ic_external_link,"Развернуть виджет",Color.Transparent,Muted,48,18){expanded=true}
    }
    if(!showing||expanded)Spacer(Modifier.height(figureHeight+49.dp))else figure()
   }
  }
  if(code||expanded)ReaderWindow(if(code)"Исходник" else "Интерактив",close,{
   if(!code)sourceButton()
   else if(source.isNotBlank()&&source.length<=figureSourceLimit)Round(R.drawable.ic_copy,"Скопировать исходник"){copy(ctx,source)}
  }){
   if(code)SourceText(source,true)else if(showing)figure()
  }
 }
}
