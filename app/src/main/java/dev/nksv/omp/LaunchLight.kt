package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import kotlin.math.*

internal class LaunchState {
 val timeline=Animatable(0f)
 val seconds get()=timeline.value
 var pull by mutableFloatStateOf(0f)
}

@Composable internal fun LaunchButton(enabled:Boolean,state:LaunchState,onLaunch:()->Unit){
 val distance=with(LocalDensity.current){52.dp.toPx()}
 val pulse=rememberPulse()
 val motion=LocalLook.current.motion==Motion.FULL
 val drag=rememberDraggableState{delta->
  val old=state.pull
  state.pull=(old-delta/distance*(if(delta<0)1f-old*.3f else 1f)).coerceIn(0f,1f)
  if(old<.77f&&state.pull>=.77f)pulse(Pulse.Tick)
 }
 val lift by animateFloatAsState(state.pull,if(state.pull==0f&&motion)spring(.78f,540f) else snap(),label="release")
 val armed=state.pull>=.77f&&enabled
 Box(Modifier.fillMaxWidth().height(if(motion)110.dp else 62.dp),contentAlignment=Alignment.BottomCenter){
  if(armed){
   Box(Modifier.fillMaxWidth().height(80.dp).border(1.dp,Color.White.copy(.65f),CircleShape))
   Text(bi("Отпустите","Release"),Modifier.padding(bottom=11.dp),fontSize=13.sp,color=Color.White)
  }
  Row(Modifier.fillMaxWidth().height(48.dp).graphicsLayer{
    translationY=-distance*lift+5.dp.toPx()*(state.seconds/.15f).coerceIn(0f,1f)
   }.drawBehind{
    val power=lift*(1f-state.seconds/.15f).coerceAtLeast(0f)
    if(power>0f){
     val height=size.height*2
     val radius=size.width*.7f
     for(y in listOf(0f,size.height)){
      val edge=Offset(size.width/2,y)
      scale(1f,height/radius,edge){
       drawCircle(Brush.radialGradient(listOf(Color(0xFFFAEEFF).copy(.82f*power),Color(0xFF8A61FF).copy(.43f*power),Color.Transparent),edge,radius),radius,edge)
      }
     }
    }
   }.background(Color.White,CircleShape).draggable(drag,Orientation.Vertical,enabled=enabled&&motion,
    onDragStopped={if(state.pull>=.77f)onLaunch() else state.pull=0f})
   .clickable(enabled=enabled,onClick=onLaunch),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
   Glyph(R.drawable.ic_arrow_up,Color.Black,18)
   Spacer(Modifier.width(10.dp))
   Text(if(motion)bi("Проведите вверх","Swipe up") else bi("Начать","Start"),fontWeight=Medium,color=Color.Black)
  }
 }
}

@Composable internal fun LaunchLight(state:LaunchState){
 val hardware=LocalView.current.isHardwareAccelerated
 val shader=remember(hardware){
  if(hardware&&Build.VERSION.SDK_INT>=33)runCatching{LaunchShader()}.getOrNull() else null
 }
 val arrow=remember(shader){if(shader==null)softArrow() else null}
 val corner=if(Build.VERSION.SDK_INT>=31)
  LocalView.current.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() else null
 Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
  Canvas(Modifier.fillMaxSize(.5f).graphicsLayer{
   scaleX=2f;scaleY=2f;compositingStrategy=CompositingStrategy.Offscreen
  }){
   val radius=((corner?:64.dp.toPx())/2).coerceAtMost(size.width*.15f)
   val native=drawContext.canvas.nativeCanvas
   if(Build.VERSION.SDK_INT>=33&&shader!=null&&native.isHardwareAccelerated){
    shader.draw(native,size.width,size.height,state.seconds,state.pull,radius/size.width)
   }else if(arrow!=null)drawSoftLaunch(state.seconds,state.pull,radius,arrow)
  }
  LaunchTitle(state)
 }
}

