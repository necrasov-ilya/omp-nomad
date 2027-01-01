package dev.nksv.omp

import android.os.Build
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val LocalFrost=staticCompositionLocalOf<GraphicsLayer?>{null}

// Paint the status bar and cutout before safeDrawingPadding consumes them.
@Composable internal fun HeaderInset(){
 Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.safeDrawing).background(HeaderTone))
}

// Record only the wallpaper. Every pane samples the same blurred image, never text or another pane.
@Composable internal fun PageBackground(content:@Composable ()->Unit){
 val look=LocalLook.current
 val ground=Ground
 val frost=if(Build.VERSION.SDK_INT>=31&&!look.highContrast&&look.backdrop!=Backdrop.NONE&&
  look.finish==Finish.GLASS&&LocalView.current.isHardwareAccelerated){
  val radius=with(LocalDensity.current){when(look.glass){Glass.CLEAR->0.dp;Glass.GLOSSY->2.dp;Glass.FROSTED->16.dp}.toPx()}
  val image=rememberGraphicsLayer()
  val effect=remember(radius){if(radius>0f)BlurEffect(radius,radius,TileMode.Clamp) else null}
  SideEffect{if(image.renderEffect!==effect)image.renderEffect=effect}
  image
 }else null
 val touch=remember{mutableStateOf(Offset.Unspecified)}
 val responds=look.motion==Motion.FULL&&look.backdrop in listOf(Backdrop.STREAMS,Backdrop.ORBIT)
 Box(Modifier.fillMaxSize().background(ground).then(if(!responds)Modifier else Modifier.pointerInput(Unit){
  awaitPointerEventScope{while(true)touch.value=awaitPointerEvent(PointerEventPass.Initial).changes.first().position}
 })){
  if(look.backdrop!=Backdrop.NONE){
   val wallpaper=if(frost==null)Modifier else {
    val source=rememberGraphicsLayer()
    Modifier.drawWithContent{
     if(drawContext.canvas.nativeCanvas.isHardwareAccelerated){
      source.record{this@drawWithContent.drawContent()}
      drawLayer(source)
      frost.record{drawRect(ground);drawLayer(source)}
     }else drawContent()
    }
   }
   BackdropArt(look.backdrop,Blue,LocalPartner.current,ground.luminance()<.5f,
    look.strength.factor*(if(look.highContrast).55f else 1f),look.motion==Motion.FULL,
    Modifier.matchParentSize().graphicsLayer().then(wallpaper),touch)
  }
  HeaderInset()
  CompositionLocalProvider(LocalFrost provides frost,content=content)
 }
}

@Composable internal fun Modifier.pane(
 color:Color,radius:Int,solidInk:Boolean=false,sample:Finish?=null
):Modifier{
 val look=LocalLook.current
 val style=sample?:look.finish
 val curve=(radius*(sample?.corners?:look.corners).factor).dp
 val shape=RoundedCornerShape(curve)
 return when(style){
  Finish.SOLID->clip(shape).background(color)
  Finish.SOFT->{
   val dark=Ground.luminance()<.5f
   val face=if(solidInk||look.highContrast)color else Color.White.copy(if(dark).05f else .24f).compositeOver(color)
   val shade=Color.Black.copy(if(dark).28f else .1f).compositeOver(color)
   depth(curve,shade,2.dp).clip(shape).background(face)
  }
  Finish.GLASS->clip(shape).glass(color,curve,look,solidInk,sample!=null)
 }
}

// Reserve the relief inside the measured footprint, including in scrolling clips and dialogs.
// Both rectangles share the same capped radius and integer pixel offsets as the actual face.
private fun Modifier.depth(curve:Dp,shade:Color,bottom:Dp)=drawBehind{
 val dy=bottom.roundToPx().toFloat()
 val face=Size(size.width,size.height-dy)
 if(!face.isEmpty()){
  val at=Offset(0f,dy)
  drawRoundRect(shade,at,face,CornerRadius(minOf(curve.toPx(),face.minDimension*.5f)))
 }
}.padding(bottom=bottom)
