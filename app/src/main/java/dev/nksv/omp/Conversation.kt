package dev.nksv.omp

import androidx.compose.foundation.clickable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlin.math.*

// Measure the floating input first. The list can draw under its rounded edges,
// but both the last baseline and the return button always clear the input.
@Composable internal fun Conversation(vm:Pocket,modifier:Modifier,input:@Composable ColumnScope.(Boolean)->Unit){
 var follow by remember(vm.active.id){mutableStateOf(true)}
 SubcomposeLayout(modifier.fillMaxWidth()){limits->
  val footer=subcompose("input"){Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){input(!follow&&vm.filter.isEmpty())}}
   .single().measure(limits.copy(minHeight=0))
  val hidden=vm.draftExpanded
  val bottom=if(hidden)0.dp else footer.height.toDp()
  val page=subcompose("page"){
   CompositionLocalProvider(LocalFiguresVisible provides !hidden){
    Box(Modifier.fillMaxSize().then(if(hidden)Modifier.clearAndSetSemantics{} else Modifier)){
     if(vm.active.lines.isEmpty())Box(Modifier.padding(bottom=bottom)){Welcome(vm)}
     else key(vm.active.id){MessageThread(vm,bottom,follow){follow=it}}
    }
   }
  }.single().measure(limits)
  layout(page.width,page.height){
   if(!hidden)page.place(0,0)
   footer.place(0,page.height-footer.height)
  }
 }
}

private fun Modifier.fadingEdge(bottom:Dp)=graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithCache{
 val edge=size.height-bottom.toPx()
 val mask=Brush.verticalGradient(listOf(Color.White,Color.Transparent),startY=edge-6.dp.toPx(),endY=edge+36.dp.toPx())
 val paint=Paint()
 onDrawWithContent{
  // Software Canvas ignores offscreen graphics layers. Mask the list alone,
  // leaving the wallpaper and the background below the composer intact.
  val canvas=drawContext.canvas
  val software=!canvas.nativeCanvas.isHardwareAccelerated
  if(software)canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero,size),paint)
  drawContent()
  drawRect(mask,blendMode=BlendMode.DstIn)
  if(software)canvas.restore()
 }
}

@Composable private fun UserBubble(vm:Pocket,user:Line){
 val (message,files)=remember(user){user.requestParts()}
 Column(Modifier.fillMaxWidth(.87f),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(6.dp)){
  files.forEach{file->
   val name=file.name
   Row(Modifier.pane(Panel,18).clickable(role=Role.Button,onClickLabel="Открыть файл"){vm.openFile(name)}
    .heightIn(min=48.dp).padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
    Glyph(fileIcon(name.substringAfterLast('.',"")),Sky,18)
    Text(name,Modifier.weight(1f,false),maxLines=2,overflow=TextOverflow.Ellipsis,color=Ink,fontSize=14.sp)
    Glyph(R.drawable.ic_chevron_right,Muted,16)
   }
  }
  if(user.note.isNotBlank())Text(user.note,color=Alarm,fontSize=12.sp)
  if(message.isNotEmpty())SelectionContainer{Text(message,Modifier.pane(Bubble,22).padding(horizontal=14.dp,vertical=10.dp+RowGap),color=Ink,fontSize=15.sp,lineHeight=22.sp)}
 }
}

