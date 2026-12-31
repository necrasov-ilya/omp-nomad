package dev.nksv.omp

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.*

// A streaming run can append several chunks inside one fade. Keep their clocks
// independent; using animated spans would remeasure every preceding paragraph.
private class InkTail(private var length:Int){
 private class Chunk(val from:Int,val to:Int,var born:Long=-1){lateinit var path:Path}
 private val chunks=ArrayDeque<Chunk>()
 private var frame by mutableLongStateOf(0L)
 private var job:Job?=null
 private val layer=Paint()
 private var top=0f
 fun accept(layout:TextLayoutResult,scope:CoroutineScope){
  val text=layout.layoutInput.text.text
  if(text.length<length)chunks.clear()
  if(text.length>length){
   val start=maxOf(length,text.length-384)
   chunks.add(Chunk(if(start>0&&text[start].isLowSurrogate())start-1 else start,text.length))
  }
  length=text.length
  if(chunks.isEmpty())return
  top=layout.getLineTop(layout.getLineForOffset(chunks.first().from))
  for(c in chunks)c.path=layout.getPathForRange(c.from,c.to)
  if(job?.isActive!=true)job=scope.launch{
   while(chunks.isNotEmpty())withFrameMillis{time->
    frame=time
    for(c in chunks)if(c.born<0)c.born=time
    while(chunks.isNotEmpty()&&time-chunks.first().born>=180)chunks.removeFirst()
   }
  }
 }
 fun draw(scope:ContentDrawScope)=with(scope){
  val now=frame
  if(chunks.isEmpty()){drawContent();return@with}
  if(top>0f)clipRect(bottom=top){this@with.drawContent()}
  clipRect(top=top){
   drawContext.canvas.withSaveLayer(Rect(0f,top,size.width,size.height),layer){
    this@with.drawContent()
    for(c in chunks){
     val remaining=if(c.born<0)1f else 1f-(now-c.born)/180f
     drawPath(c.path,Color.Black,alpha=.84f*remaining*remaining,blendMode=BlendMode.DstOut)
    }
   }
  }
 }
}

@Composable internal fun StreamText(text:AnnotatedString,running:Boolean,color:Color,fontSize:TextUnit,lineHeight:TextUnit,
 modifier:Modifier=Modifier,family:FontFamily?=null){
 val animate=running&&LocalLook.current.motion==Motion.FULL
 // A paragraph may already be long when the lazy list brings it back on screen.
 // Only ink added after that first layout should fade in.
 val ink=if(animate)remember{InkTail(text.length)} else null
 val scope=rememberCoroutineScope()
 Text(text,if(ink==null)modifier else modifier.drawWithContent{ink.draw(this)},fontFamily=family,
  color=color,fontSize=fontSize,lineHeight=lineHeight,onTextLayout={layout->ink?.accept(layout,scope)})
}
