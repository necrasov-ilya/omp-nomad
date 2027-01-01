@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.*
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
private data class Mark(val key:String,val label:()->String,val icon:Int){val name get()=label()}
private val markGroups get()=listOf(bi("Основные","Basics"),bi("Разработка","Dev"),bi("Работа","Work"),bi("Творчество","Studio"),bi("Исследования","Research"),bi("Личное","Personal"))
private val ranges=listOf(0..5,6..17,18..29,30..41,42..53,54..65)
private val marks by lazy {listOf(
 Mark("folder",{bi("Папка","Folder")},R.drawable.ic_folder),Mark("book",{bi("Книга","Book")},R.drawable.ic_book_open),
 Mark("code",{bi("Код","Code")},R.drawable.ic_code_2),Mark("tasks",{bi("Задачи","Tasks")},R.drawable.ic_list_checks),
 Mark("globe",{bi("Мир","World")},R.drawable.ic_globe),Mark("star",{bi("Звезда","Star")},R.drawable.ic_star),
 Mark("code_xml",{bi("Разметка","Markup")},R.drawable.ic_code_xml),
 Mark("braces",{bi("Скрипт","Script")},R.drawable.ic_braces),
 Mark("file_code_2",{bi("Исходники","Source")},R.drawable.ic_file_code_2),
 Mark("folder_git_2",{bi("Репозиторий","Repository")},R.drawable.ic_folder_git_2),
 Mark("git_branch",{bi("Ветка","Branch")},R.drawable.ic_git_branch),
 Mark("terminal",{bi("Терминал","Terminal")},R.drawable.ic_terminal),
 Mark("cpu",{bi("Процессор","Processor")},R.drawable.ic_cpu),
 Mark("database",{bi("База","Database")},R.drawable.ic_database),
 Mark("server",{bi("Сервер","Server")},R.drawable.ic_server),
 Mark("network",{bi("Сеть","Network")},R.drawable.ic_network),
 Mark("cloud",{bi("Облако","Cloud")},R.drawable.ic_cloud),
 Mark("plug",{bi("Интеграции","Integrations")},R.drawable.ic_plug),
 Mark("archive",{bi("Архив","Archive")},R.drawable.ic_archive),
 Mark("files",{bi("Файлы","Files")},R.drawable.ic_files),
 Mark("file_text",{bi("Документы","Documents")},R.drawable.ic_file_text),
 Mark("inbox",{bi("Входящие","Inbox")},R.drawable.ic_inbox),
 Mark("paperclip",{bi("Вложения","Attachments")},R.drawable.ic_paperclip),
 Mark("pencil",{bi("Карандаш","Pencil")},R.drawable.ic_pencil),
 Mark("square_pen",{bi("Заметки","Notes")},R.drawable.ic_square_pen),
 Mark("save",{bi("Сохранение","Save")},R.drawable.ic_save),
 Mark("clock",{bi("Сроки","Deadlines")},R.drawable.ic_clock),
 Mark("history",{bi("История","History")},R.drawable.ic_history),
 Mark("pin",{bi("Важное","Important")},R.drawable.ic_pin),
 Mark("list_tree",{bi("План","Plan")},R.drawable.ic_list_tree),
 Mark("camera",{bi("Камера","Camera")},R.drawable.ic_camera),
 Mark("image",{bi("Фото","Photo")},R.drawable.ic_image),
 Mark("audio_lines",{bi("Аудио","Audio")},R.drawable.ic_audio_lines),
 Mark("mic",{bi("Запись","Recording")},R.drawable.ic_mic),
 Mark("volume_2",{bi("Звук","Sound")},R.drawable.ic_volume_2),
 Mark("type",{bi("Шрифт","Font")},R.drawable.ic_type),
 Mark("layers",{bi("Слои","Layers")},R.drawable.ic_layers),
 Mark("layout_grid",{bi("Макет","Layout")},R.drawable.ic_layout_grid),
 Mark("panels_top_left",{bi("Интерфейс","Interface")},R.drawable.ic_panels_top_left),
 Mark("sparkles",{bi("Идеи","Ideas")},R.drawable.ic_sparkles),
 Mark("eye",{bi("Просмотр","View")},R.drawable.ic_eye),
 Mark("scan_text",{bi("Сканирование","Scan")},R.drawable.ic_scan_text),
 Mark("brain",{bi("Мозг","Brain")},R.drawable.ic_brain),
 Mark("book_marked",{bi("Справочник","Reference")},R.drawable.ic_book_marked),
 Mark("activity",{bi("Анализ","Analysis")},R.drawable.ic_activity),
 Mark("search",{bi("Поиск","Search")},R.drawable.ic_search),
 Mark("filter",{bi("Фильтр","Filter")},R.drawable.ic_filter),
 Mark("circle_help",{bi("Вопросы","Questions")},R.drawable.ic_circle_help),
 Mark("monitor_smartphone",{bi("Устройства","Devices")},R.drawable.ic_monitor_smartphone),
 Mark("hard_drive",{bi("Диск","Drive")},R.drawable.ic_hard_drive),
 Mark("settings",{bi("Настройки","Settings")},R.drawable.ic_settings),
 Mark("wrench",{bi("Инструменты","Tools")},R.drawable.ic_wrench),
 Mark("zap",{bi("Энергия","Power")},R.drawable.ic_zap),
 Mark("box",{bi("Объект","Object")},R.drawable.ic_box),
 Mark("house",{bi("Дом","Home")},R.drawable.ic_house),
 Mark("user_round",{bi("Профиль","Profile")},R.drawable.ic_user_round),
 Mark("messages_square",{bi("Общение","Chat")},R.drawable.ic_messages_square),
 Mark("share_2",{bi("Обмен","Share")},R.drawable.ic_share_2),
 Mark("key_round",{bi("Ключ","Key")},R.drawable.ic_key_round),
 Mark("lock",{bi("Приватное","Private")},R.drawable.ic_lock),
 Mark("shield_check",{bi("Защита","Security")},R.drawable.ic_shield_check),
 Mark("battery_medium",{bi("Батарея","Battery")},R.drawable.ic_battery_medium),
 Mark("plug_zap",{bi("Питание","Charging")},R.drawable.ic_plug_zap),
 Mark("send",{bi("Отправка","Send")},R.drawable.ic_send),
 Mark("download",{bi("Загрузки","Downloads")},R.drawable.ic_download),
 Mark("keyboard",{bi("Клавиатура","Keyboard")},R.drawable.ic_keyboard)
)
}
private data class Tint(val key:String,val label:()->String,val dark:Color,val light:Color){val name get()=label()}
private val tints=listOf(
 Tint("neutral",{bi("Серый","Gray")},Color.Unspecified,Color.Unspecified),
 Tint("red",{bi("Красный","Red")},Color(0xFFFF776D),Color(0xFFBD3C34)),
 Tint("gold",{bi("Золотой","Gold")},Color(0xFFFFC266),Color(0xFF935600)),
 Tint("green",{bi("Зелёный","Green")},Color(0xFF55D8A5),Color(0xFF057557)),
 Tint("blue",{bi("Синий","Blue")},Color(0xFF79AEFF),Color(0xFF255FBA)),
 Tint("purple",{bi("Фиолетовый","Purple")},Color(0xFFBF90FF),Color(0xFF733AB8))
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
 Sheet(vm,if(old==null)bi("Новый проект","New project") else bi("Редактировать проект","Edit project")){
  Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
   Field(name,bi("Название проекта","Project name")){name=it.take(80)}
   if(duplicate)Text(stringResource(R.string.nav_duplicate_project),color=Alarm,fontSize=13.sp,lineHeight=18.sp,
    modifier=Modifier.padding(horizontal=6.dp))
   var category by rememberSaveable(old?.id){mutableIntStateOf(ranges.indexOfFirst{marks.indexOfFirst{m->m.key==icon} in it}.coerceAtLeast(0))}
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
    markGroups.forEachIndexed{i,label->
     Text(label,Modifier.clip(CircleShape).background(if(category==i)Surface2 else Color.Transparent)
      .clickable{category=i}.padding(10.dp,10.dp),color=if(category==i)Sky else Muted,fontSize=13.sp)
    }
   }
   key(category){Column{
   for(row in ranges[category].chunked(6))Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
    horizontalArrangement=Arrangement.SpaceEvenly){
    val ink=(tints.find{it.key==color}?:tints.first()).ink()
    for(mark in row.map(marks::get)){
     val selected=icon==mark.key
     SelectableCell(selected,Modifier.size(48.dp),Modifier.size(40.dp),rounded(13),
      if(selected)ink.copy(.15f) else Color.Transparent,onClick={icon=mark.key}){
      Glyph(mark.icon,if(selected)ink else Muted,21,mark.name)
     }
    }
   }
   }}
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
    horizontalArrangement=Arrangement.SpaceEvenly){
    for(tint in tints){
     val selected=color==tint.key
     val ink=tint.ink()
     SelectableCell(selected,Modifier.size(48.dp).semantics{contentDescription=tint.name},
      Modifier.size(26.dp),CircleShape,ink,onClick={color=tint.key}){
      if(selected)Glyph(R.drawable.ic_check,if(ink.luminance()<.4f)Color.White else Color.Black,16)
     }
    }
   }
   Primary(if(old==null)bi("Создать проект","Create project") else bi("Сохранить","Save"),title.isNotEmpty()&&!duplicate){vm.saveProject(title,icon,color)}
  }
 }
}

