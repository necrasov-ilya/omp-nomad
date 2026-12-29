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
import androidx.compose.ui.unit.dp

private val LocalFrost=staticCompositionLocalOf<GraphicsLayer?>{null}

// Record only the wallpaper. Every pane samples the same blurred image, never text or another pane.
@Composable internal fun PageBackground(content:@Composable ()->Unit){
 val look=LocalLook.current
 val ground=Ground
 val frost=if(Build.VERSION.SDK_INT>=31&&look.backdrop!=Backdrop.NONE&&look.finish==Finish.GLASS&&look.glass!=Glass.CLEAR){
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
    look.strength.factor*(if(look.contrast).55f else 1f),look.motion==Motion.FULL,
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
 val curve=radius*(sample?.corners?:look.corners).factor
 val shape=RoundedCornerShape(curve.dp)
 val dark=Ground.luminance()<.5f
 val flat=clip(shape)
 return when(style){
  Finish.SOLID->flat.background(color)
  Finish.SOFT->shadow(7.dp,shape,clip=false).clip(shape).background(color).drawBehind{
   if(!solidInk){
    val lift=if(dark).055f else .24f
    drawRect(Color.White,alpha=lift)
    drawLine(Color.White.copy(if(dark).17f else .85f),Offset(0f,.65.dp.toPx()),Offset(size.width,.65.dp.toPx()),1.3.dp.toPx())
   }
  }
  Finish.BRUTAL->{
   val shadow=if(dark)Blue else Ink
   drawBehind{
    val d=3.dp.toPx()
    drawRoundRect(shadow,Offset(d,d),size,CornerRadius(curve.dp.toPx()))
   }.clip(shape).background(color)
  }
  Finish.PAPER->flat.background(color).background(fibres)
  Finish.SIGNAL->{
   val mark=if(solidInk)OnBlue else Blue
   flat.background(color).drawBehind{
    if(sample!=null||size.width>80.dp.toPx()){
     val u=1.dp.toPx()
     for(i in 0..2)drawRect(mark,Offset(size.width-(14-3*i)*u,4*u),Size(1.5f*u,3*u),.8f-.18f*i)
    }
   }
  }
  Finish.GLASS->{
   val image=if(sample!=null||solidInk)null else LocalFrost.current
   val alpha=when{
    solidInk||look.contrast->1f
    look.glass==Glass.CLEAR->.44f
    look.glass==Glass.FROSTED->.83f
    else->.63f
   }
   val pane=if(image==null)flat else {
    var origin by remember{mutableStateOf(Offset.Zero)}
    flat.onGloballyPositioned{origin=it.positionInRoot()}.drawBehind{
     if(drawContext.canvas.nativeCanvas.isHardwareAccelerated)translate(-origin.x,-origin.y){drawLayer(image)}
    }
   }
   val shine=look.glass==Glass.GLOSSY
   val base=pane.background(color.copy(alpha=alpha))
   if(!shine)base else base.drawWithCache{
    val glint=Path().apply{
     moveTo(0f,0f);lineTo(size.width*.84f,0f)
     quadraticBezierTo(size.width*.6f,size.height*.36f,0f,size.height*.54f);close()
    }
    onDrawBehind{
     drawPath(glint,Color.White,if(dark).046f else .16f)
     drawLine(Color.White.copy(if(dark).26f else .7f),Offset(0f,.5.dp.toPx()),Offset(size.width*.69f,.5.dp.toPx()),1.dp.toPx())
    }
   }
  }
 }
}
