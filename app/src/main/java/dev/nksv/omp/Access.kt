package dev.nksv.omp

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import org.json.JSONArray
import org.json.JSONObject

enum class Approval(val label:String,val mode:String,val explanation:String){
 Manual("Вручную","always-ask","Чтение без запроса. Для записи, правок и команд OMP спросит разрешение."),
 Automatic("Авто","write","OMP может править файлы и выполнять простые команды просмотра. Для остальных команд потребуется ответ."),
 Full("Полный","yolo","OMP может менять и удалять файлы, запускать программы и обращаться к сети без подтверждения.")
}

// Match complete simple commands with OMP's own shell parser, never the truncated RPC dialog text.
private val inspectionCommands=listOf("pwd","ls","ls -l","ls -a","ls -la","ls -al","ls -lh","date","uname -a","whoami","git --version","git rev-parse --show-toplevel")

data class Access(val editing:Boolean,val approval:Approval,val advanced:Boolean,val memory:Boolean,val search:SearchRoute?=null){
 val mode get()=if(editing)approval else Approval.Manual
 val enableMemory get()=editing&&memory
 val enableAgents get()=editing&&advanced
 fun tools(extra:List<String>)=buildList{
  addAll(listOf("read","grep","glob","ask","todo"))
  if(search!=null)add("web_search")
  if(editing){
   addAll(listOf("write","edit","bash"))
   if(enableAgents)addAll(listOf("task","wait","eval"))
   if(enableMemory)addAll(listOf("recall","retain","reflect","memory_edit"))
   addAll(extra)
  }
 }
 fun overlay(workspaceId:String,model:String):JSONObject{
  val rules=JSONArray()
  if(mode==Approval.Automatic)inspectionCommands.forEach{rules.put(json("match" to it,"approval" to "allow"))}
  if(mode!=Approval.Full)rules.put(json("match" to "*","approval" to "prompt"))
  val tools=json("commands" to false)
  if(mode!=Approval.Full){
   tools.put("restrictedFolders",JSONArray(listOf("/home","/opt/pocket-agent","/etc","/usr","/bin","/work/.omp","/work/.git")))
   val policies=json("eval" to "prompt","task" to "prompt")
   if(mode==Approval.Manual){policies.put("write","prompt");policies.put("edit","prompt")}
   tools.put("approval",policies)
  }
  return json(
   "tools" to tools,
   "bash" to json("patterns" to rules,"allowCompoundCommands" to false),
   "eval" to json("py" to false,"js" to enableAgents),
   "todo" to json("enabled" to true),
   "web_search" to json("enabled" to (search!=null)),
   "memory" to json("backend" to if(enableMemory)"mnemopi" else "off"),
   "mcp" to json("enableProjectConfig" to false)
  ).apply{
   if(enableMemory){
    // PRoot presents every directory as /work. Default cwd scoping would mix projects.
    put("mnemopi",json("dbPath" to "/home/pocket/memory/$workspaceId/notes.db","scoping" to "global",
     "bank" to workspaceId,"noEmbeddings" to true,"llmMode" to "none","retainEveryNTurns" to 1,
     "autoRecall" to true,"autoRetain" to true))
   }
   if(enableAgents)put("modelRoles",json("task" to model,"smol" to model,"slow" to model,"judge" to model))
   search?.configure(this)
  }
 }
}

@Composable fun AccessSheet(vm:Pocket){
 var confirm by remember{mutableStateOf(false)}
 Sheet(vm,"Доступ к командам"){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Item(R.drawable.ic_file_code_2,"Изменения и команды","При выключении доступно только чтение",toggle=vm.editing){vm.toggle("editing",!vm.editing)}
   if(vm.editing){
    Spacer(Modifier.height(16.dp))
    ChoiceBar(Approval.entries.map{it.label},vm.approval.ordinal){index->
     val mode=Approval.entries[index]
     if(mode==Approval.Full&&vm.approval!=mode)confirm=true else vm.setAccess(mode)
    }
    Text(vm.approval.explanation,Modifier.padding(6.dp,14.dp),fontSize=15.sp,lineHeight=21.sp,color=if(vm.approval==Approval.Full)Alarm else Ink)
    if(vm.approval==Approval.Automatic){
     var expanded by remember{mutableStateOf(false)}
     TextButton(onClick={expanded=!expanded}){
      Text(if(expanded)stringResource(R.string.nav_hide_commands) else stringResource(R.string.nav_show_commands,inspectionCommands.size))
     }
     if(expanded)Group{
      Text(inspectionCommands.joinToString("\n"),Modifier.padding(14.dp),fontFamily=Mono,fontSize=14.sp,lineHeight=21.sp,color=Ink)
     }
     Text(stringResource(R.string.nav_commands_hint),Modifier.padding(6.dp,4.dp),fontSize=13.sp,lineHeight=19.sp,color=Muted)
    }
   }
   Text("Настройка действует со следующего запроса во всех чатах. Рабочая папка не изолирует процесс от данных приложения.",Modifier.padding(6.dp,12.dp),fontSize=13.sp,lineHeight=19.sp,color=Muted)
  }
  if(confirm)Confirm("Разрешить полный доступ?","Команды получат доступ к файлам других проектов и окружению с ключом модели. Включайте только для доверенных задач.","Разрешить",{confirm=false}){vm.setAccess(Approval.Full);confirm=false}
 }
}

@Composable fun RuntimeOptions(vm:Pocket){
 val prefs=vm.features.prefs
 Section("Инструменты")
 Group{
  Item(R.drawable.ic_database,"Память OMP","Mnemopi подбирает для модели записи из чатов этой папки.",
   toggle=vm.nativeMemory){vm.toggle("nativeMemory",!vm.nativeMemory)}
  Rule()
  Item(R.drawable.ic_git_branch,"Субагенты и JavaScript","Параллельные задачи и eval. Субагенты расходуют токены.",
   toggle=vm.advancedTools){vm.toggle("advanced",!vm.advancedTools)}
  Rule()
  Item(R.drawable.ic_book_open,"Рабочая тетрадь","До 16 КиБ заметок при смене окна контекста.",
   toggle=prefs.notebook){vm.features.update(prefs.copy(notebook=!prefs.notebook))}
 }
 if(!vm.editing||prefs.notebook)Text(
  if(!vm.editing)"В режиме чтения эти инструменты приостановлены."
  else "Тетрадь позволяет сменить окно даже при выключенном автосжатии.",
  Modifier.padding(horizontal=5.dp,vertical=8.dp),fontSize=12.5.sp,lineHeight=17.sp,color=Muted)
}
