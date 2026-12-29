package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val PDF_UNAVAILABLE="Файл недоступен. Проверьте, что он остался в проекте."
private const val PDF_INVALID="Не удалось открыть PDF. Проверьте файл или добавьте другую копию."
private const val PDF_MAX_ZOOM=6f
private class PdfFrame(val index:Int,val image:ImageBitmap?)

private fun pdfInput(dir:File,file:File):ParcelFileDescriptor{
 if(!safeProjectEntry(dir,file))throw FileNotFoundException()
 val fd=Os.open(file.absolutePath,OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK,0)
 try{
  if(!OsConstants.S_ISREG(Os.fstat(fd).st_mode))throw FileNotFoundException()
  return ParcelFileDescriptor.dup(fd)
 }finally{Os.close(fd)}
}

private suspend fun renderPdfPage(pdf:PdfRenderer,index:Int):ImageBitmap?{
 var pending:Bitmap?=null
 try{
  val image=withContext(Dispatchers.IO){
   pdf.openPage(index).use{page->
    ensureActive()
    val w=page.width
    val h=page.height
    if(w<=0||h<=0)return@withContext null
    // Reserve detail for zoom, but cap the raster at 12 MiB even for very large media boxes.
    val scale=minOf(3072.0/maxOf(w,h),sqrt(3.0*1024*1024/w/h))
    val bitmap=Bitmap.createBitmap(maxOf(1,(w*scale).toInt()),maxOf(1,(h*scale).toInt()),Bitmap.Config.ARGB_8888)
    pending=bitmap
    bitmap.eraseColor(android.graphics.Color.WHITE)
    page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    bitmap.asImageBitmap()
   }
  }
  // Only recycle failed or cancelled renders. Android may still draw a published bitmap
  // from a display list after Compose drops its reference on the next page.
  pending=null
  return image
 }catch(_:IOException){return null}
 catch(_:IllegalArgumentException){return null}
 finally{pending?.recycle()}
}

@Composable internal fun PdfReader(dir:File,file:File,modifier:Modifier){
 var index by rememberSaveable(dir,file){mutableIntStateOf(0)}
 var total by remember(dir,file){mutableIntStateOf(0)}
 var frame by remember(dir,file){mutableStateOf<PdfFrame?>(null)}
 var failure by remember(dir,file){mutableStateOf<String?>(null)}
 LaunchedEffect(dir,file){
  try{
   withContext(Dispatchers.IO){
    pdfInput(dir,file).use{input->
     PdfRenderer(input).use{pdf->
      val count=pdf.pageCount
      if(count<=0)throw IOException()
      // A single owner: collectLatest joins the previous page render before opening
      // another, and the renderer closes on IO only after that child has finished.
      withContext(Dispatchers.Main.immediate){
       total=count
       index=index.coerceIn(0,count-1)
       snapshotFlow{index}.collectLatest{requested->
        frame=null
        frame=PdfFrame(requested,renderPdfPage(pdf,requested))
       }
      }
     }
    }
   }
  }catch(_:FileNotFoundException){failure=PDF_UNAVAILABLE}
  catch(_:ErrnoException){failure=PDF_UNAVAILABLE}
  catch(_:SecurityException){failure="PDF защищён. Добавьте копию без пароля и ограничений на просмотр."}
  catch(_:IOException){failure=PDF_INVALID}
  catch(_:IllegalArgumentException){failure=PDF_INVALID}
 }
 val current=frame?.takeIf{it.index==index}
 var area by remember{mutableStateOf(IntSize.Zero)}
 val view=remember(current,area){current?.image?.let{PdfViewport(it,area)}}
 Column(modifier){
  Box(Modifier.fillMaxWidth().weight(1f).background(Surface2).clipToBounds().onSizeChanged{area=it},contentAlignment=Alignment.Center){
   when{
    view!=null->PageCanvas(view,"Страница ${index+1}")
    failure!=null||current!=null->Text(failure?:"Не удалось показать страницу ${index+1}. Проверьте PDF.",
     Modifier.verticalScroll(rememberScrollState()).padding(16.dp).semantics{liveRegion=LiveRegionMode.Polite},
     style=MaterialTheme.typography.bodyMedium,color=Ink,textAlign=TextAlign.Center)
    else->CircularProgressIndicator(Modifier.size(28.dp).semantics{contentDescription="Загрузка страницы"},color=Sky,strokeWidth=2.dp)
   }
  }
  if(total>0&&failure==null)PdfControls(index,total,view){index=it}
 }
}

