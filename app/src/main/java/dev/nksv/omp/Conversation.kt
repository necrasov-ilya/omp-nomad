package dev.nksv.omp

import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlin.math.*

// The clock belongs to the turn, outside the lazy items. New chunks, scrolling
// a bubble back into view and reopening a running chat must not replay it.
internal class NewTurn(val user:String,val reply:String,val first:Boolean,val motion:Motion){
 val clock=Animatable(0f)
}

private data class TurnKey(val count:Int,val user:String?,val reply:String?)

@Composable internal fun rememberNewTurn(vm:Pocket):NewTurn?{
 val id=vm.activeId
 val key=remember(vm){derivedStateOf{
  val lines=vm.active.lines
  TurnKey(lines.size,lines.getOrNull(lines.lastIndex-1)?.takeIf{it.who=="user"}?.id,
   lines.lastOrNull()?.takeIf{it.who=="agent"}?.id)
 }}.value
 val replyId=key.reply
 val initial=remember(id){key.count}
 val motion=LocalLook.current.motion
 val run=vm.activeRun
 val projectSend=remember(id,replyId){replyId!=null&&run?.enteringReply==replyId}
 if(projectSend&&run?.enteringReply!=null)SideEffect{run.enteringReply=null}
 val turn=remember(id,replyId){
  if(motion!=Motion.OFF&&(key.count>initial||projectSend)&&run!=null&&key.user!=null&&replyId!=null)
   NewTurn(key.user,replyId,key.count==2,motion)
  else null
 }?:return null
 var done by remember(turn){mutableStateOf(false)}
 LaunchedEffect(turn,motion){
  if(motion==turn.motion)turn.clock.animateTo(1f,tween(
   durationMillis=if(motion==Motion.FULL)420 else 120,
   delayMillis=if(projectSend&&motion==Motion.FULL)105 else 0,easing=LinearEasing))
  done=true
 }
 return turn.takeUnless{done||motion!=turn.motion}
}

private val sendEasing=CubicBezierEasing(.2f,.72f,.15f,1f)

internal fun Modifier.enterTurn(turn:NewTurn?,rise:Dp=6.dp,bubble:Boolean=false):Modifier{
 if(turn==null)return this
 return graphicsLayer{
  val time=turn.clock.value
  if(turn.motion!=Motion.FULL){
   alpha=time
   return@graphicsLayer
  }
  // Release the bubble from the editor, then bring in the response.
  // Read frame time only in the layer. The list and text keep their final size.
  if(bubble){
   val progress=sendEasing.transform(((time-.10f)/.79f).coerceIn(0f,1f))
   val remaining=1f-progress
   val travel=if(turn.first)(rise.toPx()-size.height).coerceAtLeast(48.dp.toPx()) else rise.toPx()
   alpha=(progress*1.65f).coerceAtMost(1f)
   transformOrigin=TransformOrigin(1f,1f)
   scaleX=1f-.085f*remaining
   scaleY=scaleX
   translationX=-22.dp.toPx()*remaining
   translationY=travel*remaining
  }else{
   val progress=LinearOutSlowInEasing.transform(((time-.46f)/.54f).coerceIn(0f,1f))
   alpha=progress
   translationY=rise.toPx()*(1f-progress)
  }
 }
}

private enum class Reading{Follow,Paused,History}

// Measure both overlays before laying out the list. Only its scrollable padding
// reserves their space, so moving bubbles can pass behind the controls.
@Composable internal fun Conversation(vm:Pocket,modifier:Modifier,turn:NewTurn?,
 topBar:@Composable ColumnScope.()->Unit={},input:@Composable ColumnScope.(Boolean)->Unit){
 val reading=key(vm.activeId){rememberSaveable{mutableStateOf(if(vm.filter.isBlank())Reading.Follow else Reading.Paused)}}
 SubcomposeLayout(modifier.fillMaxWidth()){limits->
  val bar=subcompose("bar"){Column(Modifier.fillMaxWidth(),content=topBar)}.single().measure(limits.copy(minHeight=0))
  val top=bar.height.toDp()
  val footer=subcompose("input"){Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){input(reading.value==Reading.History&&vm.filter.isEmpty())}}
   .single().measure(limits.copy(minHeight=0,maxHeight=(limits.maxHeight-top.roundToPx()).coerceAtLeast(0)))
  val hidden=vm.draftExpanded
  val bottom=if(hidden)0.dp else footer.height.toDp()
  val page=subcompose("page"){
   CompositionLocalProvider(LocalFiguresVisible provides !hidden){
    Box(Modifier.fillMaxSize().then(if(hidden)Modifier.clearAndSetSemantics{} else Modifier)){
     if(vm.activeEmpty)Box(Modifier.padding(top=top,bottom=bottom)){Welcome(vm)}
     else key(vm.activeId){MessageThread(vm,top,bottom,(limits.maxHeight-footer.height).toDp()-top,turn,reading)}
     if(!hidden)ActivityPills(vm,Modifier.align(Alignment.BottomCenter).padding(start=16.dp,end=16.dp,top=top+4.dp,bottom=bottom+5.dp))
    }
   }
  }.single().measure(limits)
  layout(page.width,page.height){
   if(!hidden){
    page.place(0,0)
    bar.place(0,0)
   }
   footer.place(0,page.height-footer.height)
  }
 }
}

