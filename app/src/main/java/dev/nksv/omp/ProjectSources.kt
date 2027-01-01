package dev.nksv.omp

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal const val SourceFolder="pocket-sources"

// SAF providers can omit or misreport the size. Leave room for chat history and keep
// checking the destination volume while streaming large videos from external storage.
internal class SourceSpace(expected:Long?,private val usableSpace:()->Long){
 private fun allowance(minimum:Long):Long{
  val left=usableSpace()-64L*1024*1024
  check(left>=minimum){bi("Недостаточно места для копии. Освободите память на устройстве.","Not enough room for a copy. Free up space on your device.")}
  return minOf(left,4L*1024*1024)
 }
 private var available=allowance(expected?.coerceAtLeast(0L)?:0L)
 fun reserve(bytes:Int){
  if(available<bytes)available=allowance(bytes.toLong())
  available-=bytes
 }
}

internal fun binarySourceIcon(extension:String)=when(extension.lowercase()){
 "mp4","m4v","mov","mkv","webm","avi","3gp","mpeg"->R.drawable.ic_monitor_smartphone
 "mp3","wav","aac","flac","m4a","ogg","opus"->R.drawable.ic_audio_lines
 "zip","7z","rar","tar","gz","bz2","xz"->R.drawable.ic_archive
 else->null
}

// This is a working tree. Both the directory and its entries can have been changed by OMP.
internal fun sourceDirectory(root:File,create:Boolean=false):File?{
 if(!Files.isDirectory(root.toPath(),NOFOLLOW_LINKS))return null
 val dir=File(root,SourceFolder)
 if(create)dir.mkdir()
 return dir.takeIf{Files.isDirectory(it.toPath(),NOFOLLOW_LINKS)}
}
internal data class ProjectSource(val file:File,val size:Long,val modified:Long)
internal fun projectSources(root:File):List<ProjectSource>{
 val dir=sourceDirectory(root)?:return emptyList()
 return dir.listFiles().orEmpty().filter{safeProjectEntry(root,it)}
  .map{ProjectSource(it,it.length(),it.lastModified())}
  .sortedWith(compareByDescending<ProjectSource>{it.modified}.thenBy{it.file.name})
}
internal fun removeSource(root:File,source:ProjectSource):Boolean{
 val dir=sourceDirectory(root)?:return false
 val f=source.file
 return f.parentFile==dir&&safeProjectEntry(root,f)&&
  source.modified==f.lastModified()&&source.size==f.length()&&f.delete()
}

// Keep the launcher at the root across navigation and activity recreation. Never infer
// the target from the current chat, which can belong to a completely different project.
@Composable internal fun rememberSourcePicker(vm:Pocket):(String)->Unit{
 var owner by rememberSaveable{mutableStateOf<String?>(null)}
 val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){files->
  val id=owner
  owner=null
  if(id!=null)vm.importSources(id,files)
 }
 var adding by rememberSaveable{mutableStateOf<String?>(null)}
 adding?.let{id->
  if(id==vm.projectPage&&vm.tab==Tabs.Projects&&vm.panel==PocketPanel.None&&vm.projects.any{it.id==id}){
   SourceMenu(vm,id,{adding=null}){
    adding=null
    try{
     owner=id
     picker.launch(arrayOf("*/*"))
    }catch(_:ActivityNotFoundException){
     owner=null
     vm.toast(Language.localized(vm.ctx).getString(R.string.import_unavailable))
    }
   }
  }else SideEffect{adding=null}
 }
 return {id->
  if(vm.importing||vm.workspaceBusy(id))vm.toast(Language.localized(vm.ctx).getString(R.string.import_busy))
  else adding=id
 }
}

