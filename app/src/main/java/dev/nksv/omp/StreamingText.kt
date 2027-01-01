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
internal val LocalNewInk=compositionLocalOf{false}

private const val FadeMs=210L
private class InkTail(private var length:Int){
 private class Chunk(val from:Int,val to:Int,val delay:Long,var born:Long=-1){lateinit var path:Path}
 private val chunks=ArrayDeque<Chunk>()
 private var frame by mutableLongStateOf(0L)
 private var job:Job?=null
 private val layer=Paint()
 private var top=0f
 fun accept(layout:TextLayoutResult,scope:CoroutineScope){
  val text=layout.layoutInput.text.text
  if(text.length<length)chunks.clear()
  if(text.length>length){
   // A transport packet often includes several words. Paint them in a
   // short overlapping wave, with no delay to layout, selection or copying.
   var start=maxOf(length,text.length-384)
   if(start>0&&text[start].isLowSurrogate())start--
   val first=start
   var part=0
   for(i in first until text.lastIndex){
    if(part>=5)break
    if(!text[i].isWhitespace()||text[i+1].isWhitespace())continue
    chunks.add(Chunk(start,i+1,part++*13L))
    start=i+1
   }
   chunks.add(Chunk(start,text.length,part*13L))
  }
  length=text.length
  if(chunks.isEmpty())return
  top=layout.getLineTop(layout.getLineForOffset(chunks.first().from))
  for(c in chunks)c.path=layout.getPathForRange(c.from,c.to)
  if(job?.isActive!=true)job=scope.launch{
   while(chunks.isNotEmpty())withFrameMillis{time->
    frame=time
    for(c in chunks)if(c.born<0)c.born=time
    while(chunks.isNotEmpty()&&time-chunks.first().born>=FadeMs+chunks.first().delay)chunks.removeFirst()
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
     val t=if(c.born<0)0f else ((now-c.born-c.delay)/FadeMs.toFloat()).coerceIn(0f,1f)
     val opacity=t*t*(3f-2f*t)
     if(t<1f)drawPath(c.path,Color.Black,alpha=.86f*(1f-opacity),blendMode=BlendMode.DstOut)
    }
   }
  }
 }
}

@Composable internal fun StreamText(text:AnnotatedString,running:Boolean,color:Color,fontSize:TextUnit,lineHeight:TextUnit,
 modifier:Modifier=Modifier,family:FontFamily?=null){
 // The last packet may arrive on the same frame as the end of the run.
 // Keep its clock until the final fade finishes. A restored paragraph has
 // already been read, even if the request is still in flight.
 val full=LocalLook.current.motion==Motion.FULL
 val fresh=LocalNewInk.current
 val ink=remember(full){
  if(full&&(running||fresh))InkTail(if(fresh)0 else text.length) else null
 }
 val scope=rememberCoroutineScope()
 Text(text,if(ink==null)modifier else modifier.drawWithContent{ink.draw(this)},fontFamily=family,
  color=color,fontSize=fontSize,lineHeight=lineHeight,onTextLayout={layout->ink?.accept(layout,scope)})
}
