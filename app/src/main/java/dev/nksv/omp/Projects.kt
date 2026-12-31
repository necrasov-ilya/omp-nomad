@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Store stable keys rather than resource IDs, which change between builds.
private data class Mark(val key:String,val name:String,val icon:Int)
private val marks=listOf(
 Mark("folder","Папка",R.drawable.ic_folder),Mark("book","Книга",R.drawable.ic_book_open),
 Mark("code","Код",R.drawable.ic_code_2),Mark("tasks","Задачи",R.drawable.ic_list_checks),
 Mark("globe","Мир",R.drawable.ic_globe),Mark("star","Звезда",R.drawable.ic_star)
)
private data class Tint(val key:String,val name:String,val dark:Color,val light:Color)
private val tints=listOf(
 Tint("neutral","Серый",Color.Unspecified,Color.Unspecified),
 Tint("red","Красный",Color(0xFFFF776D),Color(0xFFBD3C34)),
 Tint("gold","Золотой",Color(0xFFFFC266),Color(0xFF935600)),
 Tint("green","Зелёный",Color(0xFF55D8A5),Color(0xFF057557)),
 Tint("blue","Синий",Color(0xFF79AEFF),Color(0xFF255FBA)),
 Tint("purple","Фиолетовый",Color(0xFFBF90FF),Color(0xFF733AB8))
)
internal val Project.badgeIcon get()=(marks.find{it.key==icon}?:marks.first()).icon
internal val Project.badgeTint get()=(tints.find{it.key==color}?:tints.first()).dark

@Composable private fun Tint.ink()=when{
 dark==Color.Unspecified->Ink
 Ground.luminance()<.5f->dark
 else->light
}
@Composable internal fun ProjectBadge(p:Project,small:Boolean=false){
 val tint=tints.find{it.key==p.color}?:tints.first()
 val ink=tint.ink()
 if(small)Glyph(p.badgeIcon,ink,18)
 else Box(Modifier.size(44.dp).clip(rounded(13))
  .background(if(tint==tints.first())Surface2 else ink.copy(.15f).compositeOver(Ground)),
  contentAlignment=Alignment.Center){Glyph(p.badgeIcon,ink,21)}
}

private fun Pocket.editProject(p:Project?){
 editingProject=p
 sheet=PocketSheet.Project
}
@Composable fun ProjectEditor(vm:Pocket){
 val old=vm.editingProject
 var name by rememberSaveable(old?.id){mutableStateOf(old?.name.orEmpty())}
 var icon by rememberSaveable(old?.id){mutableStateOf(old?.icon?:marks.first().key)}
 var color by rememberSaveable(old?.id){mutableStateOf(old?.color?:tints.first().key)}
 val title=name.trim()
 val duplicate=vm.projects.any{it.id!=old?.id&&it.name.equals(title,true)}
 Sheet(vm,if(old==null)"Новый проект" else "Редактировать проект"){
  Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
   Field(name,"Название проекта"){name=it.take(80)}
   if(duplicate)Text(stringResource(R.string.nav_duplicate_project),color=Alarm,fontSize=13.sp,lineHeight=18.sp,
    modifier=Modifier.padding(horizontal=6.dp))
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
    horizontalArrangement=Arrangement.SpaceEvenly){
    val ink=(tints.find{it.key==color}?:tints.first()).ink()
    for(mark in marks){
     val selected=icon==mark.key
     Box(Modifier.size(48.dp).clip(rounded(15))
      .selectable(selected,role=Role.RadioButton,onClick=touch{icon=mark.key}),contentAlignment=Alignment.Center){
      Box(Modifier.size(40.dp).clip(rounded(13)).background(if(selected)ink.copy(.15f) else Color.Transparent),
       contentAlignment=Alignment.Center){Glyph(mark.icon,if(selected)ink else Muted,21,mark.name)}
     }
    }
   }
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
    horizontalArrangement=Arrangement.SpaceEvenly){
    for(tint in tints){
     val selected=color==tint.key
     val ink=tint.ink()
     Box(Modifier.size(48.dp).clip(CircleShape).semantics{contentDescription=tint.name}
      .selectable(selected,role=Role.RadioButton,onClick=touch{color=tint.key}),contentAlignment=Alignment.Center){
      Box(Modifier.size(26.dp).background(ink,CircleShape),contentAlignment=Alignment.Center){
       if(selected)Glyph(R.drawable.ic_check,if(ink.luminance()<.4f)Color.White else Color.Black,16)
      }
     }
    }
   }
   Primary(if(old==null)"Создать проект" else "Сохранить",title.isNotEmpty()&&!duplicate){vm.saveProject(title,icon,color)}
  }
 }
}

