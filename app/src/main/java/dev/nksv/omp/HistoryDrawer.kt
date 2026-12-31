@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

internal data class HistoryMatch(val chat:ThreadData,val project:String?,val excerpt:String?=null)

internal suspend fun historyMatches(chats:List<ThreadData>,projects:Map<String,String>,query:String):List<HistoryMatch>{
 val term=query.trim()
 return buildList{
  for(chat in chats){
   currentCoroutineContext().ensureActive()
   val project=projects[chat.projectId]
   if(term.isEmpty()||chat.pretty.contains(term,true)||project?.contains(term,true)==true){
    add(HistoryMatch(chat,project))
    continue
   }
   for(line in chat.lines.asReversed()){
    currentCoroutineContext().ensureActive()
    val text=line.body
    val at=text.indexOf(term,ignoreCase=true)
    if(at<0)continue
    val start=(at-24).coerceAtLeast(0)
    val end=minOf(text.length,at+80)
    add(HistoryMatch(chat,project,(if(start>0)"…" else "")+text.substring(start,end).replace('\n',' ').trim()))
    break
   }
  }
 }
}

@Composable internal fun HistoryDrawer(vm:Pocket,visible:Boolean,close:()->Unit){
 var query by remember(visible){mutableStateOf("")}
 var searching by remember(visible){mutableStateOf(false)}
 var menuId by remember(visible,query){mutableStateOf<String?>(null)}
 val term=query.trim()
 val chats=if(visible)vm.chats else emptyList()
 val projects=remember(vm.projects){vm.projects.associate{it.id to it.name}}
 val matches=if(term.isEmpty())remember(chats,projects){chats.map{HistoryMatch(it,projects[it.projectId])}}
 else key(term){
  produceState<List<HistoryMatch>?>(null,chats,projects){
   // Search complete messages only after typing pauses, off the UI thread.
   delay(150)
   value=withContext(Dispatchers.Default){historyMatches(chats,projects,term)}
  }.value
 }
 val sections=remember(matches){matches?.partition{it.chat.pinned}}
 val pinned=remember(vm.projects,searching){if(searching)emptyList() else vm.projects.filter{it.pinned}}
 val scroll=rememberLazyListState()
 LaunchedEffect(searching,term){scroll.scrollToItem(0)}
 val semantics=if(visible)Modifier else Modifier.clearAndSetSemantics{}
 ModalDrawerSheet(Modifier.widthIn(max=420.dp).fillMaxWidth(.82f).then(semantics),drawerContainerColor=Panel,
  drawerShape=RoundedCornerShape(topEnd=19.dp,bottomEnd=19.dp)){
  Column(Modifier.fillMaxSize().padding(horizontal=14.dp).imePadding()){
   Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
    horizontalArrangement=Arrangement.spacedBy(6.dp)){
    if(searching){
     val focus=remember{FocusRequester()}
     Round(R.drawable.ic_arrow_left,stringResource(R.string.nav_back_to_history)){query="";searching=false}
     Box(Modifier.weight(1f).focusRequester(focus)){
      Field(query,stringResource(R.string.nav_search_hint)){query=it}
     }
     LaunchedEffect(Unit){focus.requestFocus()}
    }else{
     Row(Modifier.weight(1f).pane(Surface2,25).clickable(role=Role.Button,onClick=touch{searching=true})
      .heightIn(min=48.dp).padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically,
      horizontalArrangement=Arrangement.spacedBy(10.dp)){
      Glyph(R.drawable.ic_search,Muted,17)
      Text(stringResource(R.string.nav_search_chat),color=Muted,fontSize=14.sp)
     }
     Round(R.drawable.ic_x,stringResource(R.string.nav_close_drawer),Color.Transparent,Ink,48,20,close)
    }
   }
   LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll){
    if(!searching)item{DrawerDestinations(vm,close)}
    if(pinned.isNotEmpty()){
     item{DrawerHeading(R.string.nav_pinned)}
     items(pinned,key={"project."+it.id}){p->
      PinnedProject(vm,p,close)
     }
    }
    if(sections==null)item{
     Text(stringResource(R.string.nav_search_busy),color=Muted,fontSize=14.sp,modifier=Modifier.padding(14.dp).semantics{liveRegion=LiveRegionMode.Polite})
    }else if(sections.first.isEmpty()&&sections.second.isEmpty()&&pinned.isEmpty()){
     if(visible)item{
      Box(Modifier.semantics{liveRegion=LiveRegionMode.Polite}){
       Message(stringResource(if(term.isEmpty())R.string.nav_history_empty else R.string.nav_no_matches))
      }
     }
    }else{
     for((title,rows) in listOf(R.string.nav_pinned to sections.first,R.string.nav_chats to sections.second)){
      if(rows.isEmpty())continue
      if(title!=R.string.nav_pinned||pinned.isEmpty())item{DrawerHeading(title)}
      items(rows,key={it.chat.id}){match->HistoryRow(vm,match,term,close,menuId){menuId=it}}
     }
    }
   }
   if(!searching)Box(Modifier.padding(vertical=6.dp)){
    Primary(stringResource(R.string.nav_new_chat),icon=R.drawable.ic_square_pen){
     if(vm.importing)vm.toast(vm.ctx.getString(R.string.import_wait))
     else{vm.newChat(null);close()}
    }
   }
  }
 }
}