@Composable private fun LaunchTitle(state:LaunchState){
 val seconds=state.seconds
 if(seconds !in .15f..2.15f)return
 val label=bi("Запускаю Bivak","Launching Bivak")
 val title=buildAnnotatedString{
  label.forEachIndexed{i,letter->
   val x=i.toFloat()/label.length
   val age=((seconds-.15f-.55f*x)/.15f).coerceIn(0f,1f)
   val wave=(1f-abs(x-(seconds-1.1f)*1.95f)*3.3f).coerceIn(0f,1f)
   val color=lerp(Color(0xFFAA7AFF),Color.White,age*(1f-wave))
   withStyle(SpanStyle(color=color.copy(alpha=(age*3).coerceAtMost(1f)))){append(letter)}
  }
 }
 Text(title,Modifier.graphicsLayer{
  translationY=-49.dp.toPx()
  alpha=((2.15f-seconds)/.20f).coerceIn(0f,1f)
 },fontSize=22.sp,fontWeight=Medium,maxLines=1)
}

// The pre-Android 13 path caches one blurred sprite. No bitmap work in the draw loop.
private fun softArrow():ImageBitmap{
 val bitmap=Bitmap.createBitmap(480,480,Bitmap.Config.ARGB_8888)
 val canvas=android.graphics.Canvas(bitmap)
 val path=android.graphics.Path().apply{
  moveTo(124f,242f);lineTo(240f,191f);lineTo(356f,242f)
  moveTo(240f,191f);lineTo(240f,286f)
 }
 val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
  style=Paint.Style.STROKE
  strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
 }
 for((radius,tint) in listOf(54f to 0xFF7144FF,21f to 0xFFB4B1FF,6f to 0xFFFFFFFF)){
  paint.maskFilter=BlurMaskFilter(radius,BlurMaskFilter.Blur.NORMAL)
  paint.strokeWidth=15f+radius*.57f
  paint.color=tint.toInt()
  canvas.drawPath(path,paint)
 }
 return bitmap.asImageBitmap()
}

private fun DrawScope.drawSoftLaunch(time:Float,pull:Float,radius:Float,arrow:ImageBitmap){
 val w=size.width;val h=size.height
 fun progress(start:Float,duration:Float)=((time-start)/duration).coerceIn(0f,1f)
 val wave=progress(.2f,.35f)
 val exit=progress(1.95f,.2f)
 if(time<2.15f){
  val bottom=Offset(w/2,h)
  scale(1f,(.3f+.08f*pull+.36f*wave)*h/w,bottom){
   val brush=Brush.radialGradient(listOf(Color(0xFFAF79FF),Color(0xFF3353F7),Color.Transparent),bottom,w)
   drawCircle(brush,w,bottom,alpha=(.48f+wave*.52f)*(1f-exit))
   val cyan=Offset(w*(.88f+sin(time*2f)*.1f),h)
   drawCircle(Brush.radialGradient(listOf(Color(0xFF00D6E4),Color.Transparent),cyan,w*.63f),w*.63f,cyan,alpha=.64f*(1f-exit))
  }
  if(time>.38f){
   val rise=1f-(1f-progress(.38f,.27f)).pow(2.4f)
   val settle=progress(.65f,1.25f)
   val p=Offset(w/2,h*(1.18f-(.49f+.083f*settle)*rise-.81f*exit*exit))
   val scale=w*.96f*(1f-.34f*settle)/arrow.width
   scale(scale,scale,p){drawImage(arrow,p-Offset(arrow.width/2f,arrow.height/2f),alpha=1f-exit)}
  }
 }else if(time>2.3f){
  val spread=progress(2.3f,.4f)
  val r=size.center.getDistance()*1.12f*(1f-(1f-spread).pow(2))
  val width=r+.12f*w
  val ink=Color(0xFF8B7CFF)
  drawCircle(Brush.radialGradient(0f to Color.Transparent, (r-.12f*w).coerceAtLeast(.001f)/width to Color.Transparent,
   r/width to ink.copy(.68f),1f to Color.Transparent,center=center,radius=width),width,center)
  val edge=progress(2.49f,.20f)*(1f-progress(2.78f,.22f))
  if(edge>0f)drawRoundRect(Brush.sweepGradient(listOf(ink,Color.Cyan,ink)),alpha=edge*.7f,cornerRadius=CornerRadius(radius),style=Stroke(w*.012f))
 }
}
