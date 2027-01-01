package dev.nksv.omp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal data class PreviewFile(val root:File,val entry:File,val projectId:String?)
internal fun Pocket.openFile(relative:String,project:Project?=null){
 if(active.remote&&project==null){toast(bi("Файлы находятся на компьютере","Files are on the computer"));return}
 if(project!=null&&projects.none{it.id==project.id})return
 val dir=if(project!=null)engine.folder(project.id) else home
 if(workspaceBusy(dir.name)){toast(bi("Дождитесь окончания работы с проектом","Wait for the project tasks to finish"));return}
 file=PreviewFile(dir,File(dir,relative),project?.id)
 sheet=PocketSheet.File
}

@Composable fun FilePreview(vm:Pocket){
 val (dir,f,projectId)=vm.file?:return
 val ctx=LocalContext.current
 val scope=rememberCoroutineScope()
 val close:()->Unit={vm.sheet=PocketSheet.None;vm.file=null}
 val binary=if(projectId!=null)binarySourceIcon(f.extension) else null
 var doc by remember(f){mutableStateOf<ProjectDocument?>(null)}
 var error by remember(f){mutableStateOf<String?>(null)}
 var size by remember(f){mutableLongStateOf(0)}
 val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
  if(uri!=null)scope.launch{
   runCatching{withContext(Dispatchers.IO){
    check(!vm.workspaceBusy(dir.name)&&safeProjectEntry(dir,f))
    Files.newInputStream(f.toPath(),NOFOLLOW_LINKS).use{input->
     requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use{out->input.copyTo(out)}
    }
   }}.onSuccess{vm.toast(bi("Копия сохранена","Copy saved"))}.onFailure{vm.toast(bi("Не удалось сохранить файл","Could not save file"))}
  }
 }
 ReaderWindow(f.name,close,{Round(R.drawable.ic_download,bi("Сохранить копию","Save a copy")){save.launch(f.name)}}){
  // The dialog has its own composition. Subscribe to the document state before
  // a fast read can finish, and cancel the read when its window is dismissed.
  LaunchedEffect(dir,f){
   try{
    val (data,bytes)=withContext(Dispatchers.IO){
     if(binary!=null){
      check(safeProjectEntry(dir,f)){bi("Источник недоступен","Source unavailable")}
      null to f.length()
     }else readDocument(dir,f) to f.length()
    }
    doc=data;size=bytes
   }catch(e:CancellationException){throw e}
   catch(e:Exception){
    error=if(e is IllegalStateException||e is IllegalArgumentException)e.message else null
    if(error.isNullOrBlank())error=bi("Проверьте файл или откройте его в другом приложении.","Check the file or open it in another app.")
   }
  }
  Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
   when(val content=doc){
    null->when{
     error!=null->Message(bi("Не удалось открыть файл","Could not open file"),error!!)
     binary!=null->Column(horizontalAlignment=Alignment.CenterHorizontally){
      Glyph(binary,Muted,36)
      Message(bi("Источник проекта","Project source"),bi("Чтобы открыть файл в другом приложении, сохраните копию.","Save a copy to open this file in another app."))
     }
     else->CircularProgressIndicator(color=Sky)
    }
    ProjectDocument.Pdf->PdfReader(dir,f,Modifier.fillMaxSize())
    is ProjectDocument.Picture->PictureView(remember(content){content.bitmap.asImageBitmap()},f.name)
    is ProjectDocument.Book->BookView(content.blocks)
    is ProjectDocument.Source->SourceView(content.text,content.format)
   }
  }
  HorizontalDivider(color=LineColor)
  Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
   val path=f.relativeTo(dir).path
   val info=if(size>0)" · ${fileSize(size)}" else ""
   Text((f.extension.uppercase().ifEmpty{bi("Файл","File")})+info,Modifier.weight(1f),fontSize=13.sp,color=Muted,maxLines=2,overflow=TextOverflow.Ellipsis)
   val attached=projectId==null&&vm.attachments.any{it.name==path}
   TextButton(onClick=touch{
    if(projectId!=null&&!vm.composingInProject&&!vm.openProjectChat(projectId))return@touch
    if(!attached)vm.updateDraft(vm.draft+if(vm.draft.isEmpty())bi("Изучи файл $path ","Review the file $path ") else " $path ")
    close();vm.panel=PocketPanel.None
    if(vm.composingInProject){
     vm.focusProjectInput=true
     vm.focusRequest++
    }else vm.tab=Tabs.Chat
   }){Text(if(projectId!=null)bi("Новый чат с файлом","New chat with file") else if(attached)bi("К сообщению","Add to message") else bi("Упомянуть в чате","Mention in chat"),color=Sky)}
  }
 }
}

