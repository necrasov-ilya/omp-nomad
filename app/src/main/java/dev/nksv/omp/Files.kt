@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.math.*

import org.jsoup.Jsoup
import java.nio.file.LinkOption.NOFOLLOW_LINKS

fun safeProjectEntry(dir:File,f:File):Boolean=runCatching{
 val root=dir.toPath().toAbsolutePath().normalize()
 val path=f.toPath().toAbsolutePath().normalize()
 if(!path.startsWith(root)||root==path||Files.isSymbolicLink(root))return false
 var p=path
 while(p!=root){if(Files.isSymbolicLink(p))return false;p=p.parent}
 Files.isRegularFile(path,NOFOLLOW_LINKS)&&f.canonicalPath.startsWith(dir.canonicalPath+File.separator)
}.getOrDefault(false)
fun projectEntries(dir:File):List<File>{
 if(Files.isSymbolicLink(dir.toPath()))return emptyList()
 return dir.walkTopDown().maxDepth(18).onEnter{!Files.isSymbolicLink(it.toPath())&&it.name!=".git"&&it.name!="node_modules"}
  .filter{Files.isRegularFile(it.toPath(),NOFOLLOW_LINKS)}.take(600).sortedBy{it.relativeTo(dir).path}.toList()
}
fun fileSize(n:Long)=when{n<1024->"$n Б";n<1024*1024->""+(n/1024).toString()+" КБ";else->"%.1f МБ".format(n/1048576.0)}
@Composable fun FilesPage(vm:Pocket,importer:()->Unit){
 var q by remember{mutableStateOf("")}
 val home=vm.home
 var rows by remember(home){mutableStateOf<List<File>?>(null)}
 LaunchedEffect(home,vm.filesKey){rows=withContext(Dispatchers.IO){projectEntries(home)}}
 Column(Modifier.fillMaxSize()){
  Head("Файлы проекта",onBack={vm.panel=""}){Round(R.drawable.ic_plus,"Добавить файл",onTap=importer)}
  Column(Modifier.padding(horizontal=18.dp)){
    Field(q,"Поиск в проекте",R.drawable.ic_search){q=it}
    Row(Modifier.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
     Text(vm.project?.name?:vm.active.pretty,Modifier.weight(1f),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=Muted)
     Round(R.drawable.ic_refresh_cw,"Обновить список",Color.Transparent,Muted,40,18){vm.filesKey++}
    }
    val files=rows?.filter{it.relativeTo(home).path.contains(q.trim(),true)}
    when{
     files==null->CircularProgressIndicator(color=Sky)
     files.isEmpty()&&q.isNotBlank()->Message("Ничего не найдено","Проверьте название файла")
     files.isEmpty()->{
      Message("Пока нет файлов","Добавьте файл с телефона или попросите OMP создать его. Исходные файлы на телефоне сохранятся.")
      Primary("Добавить файл",icon=R.drawable.ic_paperclip){importer()}
     }
     else->LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
      items(files,key={it.path}){file->
       Group{Item(R.drawable.ic_file_code_2,file.name,listOf(file.relativeTo(home).parent,fileSize(file.length())).filterNotNull().joinToString("  ·  ")){
        if(vm.workspaceBusy(home.name))vm.toast("Дождитесь окончания работы с проектом") else{vm.file=file;vm.sheet="file"}
       }}
      }
      item{Text("Локальная копия  ·  до 600 файлов без .git и node_modules",fontSize=12.sp,color=Quiet,modifier=Modifier.padding(vertical=10.dp))}
     }
    }
  }
 }
}
@Composable fun FilePreview(vm:Pocket){
 val f=vm.file?:return
 val dir=vm.home
 val ctx=LocalContext.current
 val scope=rememberCoroutineScope()
 var body by remember{mutableStateOf<String?>(null)}
 var error by remember{mutableStateOf("")}
 val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
  if(uri!=null)scope.launch{
   runCatching{withContext(Dispatchers.IO){
    check(!vm.workspaceBusy(dir.name)&&safeProjectEntry(dir,f))
    Files.newInputStream(f.toPath(),NOFOLLOW_LINKS).use{input->
     requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use{out->input.copyTo(out)}
    }
   }}.onSuccess{vm.toast("Копия сохранена")}.onFailure{vm.toast("Не удалось сохранить файл")}
  }
 }
 LaunchedEffect(f){
  try{
   body=withContext(Dispatchers.IO){
    check(safeProjectEntry(dir,f)){"Файл недоступен"}
    if(f.length()>196608)error("Большой файл. Сохраните копию, чтобы открыть его.")
    val bytes=Files.newInputStream(f.toPath(),NOFOLLOW_LINKS).use{it.readBytes()}
    check(bytes.none{it==0.toByte()}){"Двоичный файл"}
    bytes.toString(Charsets.UTF_8)
   }
  }catch(e:Exception){error=e.message?:"Ошибка чтения"}
 }
 Sheet(vm,f.name){
  Text(f.relativeTo(dir).path+" · "+fileSize(f.length()),color=Muted,fontSize=13.sp,maxLines=2)
  Spacer(Modifier.height(12.dp))
  if(error.isNotBlank())Text(error,color=Muted,fontSize=14.sp)
  else Box(Modifier.fillMaxWidth().heightIn(max=(LocalConfiguration.current.screenHeightDp*.49f).dp).verticalScroll(rememberScrollState())){
   body?.let{CodeBox(it,f.extension.ifEmpty{"текст"})}?:CircularProgressIndicator(color=Sky)
  }
  Spacer(Modifier.height(14.dp))
  Primary("Сохранить копию",icon=R.drawable.ic_download){save.launch(f.name)}
  TextButton({val path=f.relativeTo(dir).path;vm.updateDraft(vm.draft+if(vm.draft.isEmpty())"Изучи файл $path " else " $path ");vm.sheet="";vm.panel="";vm.tab=0},modifier=Modifier.align(Alignment.CenterHorizontally)){Text("Упомянуть в чате",color=Sky)}
 }
}