@Composable private fun selection(active:Boolean)=if(active)
 Ink.copy(alpha=if(LocalLook.current.highContrast).14f else .075f).compositeOver(Panel) else Color.Transparent

@Composable private fun DrawerHeading(title:Int){
 Text(stringResource(title),fontWeight=Medium,color=Muted,fontSize=13.sp,
  modifier=Modifier.padding(start=12.dp,top=15.dp,bottom=6.dp).semantics{heading()})
}

@Composable private fun PinnedProject(vm:Pocket,p:Project,close:()->Unit){
 var menu by remember{mutableStateOf(false)}
 val active=vm.tab==Tabs.Projects&&vm.projectPage==p.id&&vm.panel==PocketPanel.None
 val pulse=rememberPulse()
 Box(Modifier.fillMaxWidth()){
  Box(Modifier.fillMaxWidth().clip(CircleShape).semantics{selected=active}
   .combinedClickable(role=Role.Button,onClick=touch{vm.openProject(p.id);close()},
    onLongClickLabel="Действия проекта",onLongClick={pulse(Pulse.Open);menu=true})
   .heightIn(min=48.dp),contentAlignment=Alignment.Center){
   Row(Modifier.fillMaxWidth().background(selection(menu||active),CircleShape).heightIn(min=38.dp)
    .padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,
    horizontalArrangement=Arrangement.spacedBy(10.dp)){
    ProjectBadge(p,small=true)
    Text(p.name,color=Ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   }
  }
  ProjectActions(vm,p,menu){menu=false}
 }
}

@Composable private fun DrawerDestinations(vm:Pocket,close:()->Unit){
 Column(Modifier.fillMaxWidth()){
  for(dest in destinations){
   val active=vm.tab==dest.tab&&vm.panel==PocketPanel.None&&
    (dest.tab!=Tabs.Projects||vm.projects.none{it.id==vm.projectPage&&it.pinned})
   // Leave the full row tappable, with a shallower highlight around the label.
   Box(Modifier.fillMaxWidth().semantics{selected=active}.clip(CircleShape)
    .clickable(role=Role.Button,onClick=touch{if(!vm.leaveProject())return@touch;vm.tab=dest.tab;vm.projectPage=null;vm.panel=PocketPanel.None;close()})
    .heightIn(min=48.dp),contentAlignment=Alignment.Center){
    Row(Modifier.fillMaxWidth().background(selection(active),CircleShape).heightIn(min=40.dp)
     .padding(horizontal=13.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,
     horizontalArrangement=Arrangement.spacedBy(14.dp)){
     Glyph(dest.icon,if(active)Sky else Ink,18)
     Text(stringResource(dest.title),fontSize=14.sp,fontWeight=if(active)Bold else Medium,color=Ink)
    }
   }
  }
  HorizontalDivider(Modifier.padding(start=12.dp,end=12.dp,top=10.dp),color=LineColor)
 }
}

@Composable private fun HistoryRow(vm:Pocket,match:HistoryMatch,term:String,close:()->Unit,menuId:String?,setMenu:(String?)->Unit){
 val chat=match.chat
 val active=vm.tab==Tabs.Chat&&vm.panel==PocketPanel.None&&vm.active.id==chat.id
 val menu=menuId==chat.id
 var rename by remember(chat.id){mutableStateOf(false)}
 val pulse=rememberPulse()
 val ctx=LocalContext.current
 val actions=stringResource(R.string.nav_actions_for,chat.pretty)
 fun show(){pulse(Pulse.Open);setMenu(chat.id)}
 Box(Modifier.fillMaxWidth()){
  Row(Modifier.fillMaxWidth().clip(CircleShape)
   .semantics{selected=active}
   .combinedClickable(onClick={
    if(vm.importing&&!active)vm.toast(vm.ctx.getString(R.string.import_wait))
    else{
     pulse(Pulse.Tick);vm.open(chat);close()
     if(match.excerpt!=null){vm.filter=term;vm.filtering=true}
    }
   },onLongClickLabel=actions,onLongClick=::show)
   .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
   Row(Modifier.fillMaxWidth().background(selection(if(menuId==null)active else menu),CircleShape)
    .heightIn(min=38.dp).padding(horizontal=12.dp,vertical=5.dp),
    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
    if(chat.pinned)Glyph(R.drawable.ic_pin,Muted,14)
    if(chat.parentId!=null)Glyph(R.drawable.ic_git_branch,Muted,15,"Ветка")
    Column(Modifier.weight(1f)){
     Text(chat.pretty,color=Ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     match.project?.let{Text(it,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
     match.excerpt?.let{Text(it,color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
    }
    vm.runs[chat.id]?.let{RunIndicator(it)}
   }
  }
  ActionBubble(actions,visible=menu,close={setMenu(null)}){
   val time=remember(chat.time){android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(chat.time))}
   Text(time,fontSize=13.sp,color=Muted,modifier=Modifier.padding(start=14.dp,top=9.dp,bottom=4.dp))
   ManageChat(vm,chat,{setMenu(null)},{rename=true}){
    if(chat.lines.isNotEmpty()){
     BubbleAction(R.drawable.ic_share_2,"Поделиться"){setMenu(null);vm.shareChat(ctx,chat.lines)}
     if(chat.id !in vm.runs&&!vm.importing)BubbleAction(R.drawable.ic_git_branch,"Новая ветка"){
      setMenu(null);close();vm.forkChat(chat)
     }
    }
   }
  }
  if(rename)Rename(vm,chat){rename=false}
 }
}
