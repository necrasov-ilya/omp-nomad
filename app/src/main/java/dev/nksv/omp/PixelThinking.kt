package dev.nksv.omp

import androidx.compose.animation.core.*
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

/** A turn's two phases share one clock. Sample by time so a dropped frame
 * never queues steps and a tool update doesn't reset the light on the title. */
internal object ThinkingPixels {
 private val distances=FloatArray(49){hypot((it%7-3).toFloat(),(it/7-3).toFloat())}
 private val paths=arrayOf(2 to 0,6 to 5,0 to 1,4 to 6,5 to 0,0 to 4,1 to 6,6 to 2).map{(x,y)->
  // From each edge, approach the middle axis, then turn once.
  val horizontal=x==0||x==6
  val edge=if(horizontal)x else y
  val offset=(if(horizontal)y else x)-3
  IntArray(4+abs(offset)){step->
   val a=edge+(3-edge).sign*min(step,3)
   val b=3+offset.sign*(abs(offset)-(step-3).coerceAtLeast(0))
   if(horizontal)7*b+a else 7*a+b
  }
 }

 private fun ring(d:Float,r:Float):Float{
  val delta=(d-r)/.79f
  return if(abs(delta)>2.5f)0f else 1.23f*(1f-.119f*r)*exp(-delta*delta)
 }

 fun sample(ms:Long,tools:Float,cells:FloatArray){
  // Let the next centre light up while the four outer corners cool.
  val radius=4.6f*(ms%1330L)/1330f
  for(i in cells.indices){
   val d=distances[i]
   val value=if(tools==1f)0f else max(ring(d,radius),ring(d,if(d<2f)radius-4.6f else radius+4.6f))
   cells[i]=value.coerceAtMost(1f)*(1f-tools)
  }
  if(tools==0f)return
  // Reconstruct just the short visible tails, including packets already in
  // flight at t=0. No jobs per pixel, mutable paths or trail buffers.
  val current=ms/660L
  for(k in 0..6){
   val path=paths[Math.floorMod(current-k,paths.size.toLong()).toInt()]
   val age=(ms%660L).toInt()+660*k
   val arrival=age-path.lastIndex*440
   if(arrival>1800)continue
   for(i in 0..min(path.lastIndex,age/440)){
    val trail=(age-(i+1)*440).coerceAtLeast(0)
    val heat=if(i==path.lastIndex)exp(-max(0,arrival-200)/420f) else exp(-trail/420f)
    val index=path[i]
    cells[index]=max(cells[index],heat*tools)
   }
   if(arrival>=0){
    val flash=tools*exp(-max(0,arrival-200)/260f)
    for(y in -1..1)for(x in -1..1){
     val index=24+y*7+x
     cells[index]=max(cells[index],flash*when(abs(x)+abs(y)){0->1f;1->.65f;else->.3f})
    }
   }
  }
 }

 fun sweep(ms:Long)=((ms+500L)%2000L-500L)*.000955f-.02f
}

@Composable internal fun RowScope.ThinkingLabel(running:Boolean,tool:Boolean,face:Color,label:String=bi("Ход решения","Activity")){
 val animate=running&&LocalLook.current.motion==Motion.FULL
 val frame=remember{mutableLongStateOf(0L)}
 var visible by remember{mutableStateOf(false)}
 val track=if(animate)Modifier.onGloballyPositioned{visible=!it.boundsInWindow().isEmpty} else Modifier
 // A single lazy item can be taller than the viewport. Stop its clock even
 // when the rest of the answer is still visible below the indicator.
 // The full-screen draft keeps the chat composed but unplaced.
 if(animate&&visible&&LocalFiguresVisible.current&&LocalWindowInfo.current.isWindowFocused)LaunchedEffect(frame){
  var previous=withInfiniteAnimationFrameNanos{it}
  while(true){
   val now=withInfiniteAnimationFrameNanos{it}
   if(now-previous>=15_000_000L){
    frame.longValue+=now-previous
    previous=now
   }
  }
 }
 val mix=animateFloatAsState(if(animate&&tool)1f else 0f,if(animate)tween(160) else snap(),label="tool lights")
 val accent=Sky
 val peak=lerp(accent,Ink,.72f)
 Spacer(Modifier.size(20.dp).then(track).graphicsLayer().drawWithCache{
  val cells=FloatArray(49)
  val pitch=size.minDimension/6.7f
  val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
  val cold=accent.copy(alpha=.16f).compositeOver(face)
  val colors=IntArray(101){i->
   (if(i<=71)lerp(cold,accent,i/71f) else lerp(accent,peak,(i-71)/29f)).toArgb()
  }
  onDrawBehind{
   val ms=if(animate)frame.longValue/1_000_000L else 535L
   ThinkingPixels.sample(ms,mix.value,cells)
   val canvas=drawContext.canvas.nativeCanvas
   for(i in cells.indices){
    val heat=cells[i]
    val x=size.width/2+(i%7-3)*pitch
    val y=size.height/2+(i/7-3)*pitch
    val r=pitch*(.335f+.04f*heat)
    paint.color=colors[(heat*100).roundToInt()]
    if(heat>.6f&&animate){
     paint.alpha=((heat-.6f)*65).roundToInt()
     canvas.drawCircle(x,y,r*2.15f,paint)
     paint.alpha=255
    }
    canvas.drawRoundRect(x-r,y-r,x+r,y+r,r*.4f,r*.4f,paint)
   }
  }
 })
 // SrcAtop confines the light to the glyphs. The text is measured and read
 // by accessibility once, and only the two small drawing layers tick.
 val gleam=if(!animate)Modifier else Modifier.graphicsLayer{
  compositingStrategy=CompositingStrategy.Offscreen
 }.drawWithCache{
  val clear=accent.copy(alpha=0f)
  val brush=Brush.horizontalGradient(listOf(clear,accent,peak,accent,clear),endX=size.width*.86f)
  val paint=Paint()
  onDrawWithContent{
   // Software canvases don't isolate graphics layers automatically.
   val canvas=drawContext.canvas
   val software=!canvas.nativeCanvas.isHardwareAccelerated
   if(software)canvas.saveLayer(Rect(Offset.Zero,size),paint)
   drawContent()
   val x=ThinkingPixels.sweep(frame.longValue/1_000_000L)
   if(x>-.43f&&x<1.43f)translate(left=(x-.43f)*size.width){
    drawRect(brush,size=size.copy(width=size.width*.86f),blendMode=BlendMode.SrcAtop)
   }
   if(software)canvas.restore()
  }
 }
 if(label.isNotEmpty())Crossfade(label,Modifier.weight(1f,false).then(gleam),animationSpec=if(animate)tween(190) else snap(),label="status"){
  Text(it,color=when{animate->Quiet;running->peak;else->Ink},fontSize=13.sp,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
 }
}