@Composable internal fun ProjectActions(vm:Pocket,p:Project,visible:Boolean,inProject:Boolean=false,close:()->Unit){
 var remove by remember(p.id){mutableStateOf(false)}
 var instructions by rememberSaveable(p.id){mutableStateOf(false)}
 ActionBubble(bi("Действия проекта","Project actions"),end=inProject,visible=visible,close=close){
  if(inProject)BubbleAction(R.drawable.ic_square_pen,bi("Новый чат в проекте","New chat in project")){
   close()
   vm.newProjectMessage()
  }
  BubbleAction(if(p.pinned)R.drawable.ic_pin_off else R.drawable.ic_pin,
   if(p.pinned)bi("Открепить проект","Unpin project") else bi("Закрепить проект","Pin project")){close();vm.toggleProjectPin(p.id)}
  BubbleAction(R.drawable.ic_pencil,bi("Редактировать проект","Edit project")){close();vm.editProject(p)}
  if(inProject){
   BubbleAction(R.drawable.ic_file_text,bi("Редактировать инструкции","Edit instructions")){close();instructions=true}
   BubbleAction(R.drawable.ic_house,bi("Добавить на главный экран","Add to Home screen")){close();vm.pinProjectShortcut(p)}
  }
  BubbleAction(R.drawable.ic_trash_2,bi("Удалить проект","Delete project"),Alarm){close();remove=true}
 }
 if(instructions)ProjectInstructions(vm,p){instructions=false}
 if(remove)Confirm(bi("Удалить проект?","Delete project?"),
  bi("Чаты, источники и файлы проекта «${p.name}» будут удалены с телефона. Отменить это действие нельзя.","Chats, sources and files in “${p.name}” will be deleted from this device. This cannot be undone."),
  bi("Удалить","Delete"),{remove=false}){remove=false;vm.removeProject(p)}
}