@Composable internal fun ProjectActions(vm:Pocket,p:Project,visible:Boolean,inProject:Boolean=false,close:()->Unit){
 var remove by remember(p.id){mutableStateOf(false)}
 var instructions by rememberSaveable(p.id){mutableStateOf(false)}
 ActionBubble("Действия проекта",end=inProject,visible=visible,close=close){
  if(inProject)BubbleAction(R.drawable.ic_square_pen,"Новый чат в проекте"){
   close()
   vm.newProjectMessage()
  }
  BubbleAction(if(p.pinned)R.drawable.ic_pin_off else R.drawable.ic_pin,
   if(p.pinned)"Открепить проект" else "Закрепить проект"){close();vm.toggleProjectPin(p.id)}
  BubbleAction(R.drawable.ic_pencil,"Редактировать проект"){close();vm.editProject(p)}
  if(inProject){
   BubbleAction(R.drawable.ic_file_text,"Редактировать инструкции"){close();instructions=true}
   BubbleAction(R.drawable.ic_house,"Добавить на главный экран"){close();vm.pinProjectShortcut(p)}
  }
  BubbleAction(R.drawable.ic_trash_2,"Удалить проект",Alarm){close();remove=true}
 }
 if(instructions)ProjectInstructions(vm,p){instructions=false}
 if(remove)Confirm("Удалить проект?",
  "Чаты, источники и файлы проекта «${p.name}» будут удалены с телефона. Отменить это действие нельзя.",
  "Удалить",{remove=false}){remove=false;vm.removeProject(p)}
}

