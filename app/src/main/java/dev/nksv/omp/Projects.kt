package dev.nksv.omp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*

@Composable fun ProjectEditor(vm:Pocket){
 val old=vm.editingProject
 var name by remember(old){mutableStateOf(old?.name.orEmpty())}
 Sheet(vm,if(old==null)"Новый проект" else "Название проекта"){
  Field(name,"Название проекта",R.drawable.ic_folder){name=it.take(80)}
  Text(if(old==null)"У чатов проекта общая папка и отдельная история." else "Имя изменится во всех чатах проекта.",
   color=Muted,fontSize=14.sp,lineHeight=20.sp,modifier=Modifier.padding(6.dp,15.dp))
  Primary(if(old==null)"Создать проект" else "Сохранить",name.isNotBlank()){vm.saveProject(name)}
 }
}

@Composable fun Projects(vm:Pocket,drawer:()->Unit){
 val selected=vm.projects.find{it.id==vm.projectPage}
 fun edit(project:Project?){vm.editingProject=project;vm.sheet="project"}
 Column(Modifier.fillMaxSize()){
  if(selected==null){
   Head("Проекты",R.drawable.ic_align_left,drawer){Round(R.drawable.ic_plus,"Добавить проект"){edit(null)}}
   if(vm.projects.isEmpty())Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Glyph(R.drawable.ic_folder_open,Sky,54)
    Message("Первый проект","Объедините чаты в одной папке. В новом диалоге OMP увидит файлы предыдущего.")
    Box(Modifier.widthIn(max=300.dp)){Primary("Новый проект",icon=R.drawable.ic_folder_plus){edit(null)}}
   }else{
    val groups=remember(vm.chats){vm.chats.groupBy{it.projectId}}
    LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
     items(vm.projects.sortedByDescending{groups[it.id]?.firstOrNull()?.time?:0},key={it.id}){p->
      val chats=groups[p.id].orEmpty()
      Group{Item(R.drawable.ic_folder,p.name,chats.firstOrNull()?.pretty?:"Нет чатов",extra=chats.size.toString()){vm.projectPage=p.id}}
     }
    }
    Box(Modifier.padding(18.dp,8.dp)){Primary("Новый проект",icon=R.drawable.ic_folder_plus){edit(null)}}
   }
  }else key(selected.id){
   var remove by remember{mutableStateOf(false)}
   Head(selected.name,onBack={vm.projectPage=null}){Round(R.drawable.ic_pencil,"Переименовать проект"){edit(selected)}}
   val history=vm.chats.filter{it.projectId==selected.id}.sortedByDescending{it.pinned}
   LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(horizontal=18.dp,vertical=10.dp)){
    item{
     Group{Item(R.drawable.ic_folder_open,"Файлы проекта","Общие для всех чатов"){
      if(vm.active.projectId!=selected.id)vm.newChat(selected.id)
      if(vm.active.projectId==selected.id){vm.tab=3;vm.panel="files"}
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