@Composable private fun CommandPreview(message:String){
 var expanded by remember(message){mutableStateOf(false)}
 var overflow by remember(message){mutableStateOf(false)}
 val label=if(expanded)"Свернуть" else "Показать полностью"
 val maxLines=if(LocalConfiguration.current.screenHeightDp<600)3 else 5
 Column(Modifier.fillMaxWidth().pane(Surface2,17).then(
  if(overflow)Modifier.clickable(role=Role.Button,onClickLabel=label,onClick=touch{expanded=!expanded}) else Modifier
 ).padding(14.dp)){
  if(overflow)Row(Modifier.fillMaxWidth().padding(bottom=9.dp),verticalAlignment=Alignment.CenterVertically){
   Text(label,Modifier.weight(1f),color=Sky,fontWeight=Medium,fontSize=14.sp)
   Glyph(R.drawable.ic_chevron_down,Sky,17,mod=Modifier.rotate(if(expanded)180f else 0f))
  }
  SelectionContainer{
   Text(message,Modifier.fillMaxWidth(),color=Ink,fontFamily=Mono,fontSize=13.sp,lineHeight=19.sp,
    maxLines=if(expanded)Int.MAX_VALUE else maxLines,overflow=if(expanded)TextOverflow.Clip else TextOverflow.Ellipsis,
    onTextLayout={if(!expanded)overflow=it.hasVisualOverflow||it.isLineEllipsized(it.lineCount-1)})
  }
 }
}

@Composable fun RequestSheet(vm:Pocket,j:JSONObject){
 val method=j.optString("method")
 val approve=j.optBoolean("approval")||j.optString("title").startsWith("Allow tool")
 fun respond(value:JSONObject)=vm.answer(value,j)
 val close:()->Unit={respond(json("cancelled" to true))}
 val msg=listOf(j.optString("title"),j.optString("message")).filter{it.isNotBlank()}.joinToString("\n")
 var seconds by remember{mutableLongStateOf(j.optLong("timeout",0)/1000)}
 LaunchedEffect(j){while(seconds>0){delay(1000);seconds--}}
 Sheet(vm,if(approve)"Запрос разрешения" else "Вопрос OMP",close){
  if(seconds>0)Text("До закрытия $seconds с",color=Muted,fontSize=13.sp)
  Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
   if(vm.runs.size>1)Text("Задача ${vm.activeRun?.slot} · ${vm.active.pretty}",color=Muted,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
   if(approve){
    if(msg.isNotBlank())CommandPreview(msg)
    Text("Проверьте команду целиком и пути. У процесса есть доступ к данным приложения и переменным окружения.",fontSize=13.sp,color=Muted,lineHeight=18.sp)
   }else if(msg.isNotBlank())SelectionContainer{Text(msg,Modifier.fillMaxWidth().pane(Surface2,15).padding(15.dp),fontSize=15.sp,lineHeight=21.sp,color=Ink)}
   when(method){
    "select"->j.optJSONArray("options").texts().forEach{option->
     val title=when{option=="Approve"->"Разрешить один раз";option=="Deny"->"Отклонить";option.startsWith("Approve ")&&option.endsWith(" for this session")->"Разрешить "+option.removePrefix("Approve ").removeSuffix(" for this session")+" на сеанс";else->option}
     Group(Surface2){Item(if(option=="Deny")R.drawable.ic_x else R.drawable.ic_arrow_right,title,tint=if(option=="Deny")Alarm else Ink,arrow=false){respond(json("value" to option))}}
    }
    "confirm"->{Primary("Подтвердить"){respond(json("confirmed" to true))};TextButton({respond(json("confirmed" to false))}){Text("Отказаться",color=Alarm)}}
    "input","editor"->{
     var s by remember{mutableStateOf(j.optString("prefill",j.optString("initialValue","")))}
     Field(s,j.optString("placeholder","Ответ"),password=j.optBoolean("secret"),lines=if(method=="editor")10 else 3){s=it}
     Primary("Ответить"){respond(json("value" to s))}
    }
    "form"->AgentForm(j.optString("html")){respond(json("data" to it))}
   }
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   TextButton({if(vm.pending===j)vm.activeRun?.deferred=true}){Text("Ответить позже",color=Sky)}
   TextButton(close){Text("Отмена",color=Muted)}
  }
 }
}