@Composable private fun BoxScope.MessageThread(vm:Pocket,bottom:Dp,follow:Boolean,setFollow:(Boolean)->Unit){
 val term=vm.filter.trim()
 val rows=remember(vm.active.lines,term){
  if(term.isEmpty())vm.active.lines else vm.active.lines.filter{it.body.contains(term,true)}
 }
 val chat=vm.active
 val children=remember(vm.chats,chat.id){vm.chats.filter{it.parentId==chat.id}.groupBy{it.forkAt}}
 val parents=remember(vm.chats,chat.parentId){vm.chats.filter{it.id==chat.parentId}}
 val list=rememberLazyListState()
 val scope=rememberCoroutineScope()
 val motion=LocalLook.current.motion
 val smooth=motion==Motion.FULL
 val gesture=remember{object:NestedScrollConnection{
  override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset{
   if(source==NestedScrollSource.UserInput&&available.y>0f&&list.canScrollBackward)setFollow(false)
   return Offset.Zero
  }
 }}
 LaunchedEffect(vm.goBottom,vm.filter){
  setFollow(vm.filter.isBlank())
  list.scrollToItem(if(vm.filter.isBlank())rows.size else 0)
 }
 LaunchedEffect(list){
  snapshotFlow{list.canScrollForward||list.isScrollInProgress}.collect{away->
   if(!away&&vm.filter.isBlank())setFollow(true)
  }
 }
 // React to measured growth, not tokens. Width changes, keyboards and expanded
 // details can move the last baseline without a new RPC frame. Never scroll back.
 LaunchedEffect(list,follow,smooth){
  if(!follow)return@LaunchedEffect
  snapshotFlow{list.canScrollForward&&!list.isScrollInProgress}.collect{behind->
   if(!behind)return@collect
   var previous=0L
   while(follow&&list.canScrollForward&&!list.isScrollInProgress){
    val frame=withFrameNanos{it}
    if(!follow||list.isScrollInProgress)break
    val layout=list.layoutInfo
    val last=layout.visibleItemsInfo.lastOrNull()?:break
    val extra=if(last.index==layout.totalItemsCount-1)0 else layout.mainAxisItemSpacing+1
    val distance=last.offset+last.size+extra+layout.afterContentPadding-layout.viewportEndOffset
    val dt=if(previous==0L)16f else (frame-previous)/1_000_000f
    previous=frame
    val amount=when{
     distance<=0->1f
     !smooth||distance>layout.viewportSize.height->distance.toFloat()
     else->ceil(distance*(1f-exp(-dt/45f))).coerceAtLeast(1f)
    }
    if(list.scrollBy(amount)==0f)break
   }
  }
 }
 LazyColumn(Modifier.fillMaxSize().fadingEdge(bottom).nestedScroll(gesture),list,contentPadding=PaddingValues(start=18.dp,end=18.dp,top=10.dp,bottom=bottom+10.dp)){
  itemsIndexed(rows,key={_,r->r.id}){index,r->
   Column(Modifier.fillMaxWidth()){
    if(index>0)Spacer(Modifier.height(14.dp+RowGap))
    if(term.isEmpty()&&index==0&&chat.inherited==0)BranchLink(vm,parents,parent=true)
    if(r.who=="user")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
     UserBubble(vm,r)
    }else AgentMessage(vm,r,r.id==vm.active.lines.lastOrNull()?.id&&vm.activeBusy)
    if(term.isEmpty()&&index+1==chat.inherited)BranchLink(vm,parents,parent=true)
    children[r.id]?.let{BranchLink(vm,it)}
   }
  }
  if(rows.isEmpty())item{Message("Нет совпадений")}
  item("end"){Spacer(Modifier.height(1.dp))}
 }
 if(!follow&&list.canScrollForward&&term.isEmpty())Box(Modifier.align(Alignment.BottomCenter).padding(bottom=bottom+5.dp)){
  Round(R.drawable.ic_arrow_down,"В конец",Surface2,Ink,46,19){
   scope.launch{
    val layout=list.layoutInfo
    val last=layout.visibleItemsInfo.lastOrNull()
    // A tall reply can fill the viewport by itself. Scrolling by item index
    // estimates the distance using unrelated message heights and can jump.
    when{
     motion==Motion.OFF->list.scrollToItem(rows.size)
     last!=null&&last.index>=rows.lastIndex->{
      val gap=if(last.index==rows.lastIndex)layout.mainAxisItemSpacing+1 else 0
      val distance=last.offset+last.size+gap+layout.afterContentPadding-layout.viewportEndOffset
      if(distance>0)list.animateScrollBy(distance.toFloat(),tween(280))
     }
     else->list.animateScrollToItem(rows.size)
    }
    setFollow(true)
   }
  }
 }
}
