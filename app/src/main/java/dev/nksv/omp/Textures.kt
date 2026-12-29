package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path as Stamp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.*
import kotlin.random.Random

// A stamp crossing either edge continues on the opposite side, including at the four corners.
private fun Canvas.stamp(path:Stamp,paint:Paint,x:Float,y:Float,reach:Float){
 val dx=when{ x<reach->width.toFloat();x+reach>width->-width.toFloat();else->0f }
 val dy=when{ y<reach->height.toFloat();y+reach>height->-height.toFloat();else->0f }
 drawPath(path,paint)
 if(dx!=0f){path.offset(dx,0f);drawPath(path,paint)}
 if(dy!=0f){
  path.offset(0f,dy);drawPath(path,paint)
  if(dx!=0f){path.offset(-dx,0f);drawPath(path,paint)}
 }
}

private val paper by lazy{
 val side=384
 val image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
 val rng=Random(72)
 val grain=rng.nextBytes(side*side)
 val pixels=IntArray(grain.size)
 // Correlate neighbouring grains on a torus, so the pulp has body even when downsampled.
 for(y in 0 until side){
  val above=(if(y==0)side-1 else y-1)*side
  val below=(if(y==side-1)0 else y+1)*side
  val row=y*side
  for(x in 0 until side){
   val i=row+x
   val left=if(x==0)i+side-1 else i-1
   val right=if(x==side-1)row else i+1
   val n=(2*grain[i]+grain[left]+grain[right]+grain[above+x]+grain[below+x])/9
   pixels[i]=(abs(n).coerceAtMost(55) shl 24) or (if(n>0)0x00FFF8EB else 0x0025170B)
  }
 }
 image.setPixels(pixels,0,side,0,0,side,side)
 val canvas=Canvas(image)
 val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
 val fiber=Stamp()
 repeat(980){i->
  val x=rng.nextFloat()*side
  val y=rng.nextFloat()*side
  val angle=rng.nextFloat()*PI.toFloat()
  val half=if(i%7==0)5f+rng.nextFloat()*9f else 1f+rng.nextFloat()*3.5f
  val dx=cos(angle)*half
  val dy=sin(angle)*half
  val bend=rng.nextFloat()-.5f
  fiber.rewind()
  fiber.moveTo(x-dx,y-dy)
  fiber.quadTo(x-dy*bend,y+dx*bend,x+dx,y+dy)
  paint.strokeWidth=.85f+rng.nextFloat()*1.35f
  paint.color=if(rng.nextBoolean())0x32FFF4DB else 0x38231608
  canvas.stamp(fiber,paint,x,y,half+3f)
 }
 ShaderBrush(ImageShader(image.asImageBitmap(),TileMode.Repeated,TileMode.Repeated))
}

private fun Modifier.nacre(dark:Boolean,strength:Float)=drawWithCache{
 val tilt=Offset(size.width*.72f,-size.height*.58f)
 val tint=if(dark).155f else .24f
 val lilac=Color(0xFFB39BF6).copy(alpha=tint)
 val blue=Color(0xFF78D7F3).copy(alpha=tint*.83f)
 val rose=Color(0xFFFFBFAE).copy(alpha=tint)
 val milk=Color.White.copy(alpha=if(dark).04f else .46f)
 val light=Brush.sweepGradient(0f to rose,.128f to lilac,.188f to blue,.24f to milk,.32f to rose,
  .365f to lilac,.42f to blue,.5f to milk,1f to rose,center=tilt)
 val reflection=Brush.radialGradient(listOf(milk,Color.Transparent),Offset(size.width*.1f,size.height*.12f),size.width*.56f)
 onDrawBehind{drawRect(light,alpha=strength);drawRect(reflection,alpha=strength)}
}

@Composable internal fun Modifier.materialCoat(style:Finish=LocalLook.current.finish,strength:Float=1f):Modifier{
 val opacity=if(LocalLook.current.highContrast)strength*.36f else strength
 return when(style){
  Finish.PAPER->drawBehind{
   val zoom=density/2.5f
   scale(zoom,pivot=Offset.Zero){drawRect(paper,size=Size(size.width/zoom,size.height/zoom),alpha=opacity)}
  }
  Finish.NACRE->nacre(Ground.luminance()<.5f,opacity)
  else->this
 }
}
