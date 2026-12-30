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
 val scroll=rememberLazyListState()
 LaunchedEffect(searching,term){scroll.scrollToItem(0)}
 val semantics=if(visible)Modifier else Modifier.clearAndSetSemantics{}
 ModalDrawerSheet(Modifier.widthIn(max=430.dp).fillMaxWidth(.9f).then(semantics),drawerContainerColor=Panel,
  drawerShape=RoundedCornerShape(topEnd=26.dp,bottomEnd=26.dp)){
  Column(Modifier.fillMaxSize().padding(horizontal=12.dp).imePadding()){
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
      .heightIn(min=50.dp).padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically,
      horizontalArrangement=Arrangement.spacedBy(10.dp)){
      Glyph(R.drawable.ic_search,Muted,19)
      Text(stringResource(R.string.nav_search_chat),color=Muted,fontSize=15.sp)
     }
     Round(R.drawable.ic_x,stringResource(R.string.nav_close_drawer),Color.Transparent,Ink,48,20,close)
    }
   }
   LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll){
    if(!searching)item{DrawerDestinations(vm,close)}
    if(sections==null)item{
     Text(stringResource(R.string.nav_search_busy),color=Muted,fontSize=14.sp,modifier=Modifier.padding(14.dp).semantics{liveRegion=LiveRegionMode.Polite})
    }else if(sections.first.isEmpty()&&sections.second.isEmpty()){
     if(visible)item{
      Text(stringResource(if(term.isEmpty())R.string.nav_history_empty else R.string.nav_no_matches),
       color=Muted,fontSize=14.sp,modifier=Modifier.padding(14.dp).semantics{liveRegion=LiveRegionMode.Polite})
     }
    }else{
     for((title,rows) in listOf(R.string.nav_pinned to sections.first,R.string.nav_chats to sections.second)){
      if(rows.isEmpty())continue
      item{Text(stringResource(title),fontWeight=Medium,color=Muted,fontSize=14.sp,modifier=Modifier.padding(12.dp).semantics{heading()})}
      items(rows,key={it.chat.id}){match->HistoryRow(vm,match,term,close)}
     }
    }
   }
   if(!searching)Box(Modifier.padding(vertical=10.dp)){
    Primary(stringResource(R.string.nav_new_chat),icon=R.drawable.ic_square_pen){
     if(vm.importing)vm.toast(vm.ctx.getString(R.string.import_wait))
     else{vm.newChat();close()}
    }
   }
  }
 }
}

@Composable private fun DrawerDestinations(vm:Pocket,close:()->Unit){
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
  for(dest in destinations){
   val active=vm.tab==dest.tab&&vm.panel==PocketPanel.None
   val tint=if(active)Blue else Ink
   Row(Modifier.fillMaxWidth().clip(rounded(15)).background(if(active)Bubble else Color.Transparent)
    .semantics{selected=active}
    .clickable(role=Role.Button,onClick=touch{vm.tab=dest.tab;vm.projectPage=null;vm.panel=PocketPanel.None;close()})
    .heightIn(min=48.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,
    horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Glyph(dest.icon,tint,19)
    Text(stringResource(dest.title),fontSize=15.sp,fontWeight=Medium,color=tint)
   }
  }
  HorizontalDivider(Modifier.padding(top=6.dp),color=LineColor)
 }
}

@Composable private fun HistoryRow(vm:Pocket,match:HistoryMatch,term:String,close:()->Unit){
 val chat=match.chat
 val active=vm.active.id==chat.id
 fun open(menu:Boolean){
  if(vm.importing&&(menu||!active)){vm.toast(vm.ctx.getString(R.string.import_wait));return}
  vm.open(chat)
  close()
  if(menu)vm.sheet=PocketSheet.Menu
  else if(match.excerpt!=null){vm.filter=term;vm.filtering=true}
 }
 Row(Modifier.fillMaxWidth().clip(rounded(16)).background(if(active)Surface2 else Color.Transparent)
  .semantics{selected=active}
  .combinedClickable(onClick={open(false)},onLongClickLabel=stringResource(R.string.nav_actions),onLongClick={open(true)})
  .heightIn(min=52.dp).padding(start=12.dp),verticalAlignment=Alignment.CenterVertically,
  horizontalArrangement=Arrangement.spacedBy(6.dp)){
  if(chat.pinned)Glyph(R.drawable.ic_pin,Muted,16)
  Column(Modifier.weight(1f).padding(vertical=5.dp)){
   Text(chat.pretty,color=Ink,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   match.project?.let{Text(it,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
   match.excerpt?.let{Text(it,color=Muted,fontSize=13.sp,lineHeight=17.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
  }
  vm.runs[chat.id]?.let{RunIndicator(it)}
  Round(R.drawable.ic_ellipsis,stringResource(R.string.nav_actions_for,chat.pretty),Color.Transparent,Muted,48,20){open(true)}
 }
}