private class PdfViewport(val image:ImageBitmap,area:IntSize){
 val center=Offset(area.width*.5f,area.height*.5f)
 private val fit=minOf(area.width.toFloat()/image.width,area.height.toFloat()/image.height)
 val width=image.width*fit
 val height=image.height*fit
 var zoom by mutableFloatStateOf(1f)
  private set
 var offset by mutableStateOf(Offset.Zero)
  private set

 fun move(target:Float,focus:Offset=center,pan:Offset=Offset.Zero){
  val next=target.coerceIn(1f,PDF_MAX_ZOOM)
  val pivot=focus-center
  val proposed=pivot+(offset-pivot)*(next/zoom)+pan
  val dx=maxOf(0f,width*next*.5f-center.x)
  val dy=maxOf(0f,height*next*.5f-center.y)
  offset=Offset(proposed.x.coerceIn(-dx,dx),proposed.y.coerceIn(-dy,dy))
  zoom=next
 }
 fun toggle(point:Offset=center)=move(if(zoom>1f)1f else 2f,point)
}

@Composable internal fun PictureView(image:ImageBitmap,name:String){
 var area by remember{mutableStateOf(IntSize.Zero)}
 Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged{area=it}){
  PageCanvas(remember(image,area){PdfViewport(image,area)},name)
 }
}

@Composable private fun PageCanvas(view:PdfViewport,label:String){
 Canvas(Modifier.fillMaxSize().semantics{
  contentDescription=label
  stateDescription="Масштаб ${(view.zoom*100).roundToInt()} %"
  onClick(if(view.zoom>1f)"Сбросить масштаб" else "Увеличить страницу"){view.toggle();true}
  scrollBy{x,y->
   val before=view.offset
   view.move(view.zoom,pan=Offset(-x,-y))
   view.offset!=before
  }
 }.pointerInput(view){detectTapGestures(onDoubleTap=view::toggle)}
  .pointerInput(view){detectTransformGestures{focus,pan,factor,_->view.move(view.zoom*factor,focus,pan)}}){
  val w=maxOf(1,(view.width*view.zoom).roundToInt())
  val h=maxOf(1,(view.height*view.zoom).roundToInt())
  val center=view.center+view.offset
  drawImage(view.image,dstOffset=IntOffset((center.x-w*.5f).roundToInt(),(center.y-h*.5f).roundToInt()),dstSize=IntSize(w,h))
 }
}

@Composable private fun PdfButton(icon:Int,label:String,enabled:Boolean,onTap:()->Unit){
 IconButton(onClick=touch(onTap),enabled=enabled,modifier=Modifier.size(48.dp)){
  Glyph(icon,LocalContentColor.current,20,label)
 }
}

@Composable private fun PdfControls(index:Int,total:Int,view:PdfViewport?,select:(Int)->Unit){
 val style=MaterialTheme.typography.labelLarge
 val measurer=rememberTextMeasurer()
 val label=with(LocalDensity.current){maxOf(48.dp,measurer.measure("$total из $total",style,softWrap=false).size.width.toDp()+4.dp)}
 BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
  val showZoom=maxWidth>=label+240.dp
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
   PdfButton(R.drawable.ic_arrow_left,"Предыдущая страница",index>0){select(index-1)}
   Text("${index+1} из $total",Modifier.weight(1f,fill=false).widthIn(min=label).semantics{liveRegion=LiveRegionMode.Polite},
    style=style,color=Ink,textAlign=TextAlign.Center)
   PdfButton(R.drawable.ic_arrow_right,"Следующая страница",index<total-1){select(index+1)}
   if(showZoom){
    Spacer(Modifier.width(8.dp))
    PdfButton(R.drawable.ic_minus,"Уменьшить масштаб",view!=null&&view.zoom>1f){view?.move(view.zoom/1.5f)}
    PdfButton(R.drawable.ic_plus,"Увеличить масштаб",view!=null&&view.zoom<PDF_MAX_ZOOM){view?.move(view.zoom*1.5f)}
   }
  }
 }
}
