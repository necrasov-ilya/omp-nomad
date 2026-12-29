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
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlin.random.Random

// One transparent raster per material, independent of the selected palette and the size of
// the view. Hardware and software draws use the same repeating shader below the content.
private fun tile(side:Int,paint:(Bitmap,Int)->Unit):ShaderBrush{
 val image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
 paint(image,side)
 return ShaderBrush(ImageShader(image.asImageBitmap(),TileMode.Repeated,TileMode.Repeated))
}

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

private val paper by lazy{tile(384){image,side->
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
}}

private val linen by lazy{tile(256){image,side->
 val rng=Random(48)
 val warp=IntArray(side/4){rng.nextInt(-8,9)}
 val weft=IntArray(side/4){rng.nextInt(-8,9)}
 val yarn=intArrayOf(-34,29,17,-15)
 val pixels=IntArray(side*side){i->
  val x=i%side
  val y=i/side
  // Two over, two under, with the crossover advancing one thread per row.
  val thread=if((x/4+y/4)%4<2)yarn[x%4]+warp[x/4] else yarn[y%4]+weft[y/4]
  val n=thread+rng.nextInt(-7,8)
  (abs(n) shl 24) or (if(n>0)0x00EBF6FF else 0x00080E1D)
 }
 image.setPixels(pixels,0,side,0,0,side,side)
}}

private val terrazzo by lazy{tile(512){image,side->
 val rng=Random(177)
 val canvas=Canvas(image)
 val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 val mineral=intArrayOf(0x43FFFAEA,0x4319262C,0x54C98368,0x59D6A063,0x5584B5AF,0x403B3449)
 val chip=Stamp()
 repeat(1120){i->
  val x=rng.nextFloat()*side
  val y=rng.nextFloat()*side
  val r=if(i%5==0)5f+rng.nextFloat()*6f else 1.2f+rng.nextFloat()*3.8f
  val sides=rng.nextInt(3,7)
  val start=rng.nextFloat()*6.2831855f
  chip.rewind()
  for(j in 0 until sides){
   val angle=start+(j+rng.nextFloat()*.4f)*6.2831855f/sides
   val len=r*(.62f+rng.nextFloat()*.38f)
   val px=x+cos(angle)*len
   val py=y+sin(angle)*len
   if(j==0)chip.moveTo(px,py) else chip.lineTo(px,py)
  }
  chip.close()
  paint.color=mineral[rng.nextInt(mineral.size)]
  canvas.stamp(chip,paint,x,y,r+1f)
 }
}}

@Composable internal fun Modifier.materialCoat(style:Finish=LocalLook.current.finish,strength:Float=1f):Modifier{
 val opacity=if(LocalLook.current.highContrast)strength*.36f else strength
 val texture=when(style){
  Finish.PAPER->paper
  Finish.LINEN->linen
  Finish.TERRAZZO->terrazzo
  Finish.PRISM->return facets(Blue,Violet,Ground.luminance()<.5f,opacity)
  else->return this
 }
 return drawBehind{
  val zoom=density/2.5f
  scale(zoom,pivot=Offset.Zero){drawRect(texture,size=Size(size.width/zoom,size.height/zoom),alpha=opacity)}
 }
}

private fun Modifier.facets(accent:Color,partner:Color,dark:Boolean,strength:Float)=drawWithCache{
 val w=size.width
 val h=size.height
 val depth=minOf(h,160.dp.toPx())
 val span=minOf(w*.6f,depth*2.6f)
 val crown=Path().apply{
  moveTo(0f,0f);lineTo(span,0f);lineTo(span*.31f,depth*.69f);lineTo(0f,depth*.44f);close()
 }
 val cut=Path().apply{
  moveTo(0f,0f);lineTo(span*.31f,depth*.69f);lineTo(0f,depth);close()
 }
 val bevel=Path().apply{
  moveTo(w,h-depth);lineTo(w,h);lineTo(w-span,h);lineTo(w-span*.38f,h-depth*.6f);close()
 }
 val flash=Path().apply{
  moveTo(w,h-depth);lineTo(w-span*.38f,h-depth*.6f);lineTo(w,h-depth*.2f);close()
 }
 onDrawBehind{
  drawPath(crown,Color.White,(if(dark).085f else .38f)*strength)
  drawPath(cut,accent,.15f*strength)
  drawPath(bevel,partner,.14f*strength)
  drawPath(flash,Color.White,(if(dark).09f else .44f)*strength)
 }
}