@Composable internal fun ProjectRow(title:String,detail:String,modifier:Modifier=Modifier,onClick:()->Unit,
 onHold:(()->Unit)?=null,leading:(@Composable ()->Unit)?=null,trailing:(@Composable ()->Unit)?=null){
 val pulse=rememberPulse()
 Row(modifier.fillMaxWidth().clip(rounded(15)).combinedClickable(
  role=Role.Button,onClick=touch(onClick),
  onLongClick=if(onHold==null)null else {{pulse(Pulse.Open);onHold()}},
  onLongClickLabel=if(onHold!=null)bi("Действия","Actions") else null)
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
   SelectableCell(active,Modifier.heightIn(min=48.dp),Modifier,CircleShape,
    if(active)Surface2 else Color.Transparent,role=Role.Tab,onClick={choose(i)}){
    Text(label,Modifier.padding(15.dp,10.dp),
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
   Round(R.drawable.ic_plus,bi("Новый проект","New project")){focus.clearFocus();vm.editProject(null)}
  }
  if(vm.projects.isEmpty()){
   Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Message(bi("Пока нет проектов","No projects yet")){EmptyAction(bi("Новый проект","New project")){vm.editProject(null)}}
   }
   return@Column
  }
  val dates=remember(vm.chats){vm.chats.groupBy{it.projectId}.mapValues{(_,rows)->rows.maxOf{it.time}}}
  val hasPins=vm.projects.any{it.pinned}
  LaunchedEffect(hasPins){if(!hasPins&&pinned){pinned=false;list.requestScrollToItem(0)}}
  val rows=remember(vm.projects,query,pinned,dates){
   vm.projects.filter{(!hasPins||!pinned||it.pinned)&&it.name.contains(query.trim(),ignoreCase=true)}
    .sortedWith(compareByDescending<Project>{it.pinned}.thenByDescending{dates[it.id]?:it.created})
  }
  val format=remember(Language.english){SimpleDateFormat(if(Language.english)"MMM d" else "d MMMM",if(Language.english)Locale.ENGLISH else Locale.forLanguageTag("ru"))}
  val move=LocalLook.current.motion==Motion.FULL
  androidx.compose.animation.AnimatedVisibility(hasPins,
   enter=if(move)expandVertically(tween(190))+fadeIn(tween(160)) else EnterTransition.None,
   exit=if(move)shrinkVertically(tween(160))+fadeOut(tween(120)) else ExitTransition.None){
   TabsRow(listOf(bi("Все","All"),bi("Закреплённые","Pinned")),if(pinned)1 else 0){pinned=it==1;list.requestScrollToItem(0)}
  }
  LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,contentPadding=PaddingValues(10.dp,10.dp)){
   if(rows.isEmpty())item{Message(if(query.isBlank())bi("Нет закреплённых проектов","No pinned projects") else bi("Ничего не найдено","No results"))}
   items(rows,key={it.id}){p->
    var menu by remember{mutableStateOf(false)}
    val date=dates[p.id]?:p.created
    val detail=remember(date,format){if(date>0)format.format(Date(date)) else ""}
    Box(if(move)Modifier.animateItem() else Modifier){
     ProjectRow(p.name,detail,onClick={focus.clearFocus();vm.openProject(p.id)},
      onHold={menu=true},leading={ProjectBadge(p)},trailing={
       if(p.pinned)Glyph(R.drawable.ic_pin,Muted,16,bi("Закреплено","Pinned"),Modifier.padding(end=7.dp))
      })
     ProjectActions(vm,p,menu){menu=false}
    }
   }
  }
  Box(Modifier.padding(14.dp,5.dp)){Field(query,bi("Поиск проектов","Search projects"),R.drawable.ic_search){query=it;list.requestScrollToItem(0)}}
 }
}

