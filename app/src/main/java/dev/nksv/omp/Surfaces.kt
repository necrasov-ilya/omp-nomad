package dev.nksv.omp

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal val LocalFrost=staticCompositionLocalOf<GraphicsLayer?>{null}

// Record only the wallpaper. Every pane samples the same blurred image, never text or another pane.
@Composable internal fun PageBackground(content:@Composable ()->Unit){
 val look=LocalLook.current
 val ground=Ground
 val frost=if(Build.VERSION.SDK_INT>=31&&!look.highContrast&&look.backdrop!=Backdrop.NONE&&
  look.finish==Finish.GLASS&&look.glass!=Glass.CLEAR&&LocalView.current.isHardwareAccelerated){
  val radius=with(LocalDensity.current){(if(look.glass==Glass.FROSTED)19.dp else 6.dp).toPx()}
  val image=rememberGraphicsLayer()
  val effect=remember(radius){BlurEffect(radius,radius,TileMode.Clamp)}
  SideEffect{image.renderEffect=effect}
  image
 }else null
 Box(Modifier.fillMaxSize().background(ground)){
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
    Modifier.matchParentSize().then(wallpaper))
  }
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
   depth(curve,shade,0.dp,2.dp).clip(shape).background(face)
  }
  Finish.BRUTAL->{
   val shade=if(Ground.luminance()<.5f&&!solidInk)Blue else Ink
   depth(curve,shade,3.dp,3.dp).clip(shape).background(color)
  }
  Finish.PAPER,Finish.LINEN,Finish.TERRAZZO,Finish.PRISM->
   clip(shape).background(color).materialCoat(style,if(solidInk).42f else 1f)
  Finish.SIGNAL->{
   val mark=if(solidInk)OnBlue else Blue
   clip(shape).background(color).drawBehind{
    if(sample!=null||size.width>80.dp.toPx()){
     val u=1.dp.toPx()
     val inset=maxOf(6*u,minOf(curve.toPx(),size.minDimension*.5f)*.75f)
     for(i in 0..2){
      val x=inset+(2-i)*3*u
      drawRect(mark,Offset(if(layoutDirection==LayoutDirection.Rtl)x else size.width-x-1.5f*u,3*u),
       Size(1.5f*u,3*u),.8f-.18f*i)
     }
    }
   }
  }
  Finish.GLASS->clip(shape).glass(color,look,solidInk,sample!=null)
 }
}

// Reserve the relief inside the measured footprint, including in scrolling clips and dialogs.
// Both rectangles share the same capped radius and integer pixel offsets as the actual face.
private fun Modifier.depth(curve:Dp,shade:Color,end:Dp,bottom:Dp)=drawBehind{
 val dx=end.roundToPx().toFloat()
 val dy=bottom.roundToPx().toFloat()
 val face=Size(size.width-dx,size.height-dy)
 if(!face.isEmpty()){
  val at=Offset(if(layoutDirection==LayoutDirection.Rtl)0f else dx,dy)
  drawRoundRect(shade,at,face,CornerRadius(minOf(curve.toPx(),face.minDimension*.5f)))
 }
}.padding(end=end,bottom=bottom)

@Composable private fun Modifier.glass(color:Color,look:Look,solidInk:Boolean,sample:Boolean):Modifier{
 val dark=Ground.luminance()<.5f
 val image=if(sample||solidInk)null else LocalFrost.current
 val pane=if(image==null)this else {
  var origin by remember{mutableStateOf(Offset.Zero)}
  onGloballyPositioned{origin=it.positionInRoot()}.drawBehind{
   if(drawContext.canvas.nativeCanvas.isHardwareAccelerated)translate(-origin.x,-origin.y){drawLayer(image)}
  }
 }
 // The frost tint also differentiates matt glass on software canvases, API 29–30 and plain walls.
 val tint=when{
  solidInk->color
  look.glass==Glass.FROSTED->Color.White.copy(if(dark).05f else .29f).compositeOver(color).copy(alpha=if(look.highContrast)1f else .9f)
  look.highContrast->color
  look.glass==Glass.CLEAR->color.copy(alpha=.54f)
  else->color.copy(alpha=.72f)
 }
 val base=pane.background(tint)
 if(look.glass!=Glass.GLOSSY)return base
 return base.drawWithCache{
  val height=minOf(size.height,92.dp.toPx())
  val glint=Path().apply{
   moveTo(0f,0f);lineTo(size.width*.88f,0f)
   quadraticBezierTo(size.width*.6f,height*.36f,0f,height*.54f);close()
  }
  val alpha=if(dark||solidInk).05f else .21f
  onDrawBehind{drawPath(glint,Color.White,alpha)}
 }
}