@Composable private fun SourceMenu(vm:Pocket,id:String,close:()->Unit,pick:()->Unit){
 var note by rememberSaveable(id){mutableStateOf(false)}
 Sheet(vm,if(note)bi("Новая заметка","New note") else bi("Добавить источник","Add source"),close){
  if(note){
   var title by rememberSaveable(id){mutableStateOf("")}
   var body by rememberSaveable(id){mutableStateOf("")}
   Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
    Field(title,bi("Название (необязательно)","Title (optional)")){if(!vm.importing)title=it.take(80)}
    Field(body,bi("Текст заметки","Note text"),lines=8){if(!vm.importing){
     if(it.length>DraftLimit)vm.toast(bi("В заметке до $DraftLimit символов","Notes can contain up to $DraftLimit characters")) else body=it
    }}
    Primary(if(vm.importing)bi("Сохраняю…","Saving…") else bi("Сохранить","Save"),body.isNotBlank()&&!vm.importing){
     vm.saveProjectNote(id,title,body,close)
    }
   }
  }else Group(bg=Surface2){
   Item(R.drawable.ic_paperclip,bi("Выбрать файлы","Choose files"),arrow=false,action=pick)
   Item(R.drawable.ic_pencil,bi("Текстовая заметка","Text note"),arrow=false){note=true}
  }
 }
}

@Composable internal fun ProjectSources(vm:Pocket,project:Project,add:()->Unit){
 val root=remember(project.id){File(vm.engine.workspace,project.id)}
 var rows by remember(root){mutableStateOf<List<ProjectSource>?>(null)}
 var remove by remember(root){mutableStateOf<ProjectSource?>(null)}
 LaunchedEffect(root,vm.filesKey,vm.importing){
  if(!vm.importing)rows=withContext(Dispatchers.IO){projectSources(root)}
 }
 val files=rows
 Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
  when{
   files==null||vm.importing->CircularProgressIndicator(color=Sky,strokeWidth=2.dp)
   files.isEmpty()->Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=20.dp),
    horizontalAlignment=Alignment.CenterHorizontally){
    Box(Modifier.width(110.dp).height(51.dp),contentAlignment=Alignment.Center){
     Box(Modifier.offset((-31).dp,4.dp).rotate(-10f).size(37.dp).pane(Surface2,12),contentAlignment=Alignment.Center){
      Glyph(R.drawable.ic_image,Mint,19)
     }
     Box(Modifier.offset(31.dp,4.dp).rotate(10f).size(37.dp).pane(Surface2,12),contentAlignment=Alignment.Center){
      Glyph(R.drawable.ic_file_text,Sky,19)
     }
     Box(Modifier.size(40.dp).pane(Panel,13),contentAlignment=Alignment.Center){Glyph(R.drawable.ic_paperclip,Ink,21)}
    }
    Message(bi("Источники проекта","Project sources"),bi("Фото, видео, документы и заметки доступны во всех чатах проекта.","Photos, videos, documents and notes are available in all chats in this project.")){
     Box(Modifier.padding(top=6.dp).clip(CircleShape).background(Ink).clickable(role=Role.Button,onClick=touch(add))
      .heightIn(min=48.dp).padding(horizontal=22.dp,vertical=12.dp),contentAlignment=Alignment.Center){
      Text(bi("Добавить","Add"),fontSize=15.sp,color=Ground,fontWeight=Medium)
     }
    }
   }
   else->Column(Modifier.fillMaxSize().padding(horizontal=14.dp)){
    Group(bg=Surface2){Item(R.drawable.ic_plus,bi("Добавить источник","Add source"),arrow=false,action=add)}
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(vertical=8.dp)){
     items(files,key={it.file.name}){source->
      val file=source.file
      Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
       ProjectRow(file.name,fileSize(source.size),modifier=Modifier.weight(1f),onClick={
        vm.openFile(file.relativeTo(root).path,project)
       },leading={
        Box(Modifier.size(42.dp).pane(Surface2,13),contentAlignment=Alignment.Center){
         Glyph(binarySourceIcon(file.extension)?:fileIcon(file.extension),Ink,19)
        }
       })
       Round(R.drawable.ic_trash_2,bi("Удалить источник ${file.name}","Remove source ${file.name}"),Color.Transparent,Muted,48,17){remove=source}
      }
     }
    }
   }
  }
 }
 remove?.let{source->
  Confirm(bi("Удалить источник?","Remove source?"),bi("«${source.file.name}» исчезнет из всех чатов проекта. Отменить удаление нельзя.","“${source.file.name}” will be removed from all chats in this project. This can’t be undone."),
   bi("Удалить","Remove"),{remove=null}){
   remove=null
   if(vm.importing||vm.workspaceBusy(project.id))vm.toast(Language.localized(vm.ctx).getString(R.string.import_busy))
   else{
    if(!removeSource(root,source))vm.toast(bi("Источник изменился или недоступен","Source changed or unavailable"))
    vm.filesKey++
   }
  }
 }
}