data class PromptControl(val key:String,val kind:String,val title:String,val choices:List<Pair<String,String>>,val initial:List<String>,val required:Boolean,val multiple:Boolean)
fun formFields(html:String):List<PromptControl>{
 val doc=Jsoup.parseBodyFragment(html.take(80000))
 val fields=doc.select("input[name],textarea[name],select[name]").filterNot{it.hasAttr("disabled")}.groupBy{it.attr("name")}
 return fields.mapNotNull{(key,els)->
  val nodes=els.filterNot{it.attr("type")=="hidden"}
  val el=nodes.firstOrNull()?:return@mapNotNull null
  val kind=if(el.tagName()=="input")el.attr("type").ifBlank{"text"} else el.tagName()
  if(kind in listOf("submit","reset","button"))return@mapNotNull null
  require(kind in listOf("text","email","url","number","range","radio","checkbox","select","textarea"))
  val opt=when(kind){"radio","checkbox"->nodes;"select"->el.select("option").filterNot{it.hasAttr("disabled")};else->emptyList()}
  fun label(e:org.jsoup.nodes.Element)=e.closest("label")?.text()?:doc.select("label[for]").firstOrNull{e.id().isNotEmpty()&&it.attr("for")==e.id()}?.text()
  fun value(e:org.jsoup.nodes.Element)=if(e.hasAttr("value"))e.attr("value") else if(e.tagName()=="option")e.text() else "on"
  val title=el.closest("fieldset")?.selectFirst("legend")?.text()?:if(kind in listOf("radio","checkbox"))key else label(el)?:el.attr("placeholder").ifBlank{key}
  val choices=opt.map{e->value(e) to (if(kind=="select")e.text() else label(e)?:value(e))}
  val initial=if(choices.isEmpty())listOf(if(kind=="textarea")el.text() else el.attr("value")) else opt.filter{it.hasAttr("checked")||it.hasAttr("selected")}.map{value(it)}
  PromptControl(key,kind,title,choices,initial,nodes.any{it.hasAttr("required")},opt.size>1&&(kind=="checkbox"||el.hasAttr("multiple")))
 }.also{require(it.size in 1..36)}
}
@Composable fun AgentForm(html:String,submit:(JSONObject)->Unit){
 val fields=remember(html){runCatching{formFields(html)}.getOrNull()}
 if(fields==null){Text("Форму нельзя показать. Отмените запрос и попросите агента задать вопрос текстом.",color=Alarm);return}
 val data=remember{mutableStateMapOf<String,List<String>>().apply{fields.forEach{put(it.key,it.initial)}}}
 for(f in fields){
  val sel=data[f.key].orEmpty()
  Text(f.title+if(f.required)" *" else "",fontSize=15.sp,color=Ink)
  if(f.choices.isNotEmpty()){
   FlowRow(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
    for((id,title)in f.choices)Tag(title,id in sel){
     data[f.key]=if(id in sel)sel-id else if(f.multiple)sel+id else listOf(id)
    }
   }
  }else Field(sel.firstOrNull().orEmpty(),"Ответ",lines=if(f.kind=="textarea")5 else 1){data[f.key]=listOf(it)}
 }
 val ok=fields.all{f->val v=data[f.key].orEmpty().firstOrNull().orEmpty()
  (!f.required||v.isNotBlank())&&(f.kind !in listOf("number","range")||v.isBlank()||v.toDoubleOrNull()?.isFinite()==true)}
 Primary("Отправить",ok){
  val obj=JSONObject()
  for(f in fields){
   val v=data[f.key].orEmpty()
   if(f.multiple)obj.put(f.key,JSONArray(v))
   else if(v.isNotEmpty())if(f.kind in listOf("number","range"))v[0].toDoubleOrNull()?.let{obj.put(f.key,it)} else obj.put(f.key,v[0])
  }
  submit(obj)
 }
}

