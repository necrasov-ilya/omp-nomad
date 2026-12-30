package dev.nksv.omp

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*

@Composable fun ProjectEditor(vm:Pocket){
 val old=vm.editingProject
 var name by rememberSaveable(old?.id){mutableStateOf(old?.name.orEmpty())}
 val title=name.trim()
 val duplicate=vm.projects.any{it.id!=old?.id&&it.name.equals(title,true)}
 Sheet(vm,if(old==null)"Новый проект" else "Название проекта"){
  Field(name,"Название проекта",R.drawable.ic_folder){name=it.take(80)}
  Text(when{
   duplicate->stringResource(R.string.nav_duplicate_project)
   old==null->"У чатов проекта общая папка и отдельная история."
   else->"Имя изменится во всех чатах проекта."
  },color=if(duplicate)Alarm else Muted,fontSize=14.sp,lineHeight=20.sp,modifier=Modifier.padding(6.dp,15.dp))
  Primary(if(old==null)"Создать проект" else "Сохранить",title.isNotEmpty()&&!duplicate){vm.saveProject(title)}
 }
}

@Composable fun Projects(vm:Pocket,drawer:()->Unit){
 val selected=vm.projects.find{it.id==vm.projectPage}
 fun edit(project:Project?){vm.editingProject=project;vm.sheet=PocketSheet.Project}
 Column(Modifier.fillMaxSize()){
  if(selected==null){
   Head(stringResource(R.string.nav_projects),R.drawable.ic_panel_left,drawer)
   if(vm.projects.isEmpty())Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Glyph(R.drawable.ic_folder_open,Sky,54)
    Message("Первый проект","Объедините чаты в одной папке. В новом диалоге OMP увидит файлы предыдущего.")
    Box(Modifier.widthIn(max=300.dp)){Primary("Новый проект",icon=R.drawable.ic_folder_plus){edit(null)}}
   }else{
    val groups=remember(vm.chats){vm.chats.groupBy{it.projectId}}
    val ordered=remember(vm.projects,groups){vm.projects.sortedByDescending{groups[it.id]?.firstOrNull()?.time?:0}}
    LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
     items(ordered,key={it.id}){p->
      val chats=groups[p.id].orEmpty()
      Group{Item(R.drawable.ic_folder,p.name,chats.firstOrNull()?.pretty?:"Нет чатов",extra=chats.size.toString()){vm.projectPage=p.id}}
     }
    }
    Box(Modifier.padding(18.dp,8.dp)){Primary("Новый проект",icon=R.drawable.ic_folder_plus){edit(null)}}
   }
  }else key(selected.id){
   var remove by remember{mutableStateOf(false)}
   Head(selected.name,onBack={vm.projectPage=null}){Round(R.drawable.ic_pencil,"Переименовать проект"){edit(selected)}}
   val history=remember(vm.chats,selected.id){vm.chats.filter{it.projectId==selected.id}.sortedByDescending{it.pinned}}
   LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(horizontal=18.dp,vertical=10.dp)){
    item{
     Group{Item(R.drawable.ic_folder_open,"Файлы проекта","Общие для всех чатов"){
      if(vm.active.projectId!=selected.id)vm.newChat(selected.id)
      if(vm.active.projectId==selected.id){vm.tab=Tabs.Projects;vm.panel=PocketPanel.Files}
     }}
     Section("Чаты")
    }
    if(history.isEmpty())item{Message("Нет переписки","Отправьте сообщение в новом чате проекта.")}
    items(history,key={it.id}){chat->
     Item(if(chat.pinned)R.drawable.ic_pin else R.drawable.ic_message_square,chat.pretty,
      extra=vm.runs[chat.id]?.label.orEmpty()){vm.open(chat)}
    }
    if(!vm.workspaceBusy(selected.id)&&!vm.importing)item{
     Spacer(Modifier.height(22.dp))
     Item(R.drawable.ic_trash_2,"Удалить проект",tint=Alarm,arrow=false){remove=true}
    }
   }
   Box(Modifier.padding(18.dp,8.dp)){Primary("Новый чат",icon=R.drawable.ic_square_pen){vm.newChat(selected.id)}}
   if(remove)Confirm("Удалить проект?","Все чаты и файлы проекта «${selected.name}» будут удалены с телефона. Отменить это действие нельзя.","Удалить",{remove=false}){vm.removeProject(selected)}
  }
 }
}