private fun Modifier.fadingEdge(top:Dp,bottom:Dp,fadeDepth:Dp)=graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithCache{
 val edge=size.height-bottom.toPx()
 val mask=Brush.verticalGradient(listOf(Color.White,Color.Transparent),startY=edge-6.dp.toPx(),endY=edge+36.dp.toPx())
 // Fade the scrolling pixels only. The first message rests below the fade;
 // tall search/project controls keep the text behind them nearly invisible.
 val end=minOf(top.toPx()+8.dp.toPx(),edge.coerceAtLeast(0f))
 val start=(end-fadeDepth.toPx()).coerceAtLeast(0f)
 val header=if(end>0f)Brush.verticalGradient(0f to Color.Transparent,.3f to Color.White.copy(alpha=.09f),
  .64f to Color.White.copy(alpha=.55f),1f to Color.White,startY=start,endY=end) else null
 val paint=Paint()
 onDrawWithContent{
  // Software Canvas ignores offscreen graphics layers. Mask the list alone,
  // leaving the wallpaper and the background below the composer intact.
  val canvas=drawContext.canvas
  val software=!canvas.nativeCanvas.isHardwareAccelerated
  if(software)canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero,size),paint)
  drawContent()
  if(header!=null)drawRect(header,size=androidx.compose.ui.geometry.Size(size.width,end),blendMode=BlendMode.DstIn)
  drawRect(mask,blendMode=BlendMode.DstIn)
  if(software)canvas.restore()
 }
}