@Composable internal fun ProjectRow(title:String,detail:String,modifier:Modifier=Modifier,onClick:()->Unit,
 onHold:(()->Unit)?=null,leading:(@Composable ()->Unit)?=null,trailing:(@Composable ()->Unit)?=null){
 val pulse=rememberPulse()
 Row(modifier.fillMaxWidth().clip(rounded(15)).combinedClickable(
  role=Role.Button,onClick=touch(onClick),
  onLongClick=if(onHold==null)null else {{pulse(Pulse.Open);onHold()}},
  onLongClickLabel=if(onHold!=null)"Действия" else null)
  .heightIn(min=60.dp).padding(horizontal=6.dp,vertical=8.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
  leading?.invoke()
  Column(Modifier.weight(1f)){
   Text(title,color=Ink,fontSize=15.sp,lineHeight=21.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   if(detail.isNotBlank())Text(detail,color=Muted,fontSize=13.sp,lineHeight=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
  }
  trailing?.invoke()
 }
}

@Composable private fun TabsRow(labels:List<String>,selection:Int,choose:(Int)->Unit){
 Row(Modifier.fillMaxWidth().padding(horizontal=13.dp).horizontalScroll(rememberScrollState()).selectableGroup(),
  horizontalArrangement=Arrangement.spacedBy(5.dp)){
  labels.forEachIndexed{i,label->
   val active=selection==i
   Box(Modifier.heightIn(min=48.dp).clip(CircleShape).selectable(active,role=Role.Tab,onClick=touch{choose(i)}),
    contentAlignment=Alignment.Center){
    Text(label,Modifier.background(if(active)Surface2 else Color.Transparent,CircleShape).padding(15.dp,10.dp),
     fontSize=14.sp,lineHeight=19.sp,color=if(active)Ink else Muted,fontWeight=if(active)Medium else null)
   }
  }
 }
}

@Composable fun Projects(vm:Pocket,drawer:()->Unit,addSources:(String)->Unit,projectId:String?,dictate:()->Unit,settled:Boolean){
 if(projectId!=null){
  val p=vm.projects.find{it.id==projectId}?:return
  // The outgoing conversation still uses active until both layers have settled.
  LaunchedEffect(p.id,settled,vm.composingInProject){
   if(settled&&!vm.composingInProject)vm.prepareProjectInput(p.id)
  }
  ChatLayout(vm){ProjectDetail(vm,p,dictate){addSources(p.id)}}
  return
 }
 var query by rememberSaveable{mutableStateOf("")}
 var pinned by rememberSaveable{mutableStateOf(false)}
 val list=rememberLazyListState()
 val focus=LocalFocusManager.current
 Column(Modifier.fillMaxSize()){
  Head(stringResource(R.string.nav_projects),R.drawable.ic_panel_left,drawer){
   Round(R.drawable.ic_plus,"Новый проект"){focus.clearFocus();vm.editProject(null)}
  }
  if(vm.projects.isEmpty()){
   Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Message("Пока нет проектов"){EmptyAction("Новый проект"){vm.editProject(null)}}
   }
   return@Column
  }
  val dates=remember(vm.chats){vm.chats.groupBy{it.projectId}.mapValues{(_,rows)->rows.maxOf{it.time}}}
  val rows=remember(vm.projects,query,pinned,dates){
   vm.projects.filter{(!pinned||it.pinned)&&it.name.contains(query.trim(),ignoreCase=true)}
    .sortedWith(compareByDescending<Project>{it.pinned}.thenByDescending{dates[it.id]?:it.created})
  }
  val format=remember{SimpleDateFormat("d MMMM",Locale.forLanguageTag("ru"))}
  TabsRow(listOf("Все","Закреплённые"),if(pinned)1 else 0){pinned=it==1;list.requestScrollToItem(0)}
  LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,contentPadding=PaddingValues(10.dp,10.dp)){
   if(rows.isEmpty())item{Message(if(query.isBlank())"Нет закреплённых проектов" else "Ничего не найдено")}
   items(rows,key={it.id}){p->
    var menu by remember{mutableStateOf(false)}
    val date=dates[p.id]?:p.created
    Box{
     ProjectRow(p.name,if(date>0)format.format(Date(date)) else "",onClick={focus.clearFocus();vm.openProject(p.id)},
      onHold={menu=true},leading={ProjectBadge(p)},trailing={
       if(p.pinned)Glyph(R.drawable.ic_pin,Muted,16,"Закреплено",Modifier.padding(end=7.dp))
      })
     ProjectActions(vm,p,menu){menu=false}
    }
   }
  }
  Box(Modifier.padding(14.dp,5.dp)){Field(query,"Поиск проектов",R.drawable.ic_search){query=it;list.requestScrollToItem(0)}}
 }
}

@Composable private fun ColumnScope.ProjectDetail(vm:Pocket,p:Project,dictate:()->Unit,addSources:()->Unit){
 var sources by rememberSaveable(p.id,vm.focusRequest){mutableStateOf(false)}
 val focus=LocalFocusManager.current
 val editing=vm.composingInProject&&vm.active.projectId==p.id
 if(!editing||!vm.draftExpanded){
  Head(p.name,onBack={focus.clearFocus();if(vm.leaveProject())vm.projectPage=null}){
   var menu by remember{mutableStateOf(false)}
   Box{
    Round(R.drawable.ic_ellipsis_vertical,"Действия проекта"){focus.clearFocus();menu=true}
    ProjectActions(vm,p,menu,inProject=true){menu=false}
   }
  }
  TabsRow(listOf("Чаты","Источники"),if(sources)1 else 0){focus.clearFocus();sources=it==1}
  val composing=if(editing)vm.active.id else null
  val history=remember(vm.chats,p.id,composing){
   vm.chats.filter{it.projectId==p.id&&it.id!=composing}.sortedWith(compareByDescending<ThreadData>{it.pinned}.thenByDescending{it.time})
  }
  SectionContent(sources,Modifier.weight(1f)){showSources->
   when{
    showSources->ProjectSources(vm,p,addSources)
    history.isEmpty()->Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Message("В проекте пока нет чатов")}
    else->LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(14.dp,9.dp)){
     items(history,key={it.id}){chat->
      var menu by remember{mutableStateOf(false)}
      var rename by remember{mutableStateOf(false)}
      val preview=remember(chat){
       chat.lines.lastOrNull{it.body.isNotBlank()}?.body?.take(200)?.replace('\n',' ')?.trim().orEmpty()
      }
      Box{
       ProjectRow(chat.pretty,preview,onClick={vm.openProjectChat(p.id,chat)},onHold={menu=true},trailing={
        val run=vm.runs[chat.id]
        if(run!=null)RunIndicator(run) else if(chat.pinned)Glyph(R.drawable.ic_pin,Muted,15,"Закреплено")
       })
       ActionBubble("Действия чата",visible=menu,close={menu=false}){
        ManageChat(vm,chat,{menu=false},{rename=true})
       }
       if(rename)Rename(vm,chat){rename=false}
      }
     }
    }
   }
  }
 }
 if(editing)Composer(vm,dictate,compact=true,project=true)
 else{
  // Preserve the collapsed shape on both sides of the slide without attaching
  // a second text editor to the conversation that is still leaving the screen.
  Row(Modifier.padding(11.dp,4.dp).fillMaxWidth().pane(Surface2,24).height(48.dp)
   .padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically){
   Glyph(R.drawable.ic_plus,Ink,20)
   Text("Новый чат",Modifier.weight(1f),fontSize=15.sp,color=Muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
   Glyph(R.drawable.ic_mic,Ink,19)
  }
 }
}
