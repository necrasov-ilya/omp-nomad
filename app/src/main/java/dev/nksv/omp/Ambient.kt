package dev.nksv.omp

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

// Keep a single canvas across tab changes. The gesture area extends this
// canvas instead of adding a second band with a different scale or phase.
@Composable internal fun Ambient(modifier:Modifier,height:Dp,bars:WindowInsets=WindowInsets(0)){
 val look=LocalLook.current
 if(!look.ambientEnabled)return
 val dark=Ground.luminance()<.5f
 val accent=Sky
 val partner=Violet
 val clock=remember{mutableFloatStateOf(0f)}
 if(look.motion==Motion.FULL&&LocalWindowInfo.current.isWindowFocused)LaunchedEffect(Unit){
  var last=withInfiniteAnimationFrameNanos{it}
  while(true){
   delay(42)
   val next=withInfiniteAnimationFrameNanos{it}
   clock.floatValue=(clock.floatValue+min(next-last,100_000_000L)/30_000_000_000f)%1f
   last=next
  }
 }
 Spacer(modifier.graphicsLayer().drawWithCache{
  if(size.isEmpty())return@drawWithCache onDrawBehind{}
  val art=PixelTide(size,density,height.toPx(),accent,partner,dark,look)
  onDrawBehind{clipRect{art.draw(this,clock.floatValue)}}
 }.windowInsetsPadding(bars).height(height))
}

// The grid stays still. Two slow interference bands reveal different pixels
// without generating random noise or allocating a bitmap on each frame.
private class PixelTide(
 size:Size,density:Float,dock:Float,accent:Color,partner:Color,dark:Boolean,look:Look
){
 private val width=size.width
 private val height=size.height
 private val pitch=maxOf(3f*density,width/180f,height/42f)
 private val columns=ceil(width/pitch).toInt()
 private val rows=ceil(height/pitch).toInt()
 private val colors=when{
  look.highContrast||look.accent==Accent.MONO->listOf(accent,accent)
  look.graphiteAccent&&dark->listOf(Color(0xFFFFAC67),Color(0xFFFF548C),Color(0xFFAB86FF),
   Color(0xFF60BEFF),partner,Color(0xFFAC8AFF),accent,Color(0xFFFF9964))
  else->listOf(partner,accent,lerp(accent,partner,.5f),partner,accent)
 }
 private val intensity=when{look.highContrast->.24f;dark->1f;else->.62f}
 // Reserve the brightest part for the gap below the dock glyphs. In three-button
 // mode the system keys occupy the next row, so soften the light behind them.
 private val inset=(height-dock).coerceAtLeast(0f)
 private val keyLine=inset*.5f
 private val threeButtons=inset>=36f*density
 private val shader=LinearGradient(-width*.22f,0f,width*1.22f,0f,
  IntArray(colors.size){colors[it].toArgb()},null,Shader.TileMode.CLAMP)
 private val shift=Matrix()
 private val paint=Paint().apply{
  style=Paint.Style.STROKE
  strokeCap=Paint.Cap.SQUARE
  strokeWidth=(pitch*.57f).roundToInt().coerceAtLeast(1).toFloat()
  shader=this@PixelTide.shader
 }
 private val seed=Random(741)
 private val scatter=FloatArray(columns*rows){.32f+.68f*seed.nextFloat()}
 // Batch all points of the same opacity into one draw call.
 private val points=Array(12){FloatArray(columns*rows*2)}
 private val counts=IntArray(points.size)
 private val radiance=Array(4){i->
  val color=colors[(i+1)*colors.lastIndex/5]
  Brush.radialGradient(0f to color.copy(.3f),.42f to color.copy(.14f),1f to color.copy(0f),
   center=Offset.Zero,radius=width*.39f)
 }

 fun draw(scope:DrawScope,phase:Float)=with(scope){
  val t=phase*2f*PI.toFloat()
  val drift=sin(t)*.155f
  shift.setTranslate(width*drift,0f)
  shader.setLocalMatrix(shift)
  for(i in radiance.indices){
   val center=width*(.125f+i*.25f+drift)
   val reach=height*(.84f+.13f*cos(t+i*1.83f))
   withTransform({translate(center,height);scale(1f,reach/(width*.39f),Offset.Zero)}){
    drawCircle(radiance[i],width*.39f,Offset.Zero,alpha=intensity)
   }
  }
  counts.fill(0)
  for(column in 0 until columns){
   val x=(column+.5f)*pitch
   val u=x/width
   val a=sin(u*8.6f+t)
   val b=cos(u*12.7f-t*2f)
   val crest=height*(.24f+.13f*a+.08f*b)
   val foot=height*(.12f+.10f*cos(u*9.4f-t+.82f))
   val spread=height*(.175f+.052f*b)
   val mask=if(threeButtons).65f else .42f*(1f-abs(u-.5f)*4f).coerceAtLeast(0f)
   for(row in 0 until rows){
    val y=(row+.5f)*pitch
    val haze=(1f-abs(y-crest)/spread).coerceAtLeast(0f)
    val core=(1f-abs(y-foot)/(height*.18f)).coerceAtLeast(0f)
    val shine=.57f*haze*haze+.63f*core*core+.09f*(1f-y/height)
    val safe=if(keyLine==0f)1f else 1f-mask*(1f-abs(y-keyLine)/keyLine).coerceAtLeast(0f)
    val strength=shine*scatter[column*rows+row]*safe
    val bucket=(strength*16f).roundToInt().coerceAtMost(points.size)-1
    if(bucket<0)continue
    val data=points[bucket]
    data[counts[bucket]++]=x
    data[counts[bucket]++]=height-y
   }
  }
  val canvas=drawContext.canvas.nativeCanvas
  for(i in points.indices)if(counts[i]>0){
   paint.alpha=((i+1)*15*intensity).roundToInt()
   canvas.drawPoints(points[i],0,counts[i],paint)
  }
 }
}