@Composable private fun UserBubble(vm:Pocket,user:Line){
 val (message,files)=remember(user){user.requestParts()}
 Column(Modifier.fillMaxWidth(.87f),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(6.dp)){
  files.forEach{file->
   val name=file.name
   Row(Modifier.pane(Panel,18).clickable(role=Role.Button,onClickLabel=bi("Открыть файл","Open file")){vm.openFile(name)}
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

private class TailAnchor(var height:Dp,var filter:String,var lastId:String?){
 var pressed=false
 var growth by mutableIntStateOf(0)
 private var pixels=0
 fun measure(id:String,value:Int){
  if(lastId!=id||pixels>0&&value>pixels)growth++
  pixels=value
  lastId=id
 }
}

// Observe the down pass without taking a single event from links, selection or
// vertical scrolling. A pending frame of tail motion must yield immediately.
private fun Modifier.pauseFollowOnTouch(anchor:TailAnchor)=pointerInput(anchor){
 awaitEachGesture{
  awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
  anchor.pressed=true
  try{
   do{val event=awaitPointerEvent(PointerEventPass.Initial)}while(event.changes.any{it.pressed})
  }finally{anchor.pressed=false}
 }
}

// Split the lazy-list structure from the contents of its final row. A live
// answer can now grow off screen without invalidating the visible history.
private data class Timeline(val earlier:List<Line>,val tail:String?,val parent:String?,val inherited:Int){
 val size get()=earlier.size+if(tail==null)0 else 1
 val lastIndex get()=size-1
 fun key(index:Int)=if(index<earlier.size)earlier[index].id else requireNotNull(tail)
}

private fun ThreadData.timeline(term:String):Timeline{
 if(term.isNotEmpty())return Timeline(lines.filter{it.body.contains(term,true)},null,parentId,inherited)
 val prefix=(lines as? ReplyLines)?.history?:lines.subList(0,lines.lastIndex.coerceAtLeast(0))
 return Timeline(prefix,lines.lastOrNull()?.id,parentId,inherited)
}

@Composable private fun BoxScope.MessageThread(vm:Pocket,top:Dp,bottom:Dp,height:Dp,turn:NewTurn?,reading:MutableState<Reading>){
 // Read the same flag in the gesture and after every suspended scroll frame.
 // A Boolean captured at composition time can still push the user back down.
 var mode by reading
 val term=vm.filter.trim()
 val rows=remember(vm,term){derivedStateOf(structuralEqualityPolicy()){vm.active.timeline(term)}}.value
 val id=vm.activeId
 val children=remember(vm.chats,id){vm.chats.filter{it.parentId==id}.groupBy{it.forkAt}}
 val parents=remember(vm.chats,rows.parent){vm.chats.filter{it.id==rows.parent}}
 val list=rememberLazyListState(if(term.isEmpty())rows.size else 0)
 val rise=remember(turn){if(turn?.first==true)height else 72.dp}
 val scope=rememberCoroutineScope()
 val motion=LocalLook.current.motion
 val smooth=motion==Motion.FULL
 val threshold by rememberUpdatedState(with(LocalDensity.current){maxOf(bottom,72.dp).toPx()})
 val gesture=remember{object:NestedScrollConnection{
  private var towardEnd=false
  private var travel=0f
  override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset{
   if(source==NestedScrollSource.UserInput&&available.y!=0f){
    towardEnd=available.y<0f
    if(!towardEnd&&list.canScrollBackward&&mode==Reading.Follow){
     travel=0f
     mode=Reading.Paused
    }
   }
   return Offset.Zero
  }
  // A shorter editor or a collapsed journal can expose the end without the
  // reader asking to follow it. Resume only on a return drag or its momentum.
  override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource):Offset{
   if(towardEnd&&(consumed.y<0f||available.y<0f)&&!list.canScrollForward&&vm.filter.isBlank()){
    mode=Reading.Follow
   }else if(mode==Reading.Paused){
    // Shrinking a tall editor immediately would cancel a short drag by clamping
    // the list back to its new, shorter end. Wait for a full editor of travel.
    travel=(travel+consumed.y).coerceAtLeast(0f)
    if(travel>=threshold)mode=Reading.History
   }
   return Offset.Zero
  }
  override suspend fun onPostFling(consumed:Velocity,available:Velocity):Velocity{
   towardEnd=false
   return Velocity.Zero
  }
 }}
 // This page is subcomposed before its list is measured. Pin the end in that
 // same measure pass as the keyboard/input resize, without a second easing curve.
 val request=vm.goBottom
 var handled by rememberSaveable{mutableIntStateOf(request)}
 val anchor=remember{TailAnchor(Dp.Unspecified,term,rows.tail)}
 SideEffect{
  val jump=anchor.filter!=term||handled!=request
  if(jump){
   mode=if(term.isEmpty())Reading.Follow else Reading.Paused
   list.requestScrollToItem(if(term.isEmpty())rows.size else 0)
  }else if(anchor.height!=height&&height>0.dp&&mode==Reading.Follow&&term.isEmpty()&&!anchor.pressed&&!list.isScrollInProgress){
   list.requestScrollToItem(rows.size)
  }
  anchor.height=height
  handled=request
  anchor.filter=term
 }
 // A scroll position is never evidence of new content. Only a growing last
 // message can request another follow pass, including the final action row.
 LaunchedEffect(list,mode==Reading.Follow,smooth){
  if(mode!=Reading.Follow)return@LaunchedEffect
  snapshotFlow{anchor.growth}.collect{growth->
   if(growth==0||anchor.pressed)return@collect
   var previous=0L
   while(mode==Reading.Follow&&!anchor.pressed&&list.canScrollForward&&!list.isScrollInProgress){
    val frame=withFrameNanos{it}
    if(mode!=Reading.Follow||anchor.pressed||list.isScrollInProgress)break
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
 val fadeDepth=if(vm.filtering||vm.project!=null)32.dp else 84.dp
 LazyColumn(Modifier.fillMaxSize().fadingEdge(top,bottom,fadeDepth).nestedScroll(gesture).pauseFollowOnTouch(anchor),list,contentPadding=PaddingValues(start=18.dp,end=18.dp,top=top+10.dp,bottom=bottom+10.dp)){
  items(rows.size,key=rows::key){index->
   val r=if(index<rows.earlier.size)rows.earlier[index]
    else vm.active.lines.lastOrNull()?.takeIf{it.id==rows.tail}?:return@items
   val entry=when(r.id){
    turn?.user->Modifier.enterTurn(turn,rise,bubble=true)
    turn?.reply->Modifier.enterTurn(turn)
    else->Modifier
   }
   val measure=if(index==rows.lastIndex)Modifier.onSizeChanged{anchor.measure(r.id,it.height)} else Modifier
   Column(Modifier.fillMaxWidth().then(entry).then(measure)){
    if(index>0)Spacer(Modifier.height(14.dp+RowGap))
    if(term.isEmpty()&&index==0&&rows.inherited==0)BranchLink(vm,parents,parent=true)
    if(r.who=="user")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
     UserBubble(vm,r)
    }else AgentMessage(vm,r,index==rows.lastIndex&&r.id==vm.lastLineId&&vm.activeBusy){
     // The user opened the journal to read from its header. Its growing
     // height is not a new token and must not pull the header offscreen.
     if(mode==Reading.Follow)mode=Reading.Paused
    }
    if(term.isEmpty()&&index+1==rows.inherited)BranchLink(vm,parents,parent=true)
    children[r.id]?.let{BranchLink(vm,it)}
   }
  }
  if(rows.size==0)item{Message(bi("Нет совпадений","No matches"))}
  item("end"){Spacer(Modifier.height(1.dp))}
 }
 if(mode!=Reading.Follow&&term.isEmpty()&&(list.canScrollBackward||list.canScrollForward))Box(Modifier.align(Alignment.BottomCenter).padding(bottom=bottom+5.dp)){
  Round(R.drawable.ic_arrow_down,bi("В конец","Jump to bottom"),Surface2,Ink,46,19){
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
    mode=Reading.Follow
   }
  }
 }
}