@Composable private fun SourceView(text:String,format:String){
 val ctx=LocalContext.current
 val web=format=="svg"||format=="html"
 val markdown=format=="markdown"
 var preview by remember(text){mutableStateOf(web||markdown)}
 Column(Modifier.fillMaxSize()){
  Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
   if(web||markdown){
    TextButton(onClick=touch{preview=!preview}){
     Glyph(if(preview)R.drawable.ic_code_xml else R.drawable.ic_eye,Sky,18)
     Spacer(Modifier.width(6.dp))
     Text(if(preview)bi("Исходник","Source") else bi("Просмотр","Preview"),color=Sky)
    }
   }
   if(web&&preview)Text(bi("Без скриптов и сети","Scripts and network disabled"),Modifier.weight(1f),fontSize=12.sp,color=Muted)
   else Spacer(Modifier.weight(1f))
   if(text.length<=196608)Round(R.drawable.ic_copy,bi("Скопировать исходник","Copy source"),Color.Transparent,Muted,48,18){copy(ctx,text)}
  }
  when{
   preview&&web->StaticPage(text,format=="svg",false,Modifier.fillMaxSize())
   preview&&markdown->MarkdownDocument(text)
   else->SourceText(text,format!=bi("текст","text"))
  }
 }
}

@Composable internal fun WebFigure(source:String,svg:Boolean,automatic:Boolean){
 val title=if(svg)"SVG" else "HTML"
 var full by remember{mutableStateOf(false)}
 var code by remember{mutableStateOf(false)}
 Group{
  Row(Modifier.fillMaxWidth().padding(start=15.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
   Text(title,Modifier.weight(1f),fontSize=13.sp,fontWeight=Medium,color=Sky)
   Round(if(code)R.drawable.ic_eye else R.drawable.ic_code_xml,if(code)bi("Вернуться к просмотру","Back to preview") else bi("Показать исходник","Show source"),Color.Transparent,Muted,48,18){code=!code}
   Round(R.drawable.ic_external_link,bi("Развернуть $title","Expand $title"),Color.Transparent,Muted,48,18){full=true}
  }
  if(code)Box(Modifier.fillMaxWidth().heightIn(max=260.dp).verticalScroll(rememberScrollState())){CodeBox(source,title)}
  else if(automatic&&!full){
   Box(Modifier.fillMaxWidth().height(218.dp)){
    StaticPage(source,svg,true,Modifier.fillMaxSize())
    Box(Modifier.matchParentSize().clickable(role=Role.Button,onClickLabel=bi("Открыть $title","Open $title"),onClick=touch{full=true}))
   }
  }else if(automatic)Spacer(Modifier.height(218.dp))
  else TextButton(onClick=touch{full=true},modifier=Modifier.fillMaxWidth()){Text(bi("Открыть предпросмотр","Open preview"),color=Sky)}
 }
 if(full)ReaderWindow(if(svg)bi("Схема SVG","SVG diagram") else bi("Страница HTML","HTML page"),{full=false}){SourceView(source,if(svg)"svg" else "html")}
}