@Composable private fun ColumnScope.ProjectDetail(vm:Pocket,p:Project,dictate:()->Unit,addSources:()->Unit){
 var sources by rememberSaveable(p.id,vm.focusRequest){mutableStateOf(false)}
 val focus=LocalFocusManager.current
 val editing=vm.composingInProject&&vm.activeProjectId==p.id
 if(!editing||!vm.draftExpanded){
  Head(p.name,onBack={focus.clearFocus();if(vm.leaveProject())vm.projectPage=null}){
   var menu by remember{mutableStateOf(false)}
   Box{
    Round(R.drawable.ic_ellipsis_vertical,bi("Действия проекта","Project actions")){focus.clearFocus();menu=true}
    ProjectActions(vm,p,menu,inProject=true){menu=false}
   }
  }
  TabsRow(listOf(bi("Чаты","Chats"),bi("Источники","Sources")),if(sources)1 else 0){focus.clearFocus();sources=it==1}
  val composing=if(editing)vm.activeId else null
  val history=remember(vm.chats,p.id,composing){
   vm.chats.filter{it.projectId==p.id&&it.id!=composing}.sortedWith(compareByDescending<ThreadData>{it.pinned}.thenByDescending{it.time})
  }
  SectionContent(sources,Modifier.weight(1f)){showSources->
   when{
    showSources->ProjectSources(vm,p,addSources)
    history.isEmpty()->Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Message(bi("В проекте пока нет чатов","No chats in this project yet"))}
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
        if(run!=null)RunIndicator(run) else if(chat.pinned)Glyph(R.drawable.ic_pin,Muted,15,bi("Закреплено","Pinned"))
       })
       ActionBubble(bi("Действия чата","Chat actions"),visible=menu,close={menu=false}){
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
   Text(bi("Новый чат","New chat"),Modifier.weight(1f),fontSize=15.sp,color=Muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
   Glyph(R.drawable.ic_mic,Ink,19)
  }
 }
}
