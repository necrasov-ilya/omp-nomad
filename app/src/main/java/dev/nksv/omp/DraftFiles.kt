package dev.nksv.omp

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

// Sample before decoding. Never load a full-resolution camera shot into the editor.
internal fun draftPreview(dir:File,name:String):ImageBitmap?{
 val file=File(dir,name)
 if(!safeProjectEntry(dir,file))return null
 val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
 fun decode()=Files.newInputStream(file.toPath(),NOFOLLOW_LINKS).use{BitmapFactory.decodeStream(it,null,options)}
 decode()
 val edge=maxOf(options.outWidth,options.outHeight)
 if(edge<=0)return null
 options.inJustDecodeBounds=false
 options.inSampleSize=1
 while(edge/options.inSampleSize>512)options.inSampleSize*=2
 return decode()?.asImageBitmap()
}

@Composable internal fun DraftFiles(vm:Pocket,height:Dp,open:(String)->Unit){
 val dir=vm.home
 val photos=vm.attachments.any{it.image}
 val list=rememberLazyListState()
 LaunchedEffect(vm.attachments.size){
  if(vm.attachments.size>1)list.scrollToItem(vm.attachments.lastIndex)
 }
 LazyRow(Modifier.fillMaxWidth().padding(top=4.dp,bottom=3.dp),state=list,
  contentPadding=PaddingValues(horizontal=4.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),
  verticalAlignment=Alignment.CenterVertically){
  items(vm.attachments,key={it.name}){file->
   val bitmap by produceState<ImageBitmap?>(null,dir,file){
    if(file.image)value=withContext(Dispatchers.IO){runCatching{draftPreview(dir,file.name)}.getOrNull()}
   }
   val image=bitmap
   val h=if(file.image&&photos)height else minOf(56.dp,height)
   val ratio=if(image==null)1f else (image.width.toFloat()/image.height).coerceIn(.8f,1.3f)
   val size=if(file.image)Modifier.width(maxOf(96.dp,h*ratio)) else Modifier.widthIn(min=96.dp,max=206.dp)
   Box(Modifier.then(size).height(h).clip(rounded(16)).background(Panel)){
    val view=Modifier.clickable(role=Role.Button,onClickLabel=bi("Открыть файл","Open file"),onClick=touch{open(file.name)})
    if(image!=null)Image(image,file.name,view.fillMaxSize(),contentScale=ContentScale.Crop)
    else Row(view.fillMaxHeight().padding(start=11.dp,end=48.dp),verticalAlignment=Alignment.CenterVertically,
     horizontalArrangement=Arrangement.spacedBy(7.dp)){
     Glyph(fileIcon(file.name.substringAfterLast('.',"")),Sky,17)
     Text(file.name,color=Ink,fontSize=13.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
    Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role=Role.Button,onClick=touch{vm.attachments=vm.attachments-file}),
     contentAlignment=Alignment.Center){
     Box(Modifier.size(24.dp).background(Color.Black.copy(.7f),CircleShape),contentAlignment=Alignment.Center){
      Glyph(R.drawable.ic_x,Color.White,16,bi("Убрать ","Remove ")+file.name)
     }
    }
   }
  }
 }
}
