package dev.nksv.omp

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

internal enum class Tabs { Chat, Projects, Providers, Settings }
internal enum class PocketPanel { None, Appearance, Agent, Files, Computers, Collab, Storage }
internal enum class PocketSheet {
 None, Models, Runs, Project, Access, Search, Shortcuts, ForgetMemory, Connection,
 Runtime, Language, ResponseHaptics, Add, Voice, Dictate, Menu, Rename, Steps, File, About, Catalog
}

internal data class Destination(val tab:Tabs,val icon:Int,@androidx.annotation.StringRes val title:Int)
internal val destinations=listOf(
 Destination(Tabs.Chat,R.drawable.ic_messages_square,R.string.nav_chat),
 Destination(Tabs.Projects,R.drawable.ic_folder,R.string.nav_projects),
 Destination(Tabs.Providers,R.drawable.ic_layers,R.string.nav_providers),
 Destination(Tabs.Settings,R.drawable.ic_settings,R.string.nav_settings))
private val chatSlot=destinations.indexOfFirst{it.tab==Tabs.Chat}

private val dockHeight=48.dp
private val dockMargin=7.dp
internal val DockFadeHeight=44.dp

// Only fade the scrolling list. The background, including a live wallpaper,
// stays continuous and the last row can scroll completely above the fade.
@Composable internal fun Modifier.dockFade():Modifier{
 val transparent=LocalLook.current.backdrop!=Backdrop.NONE||LocalLook.current.ambientEnabled
 val color=if(transparent)Color.Black else Ground
 return drawWithCache{
  val height=minOf(DockFadeHeight.toPx(),size.height*.25f)
  val y=size.height-height
  val brush=Brush.verticalGradient(0f to color.copy(0f),.25f to color.copy(.13f),
   .5f to color.copy(.5f),.75f to color.copy(.88f),1f to color,startY=y,endY=size.height)
  val strip=Rect(0f,y,size.width,size.height)
  val paint=Paint()
  onDrawWithContent{
   if(transparent){
    // Replay the list's render node. Only the bottom strip needs a blending layer.
    clipRect(bottom=y){this@onDrawWithContent.drawContent()}
    clipRect(top=y){
     val canvas=drawContext.canvas
     canvas.saveLayer(strip,paint)
     this@onDrawWithContent.drawContent()
     drawRect(brush,strip.topLeft,strip.size,blendMode=BlendMode.DstOut)
     canvas.restore()
    }
   }else{
    drawContent()
    drawRect(brush,strip.topLeft,strip.size)
   }
  }
 }.then(if(transparent)Modifier.graphicsLayer() else Modifier)
}

// Keep the continuous position separate from the detent used for the tooltip and release.
@Stable private class TabScrub {
 var origin by mutableIntStateOf(0)
 var preview by mutableIntStateOf(-1)
 var position by mutableFloatStateOf(0f)
 val offset by derivedStateOf{(origin-position).coerceIn(-1f,1f)}
 fun show(slot:Int,hit:Int,x:Float){
  origin=slot
  preview=hit
  position=magnetic(x)
 }
 fun finish(){
  if(preview>=0)position=preview.toFloat()
  preview=-1
 }
}

private data class Page(val panel:PocketPanel,val tab:Tabs,val project:String?){
 val depth get()=when{
  project==null->0
  tab==Tabs.Projects->1
  else->2
 }
}

private fun sectionChange(forward:Boolean):ContentTransform{
 val sign=if(forward)1 else -1
 val slide=tween<IntOffset>(195,easing=LinearOutSlowInEasing)
 return (fadeIn(tween(165,easing=LinearOutSlowInEasing))+slideInHorizontally(slide){sign*it/15}) togetherWith
  (fadeOut(tween(108))+slideOutHorizontally(slide){-sign*it/22})
}

@Composable internal fun <T:Comparable<T>> SectionContent(value:T,modifier:Modifier,stacked:Boolean=false,content:@Composable (T)->Unit){
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val motion=LocalLook.current.motion
 AnimatedContent(value,modifier,transitionSpec={
  when(motion){
   Motion.FULL->if(stacked)projectTransition(targetState>initialState,if(rtl)-1 else 1)
    else sectionChange((targetState>initialState)!=rtl)
   Motion.CALM->fadeIn(tween(105)) togetherWith fadeOut(tween(85))
   Motion.OFF->EnterTransition.None togetherWith ExitTransition.None
  } using null
 },label="section"){state->
  // Cover the receding page while stacked screens overlap. Restore the wallpaper at rest.
  val layer=if(stacked&&transition.currentState!=transition.targetState)Modifier.background(Ground) else Modifier
  Box(Modifier.fillMaxSize().then(layer).then(if(state==value)Modifier else Modifier.clearAndSetSemantics{}),
   contentAlignment=Alignment.TopCenter){content(state)}
 }
}

// The project and its conversations are pushed over the previous page. The dock
// stays fixed while the page underneath recedes, and Back reverses the layering.
private fun projectTransition(forward:Boolean,direction:Int):ContentTransform{
 val travel=tween<IntOffset>(320,easing=CubicBezierEasing(.22f,.72f,.12f,1f))
 val enter=slideInHorizontally(travel){if(forward)direction*it else -direction*it/4}
 val exit=slideOutHorizontally(travel){if(forward)-direction*it/4 else direction*it}
 return if(forward)enter togetherWith (exit+fadeOut(tween(320),targetAlpha=.55f))
 else ((enter+fadeIn(tween(320),initialAlpha=.55f)) togetherWith exit).apply{targetContentZIndex=-1f}
}

@Composable internal fun PocketScaffold(vm:Pocket,showNav:Boolean,openHistory:()->Unit,body:@Composable (PocketPanel,Tabs,String?,Boolean)->Unit){
 val motion=LocalLook.current.motion==Motion.FULL
 val calm=LocalLook.current.motion==Motion.CALM
 // The keyboard and dock cover the same edge. Reserve their union, never their sum.
 // Keep the dock at the bottom of the window as the IME slides over it.
 val density=LocalDensity.current
 val dockSpace=if(showNav)dockHeight+dockMargin*2 else 0.dp
 val ime=WindowInsets.ime
 val bars=WindowInsets.navigationBars
 val dockFraction by remember(ime,bars,density,dockSpace){derivedStateOf{
  val covered=(ime.getBottom(density)-bars.getBottom(density)).coerceAtLeast(0)
  if(dockSpace==0.dp)0f else (1f-covered/with(density){dockSpace.toPx()}).coerceIn(0f,1f)
 }}
 // During an IME animation only the dock layers need the fractional value.
 val shown by remember(ime,bars,density,dockSpace){derivedStateOf{dockFraction>0f}}
 val scrub=remember(shown){TabScrub()}
 var pageSequence by remember{mutableIntStateOf(0)}
 var recent by remember(shown,vm.tab,vm.sheet){mutableStateOf(false)}
 val pages=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
 val slot=destinations.indexOfFirst{it.tab==vm.tab}
 val tracking=motion&&scrub.preview>=0&&!recent
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val dim=animateFloatAsState(if(recent).38f else 1f,
  if(motion)tween(195,easing=LinearOutSlowInEasing) else snap(),label="focus")
 val departure=animateFloatAsState(if(tracking)scrub.offset else 0f,
  if(!motion)snap() else if(tracking)spring(.98f,1900f,.001f) else tween(160,easing=LinearOutSlowInEasing),label="page departure")
 val binding=remember{AmbientBinding()}
 CompositionLocalProvider(LocalAmbient provides binding){
 Box(Modifier.fillMaxSize()){
  val route=Page(vm.panel,vm.tab,when{
   vm.tab==Tabs.Projects->vm.projectPage
   vm.tab==Tabs.Chat&&vm.fromProject->vm.active.projectId
   else->null
  })
  val bottomBar=bars.only(WindowInsetsSides.Bottom)
  if(LocalLook.current.ambientEnabled){
   val position=if(tracking)scrub.position else if(recent)chatSlot.toFloat() else slot.toFloat()
   DockAmbient(vm,Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer{alpha=dockFraction},
    dockHeight+dockMargin*2,bottomBar,(position+.5f)/destinations.size,tracking,shown)
  }
  val safeBottom=WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
  val dockInsets=bottomBar.add(WindowInsets(bottom=dockHeight+dockMargin*2)).union(safeBottom)
  val area=Modifier.fillMaxSize().then(if(recent)Modifier.clearAndSetSemantics{} else Modifier).graphicsLayer{
   val shift=departure.value
   alpha=dim.value*(1f-abs(shift)*1.24f).coerceAtLeast(0f)
   translationX=if(slot==scrub.origin)shift*size.width*(if(rtl)-.32f else .32f) else 0f
  }
  key(pageSequence){
   AnimatedContent(route,modifier=area,transitionSpec={
    if(calm)return@AnimatedContent fadeIn(tween(100)) togetherWith fadeOut(tween(80))
    if(!motion)return@AnimatedContent (EnterTransition.None togetherWith ExitTransition.None) using SizeTransform{_,_->snap()}
    val panelChange=targetState.panel!=initialState.panel
    if(panelChange)return@AnimatedContent projectTransition(targetState.panel!=PocketPanel.None,if(rtl)-1 else 1)
    if(targetState.panel==PocketPanel.None){
     val push=targetState.depth==1&&initialState.depth!=2||
      (targetState.depth==2&&initialState.depth==1&&targetState.project==initialState.project)
     val pop=initialState.depth==1&&targetState.tab==Tabs.Projects&&targetState.depth==0||
      (initialState.depth==2&&targetState.depth==1&&initialState.project==targetState.project)
     if(push||pop)return@AnimatedContent projectTransition(push,if(rtl)-1 else 1)
    }
    // Start both pages on touch-up, without a blank hold or a size spring.
    val forward=targetState.tab.ordinal>initialState.tab.ordinal
    sectionChange(forward!=rtl) using null
   },label="page"){page->
    val (panel,tab,project)=page
    // The canvas and page share the same transform, including during a dock scrub.
    val layer=if(page==route)Modifier else Modifier.clearAndSetSemantics{}
    Box(Modifier.fillMaxSize().then(layer)){
     val moving=transition.currentState!=transition.targetState
     if((page.depth>0||panel!=PocketPanel.None)&&moving)Box(Modifier.matchParentSize().background(Ground))
     if(panel==PocketPanel.None&&tab==Tabs.Chat)ChatBackground(vm)
     val insets=when{
      panel==PocketPanel.Appearance->WindowInsets(0)
      panel!=PocketPanel.None||(!showNav&&vm.panel==PocketPanel.None)->safeBottom
      else->dockInsets
     }
     Box(Modifier.fillMaxSize().windowInsetsPadding(insets)){
      if(panel==PocketPanel.None&&tab!=Tabs.Chat&&project==null)
       pages.SaveableStateProvider(tab.name){body(panel,tab,null,true)}
      else body(panel,tab,project,page==route&&!moving)
     }
    }
   }
  }
  if(shown){
   if(motion)androidx.compose.animation.AnimatedVisibility(tracking,modifier=Modifier.align(Alignment.Center),
    enter=fadeIn(tween(95)),exit=fadeOut(tween(95))){
    TabPreview(scrub,rtl)
   }
   val dismissLabel=stringResource(R.string.nav_close_recent)
   if(recent)Box(Modifier.matchParentSize().semantics{contentDescription=dismissLabel}
    .clickable(remember{MutableInteractionSource()},indication=null){recent=false})
   Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottomBar).widthIn(max=372.dp).fillMaxWidth()
    .graphicsLayer{
     alpha=if(motion||calm)dockFraction else 1f
     if(motion){
      translationY=(1f-dockFraction)*12.dp.toPx()
      scaleX=.93f+.07f*dockFraction
      scaleY=scaleX
     }
    }.padding(horizontal=22.dp,vertical=dockMargin)){
    val origin=TransformOrigin(.15f,1f)
    androidx.compose.animation.AnimatedVisibility(recent,modifier=Modifier.align(Alignment.BottomStart).padding(bottom=dockHeight+dockMargin),
     enter=if(motion)fadeIn(tween(125))+scaleIn(spring(.84f,520f),.78f,origin)+slideInVertically(tween(185,easing=LinearOutSlowInEasing)){it/8} else EnterTransition.None,
     exit=if(motion)fadeOut(tween(105))+scaleOut(tween(145),.92f,origin) else ExitTransition.None){
     RecentMenu(vm,openHistory){recent=false}
    }
    Dock(slot,scrub,recent,Modifier.align(Alignment.BottomCenter),{recent=it}){i->
     recent=false
     // A scrub has already moved the old page out. Don't crossfade it back in on release.
     if(i!=slot&&scrub.preview>=0&&abs(departure.value)>.4f)pageSequence++
     val target=destinations[i].tab
     if(!vm.leaveProject())return@Dock
     if(target==Tabs.Projects)vm.projectPage=null
     vm.tab=target;vm.panel=PocketPanel.None
    }
   }
  }
 }
 }
 BackHandler(recent){recent=false}
}

// The current page occupies its own slot. Other slots show one faint, filled dock glyph.
@Composable private fun TabPreview(scrub:TabScrub,rtl:Boolean){
 val position=animateFloatAsState(scrub.position,spring(.98f,1900f,.001f),label="preview position")
 val index=remember{derivedStateOf{position.value.roundToInt().coerceIn(destinations.indices)}}.value
 Box(Modifier.size(56.dp)){
  if(index!=scrub.origin)Spacer(Modifier.fillMaxSize().graphicsLayer{
   val distance=index-position.value
   translationX=distance*size.width*(if(rtl)-2.35f else 2.35f)
   alpha=.16f*(1f-2f*abs(distance)).coerceAtLeast(0f)
  }.tabGlyph(index,Ink))
 }
}

@Composable private fun RecentMenu(vm:Pocket,openHistory:()->Unit,close:()->Unit){
 Column(Modifier.widthIn(max=300.dp).fillMaxWidth().shadow(10.dp,rounded(24)).background(Panel)
  .verticalScroll(rememberScrollState()).padding(10.dp)){
  Text(stringResource(R.string.nav_recent),fontSize=13.sp,color=Muted,modifier=Modifier.padding(12.dp,7.dp).semantics{heading()})
  val recent=remember(vm.chats){vm.chats.standaloneChats().take(4).toList()}
  if(recent.isEmpty())Message(stringResource(R.string.nav_history_empty))
  for(chat in recent)Row(Modifier.fillMaxWidth().clip(rounded(14)).clickable(onClick=touch{close();vm.open(chat)})
   .heightIn(min=48.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
    Glyph(R.drawable.ic_message_square,Muted,18)
    Text(chat.pretty,Modifier.weight(1f),fontSize=15.sp,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
    vm.runs[chat.id]?.let{RunIndicator(it)}
   }
  if(recent.isNotEmpty())Item(R.drawable.ic_history,stringResource(R.string.nav_history)){close();openHistory()}
  Item(R.drawable.ic_square_pen,stringResource(R.string.nav_new_chat),arrow=false){close();vm.newChat(null)}
 }
}

// Positions are in tab widths. Ease into each detent without jumping when a boundary is crossed.
private fun magnetic(x:Float):Float{
 val edge=x.coerceIn(0f,destinations.lastIndex.toFloat())
 return edge-.052f*sin(2f*PI.toFloat()*edge)+(x-edge)*.19f
}

@Composable private fun Dock(slot:Int,scrub:TabScrub,recent:Boolean,modifier:Modifier,
 onRecent:(Boolean)->Unit,choose:(Int)->Unit){
 val preview=scrub.preview
 val motion=LocalLook.current.motion==Motion.FULL
 val tactile=LocalTouch.current
 val haptic=LocalHapticFeedback.current
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 var pressed by remember{mutableIntStateOf(-1)}
 var caption by remember{mutableIntStateOf(slot)}
 val intent=when{recent->chatSlot;pressed>=0->pressed;else->slot}
 val tracking=preview>=0&&!recent
 val target=if(tracking&&motion)scrub.position else intent.toFloat()
 // The two edges retain their own velocities through reversals and when the finger lifts.
 val lead=animateFloatAsState(target,if(!motion)snap() else if(!tracking)spring(.82f,410f,.001f) else spring(.90f,2100f,.001f),label="leading edge")
 val tail=animateFloatAsState(target,if(!motion)snap() else if(!tracking)spring(.86f,246f,.001f) else spring(.9f,780f,.001f),label="trailing edge")
 val contact=animateFloatAsState(if(pressed>=0&&motion)1f else 0f,if(!motion)snap() else spring(.82f,640f),label="contact")
 val lift=animateFloatAsState(if(preview>=0&&motion)1f else 0f,if(!motion)snap() else spring(.83f,480f),label="lift")
 fun tick(){if(tactile)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)}
 val showRecent by rememberUpdatedState(onRecent)
 val select by rememberUpdatedState(choose)
 // A tap on the current chat tab also opens the switcher. A scrub still just navigates.
 val tap by rememberUpdatedState<(Int)->Unit>{i->
  if(i==chatSlot&&slot==chatSlot)onRecent(!recent) else choose(i)
 }
 BoxWithConstraints(modifier.fillMaxWidth().height(dockHeight)){
  val width=constraints.maxWidth.toFloat()
  val step=width/destinations.size
  val cell=maxWidth/destinations.size
  val pill=(cell-8.dp).coerceIn(0.dp,66.dp)
  val titles=destinations.map{stringResource(it.title)}
  val recentTitle=stringResource(R.string.nav_recent)
  val look=LocalLook.current
  val dark=Ground.luminance()<.5f
  val solid=look.ambientEnabled
  val ink=Ink
  val track=if(solid)Blue else Sky.copy(alpha=if(dark).18f else .13f)
  val highlight=OnBlue.copy(alpha=.14f)
  if(solid){
   val face=if(look.highContrast)Ground else Panel.copy(if(dark).72f else .84f)
   val edge=Brush.verticalGradient(listOf(ink.copy(.13f),ink.copy(.04f),ink.copy(.10f)))
   Spacer(Modifier.matchParentSize().background(face,CircleShape).border(1.dp,edge,CircleShape))
  }
  Box(Modifier.align(Alignment.CenterStart).size(pill,38.dp).graphicsLayer{
   val gap=lead.value-tail.value
   val center=lead.value-.38f*gap
   val stretch=abs(gap).coerceAtMost(.56f)
   translationX=(if(rtl)-1 else 1)*((step-size.width)/2+step*center)
   translationY=-1.2.dp.toPx()*lift.value
   scaleX=1f+stretch*.65f-contact.value*.045f+lift.value*.09f
   scaleY=1f-stretch*.09f-contact.value*.055f+lift.value*.13f
  }.clip(CircleShape).drawBehind{
   drawRect(track)
   if(contact.value>0f)drawRect(highlight,alpha=contact.value)
  })
  Row(Modifier.fillMaxSize().selectableGroup().pointerInput(tactile,rtl,slot){
   awaitEachGesture{
    val first=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
    first.consume()
    fun pos(x:Float)=((if(rtl)size.width-x else x)/size.width*destinations.size-.5f).coerceIn(-.5f,destinations.size-.5f)
    val start=pos(first.position.x).roundToInt().coerceIn(destinations.indices)
    var hit=start
    pressed=start
    var drag=false
    var hint=false
    var menu=false
    var elapsed=0L
    val hold=viewConfiguration.longPressTimeoutMillis
    fun reveal(x:Float){caption=hit;scrub.show(slot,hit,x);hint=true}
    try{
     while(true){
      val deadline=if(!hint)minOf(210L,hold) else hold
      val event=if(drag||menu||hint&&start!=chatSlot)awaitPointerEvent(PointerEventPass.Initial)
       else withTimeoutOrNull((deadline-elapsed).coerceAtLeast(1L)){awaitPointerEvent(PointerEventPass.Initial)}
      if(event==null){
       elapsed=deadline
       if(!hint){reveal(hit.toFloat());if(start!=chatSlot)tick()}
       else{menu=true;showRecent(true);tick()}
       continue
      }
      if(event.changes.size!=1)break
      val p=event.changes.single()
      if(p.id!=first.id)break
      p.consume()
      elapsed=p.uptimeMillis-first.uptimeMillis
      val x=pos(p.position.x)
      if(!drag&&abs(p.position.x-first.position.x)>viewConfiguration.touchSlop){
       drag=true;menu=false;showRecent(false)
      }
      if(drag){
       if(abs(x-hit)>.55f){
        val next=x.roundToInt().coerceIn(destinations.indices)
        if(hit!=next){hit=next;pressed=hit;tick()}
       }
       reveal(x)
      }
      if(!p.pressed){
       if(p.position.y in -size.height.toFloat()..size.height*2f){
        if(!hint)tick()
        if(!menu){if(drag)select(hit) else tap(hit)}
       }else showRecent(false)
       break
      }
     }
    }finally{pressed=-1;scrub.finish()}
   }
  }){
   titles.forEachIndexed{i,title->
    Box(Modifier.weight(1f).fillMaxHeight().onKeyEvent{event->
     if(event.key!=Key.Enter&&event.key!=Key.Spacebar&&event.key!=Key.DirectionCenter)false
     else{if(event.type==KeyEventType.KeyUp)tap(i);true}
    }.focusable().clearAndSetSemantics{
     role=Role.Tab;selected=i==slot;contentDescription=title
     onClick(if(i==chatSlot&&i==slot)recentTitle else null){tap(i);true}
     if(i==chatSlot)onLongClick(recentTitle){onRecent(true);true}
    },contentAlignment=Alignment.Center){DockIcon(i,i==intent,i==pressed,lead,lift,solid)}
   }
  }
  // Keep the bubble alive during exit. Its spring trails the finger a little further than the pill.
  val anchor=animateFloatAsState(if(preview>=0)caption+(target-caption)*.28f else if(pressed>=0)pressed.toFloat() else caption.toFloat(),
   if(!motion)snap() else spring(.86f,720f,.001f),label="tooltip anchor")
  androidx.compose.animation.AnimatedVisibility(preview>=0&&!recent,
   modifier=Modifier.align(Alignment.BottomStart).offset(y=-(dockHeight+dockMargin)).graphicsLayer{
    val x=((anchor.value+.5f)*step-size.width/2).coerceIn(0f,(width-size.width).coerceAtLeast(0f))
    translationX=if(rtl)-x else x
    transformOrigin=TransformOrigin(.5f,1f)
   },enter=if(motion)fadeIn(tween(125))+scaleIn(spring(.8f,580f),.72f,TransformOrigin(.5f,1f))+slideInVertically(tween(190,easing=LinearOutSlowInEasing)){it/3} else EnterTransition.None,
   exit=if(motion)fadeOut(tween(118))+scaleOut(tween(145),.86f,TransformOrigin(.5f,1f))+slideOutVertically(tween(135)){it/5} else ExitTransition.None){
   Box(Modifier.shadow(8.dp,CircleShape).background(Ink)){
    AnimatedContent(caption,transitionSpec={
     val dir=if(targetState>initialState)1 else -1
     if(!motion)EnterTransition.None togetherWith ExitTransition.None using SizeTransform{_,_->snap()}
     else ((fadeIn(tween(120,40))+slideInHorizontally(tween(185,easing=LinearOutSlowInEasing)){dir*it/7}) togetherWith
      (fadeOut(tween(75))+slideOutHorizontally(tween(105)){-dir*it/7})) using SizeTransform{_,_->spring(.9f,580f)}
    },contentAlignment=Alignment.Center,label="tab label"){index->
     Text(titles[index],Modifier.padding(horizontal=15.dp,vertical=8.dp),fontSize=14.sp,lineHeight=18.sp,
      color=Ground,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
   }
  }
 }
}

// Draw both states from the same paths so the stroke, fill and small internal shifts never pop.
@Composable private fun DockIcon(index:Int,selected:Boolean,pressed:Boolean,position:State<Float>,lift:State<Float>,solid:Boolean){
 val motion=LocalLook.current.motion==Motion.FULL
 val fill=animateFloatAsState(if(selected)1f else 0f,if(motion)spring(.91f,495f,.002f) else snap(),label="glyph ink")
 val touch=animateFloatAsState(if(pressed&&motion)1f else 0f,if(motion)spring(.77f,810f) else snap(),label="glyph press")
 val ink=if(solid)OnBlue else Sky
 val muted=lerp(Muted,Ink,.22f)
 Spacer(Modifier.size(22.5.dp).graphicsLayer{
  val near=1f-abs(position.value-index).coerceIn(0f,1f)
  val amount=lift.value*near
  val scale=1f+amount*.095f-touch.value*.052f
  scaleX=scale;scaleY=scale
  translationY=-2.dp.toPx()*amount
  translationX=(position.value-index).coerceIn(-1f,1f)*near*lift.value*3.dp.toPx()
 }.tabGlyph(index,ink,muted,fill))
}

private fun Modifier.tabGlyph(index:Int,ink:Color,muted:Color=ink,fill:State<Float>?=null)=drawWithCache{
  val outline=Stroke(width=1.72f,cap=StrokeCap.Round,join=StrokeJoin.Round)
  val shape=Path()
  val detail=Path()
  val tab=destinations[index].tab
  when(tab){
   Tabs.Chat->{
    shape.apply{
     moveTo(2.4f,15.6f);lineTo(2.4f,5.3f);quadraticTo(2.4f,2.7f,5.1f,2.7f)
     lineTo(13.9f,2.7f);quadraticTo(16.6f,2.7f,16.6f,5.3f)
     lineTo(16.6f,10.4f);quadraticTo(16.6f,13f,13.9f,13f);lineTo(6f,13f);close()
    }
    detail.apply{
     moveTo(19.8f,8.6f);quadraticTo(21.6f,9f,21.6f,11.1f);lineTo(21.6f,21.2f)
     lineTo(18.1f,18.7f);lineTo(10.3f,18.7f);quadraticTo(7.7f,18.7f,7.7f,16.2f)
    }
   }
   Tabs.Projects->{
    shape.apply{
     moveTo(4.5f,20.2f);quadraticTo(2.2f,20.2f,2.2f,17.9f);lineTo(2.2f,6f)
     quadraticTo(2.2f,3.8f,4.5f,3.8f);lineTo(8f,3.8f);cubicTo(10f,3.8f,10f,6.6f,12.2f,6.6f)
     lineTo(19.3f,6.6f);quadraticTo(21.8f,6.6f,21.8f,9f);lineTo(21.8f,17.9f)
     quadraticTo(21.8f,20.2f,19.5f,20.2f);close()
    }
    detail.addRoundRect(RoundRect(2.2f,9.3f,21.8f,20.2f,2.1f,2.1f))
   }
   Tabs.Providers->{
    shape.apply{moveTo(2f,7.1f);lineTo(12f,2.5f);lineTo(22f,7.1f);lineTo(12f,11.7f);close()}
    detail.apply{moveTo(2f,12f);lineTo(12f,16.6f);lineTo(22f,12f)}
   }
   else->shape.apply{
    fillType=PathFillType.EvenOdd
    for(i in 0 until 8){
     val angle=i*PI/4
     fun tooth(offset:Double,r:Float,first:Boolean=false){
      val x=12f+r*cos(angle+offset).toFloat()
      val y=12f+r*sin(angle+offset).toFloat()
      if(first)moveTo(x,y) else lineTo(x,y)
     }
     tooth(-.26,7.85f,i==0);tooth(-.15,10.05f);tooth(.15,10.05f);tooth(.26,7.85f)
    }
    close()
    addOval(Rect(8.65f,8.65f,15.35f,15.35f))
   }
  }
  onDrawBehind{
   val k=fill?.value?:1f
   val color=androidx.compose.ui.graphics.lerp(muted,ink,k)
   val unit=size.width/24f
   fun DrawScope.paint(path:Path,opacity:Float=k){
    if(opacity>0f)drawPath(path,color,alpha=opacity)
    drawPath(path,color,style=outline)
   }
   scale(unit,unit,Offset.Zero){
    when(tab){
     Tabs.Chat->{
      translate(.45f*k,.35f*k){drawPath(detail,color,style=outline)}
      translate(-.24f*k,-.42f*k){paint(shape)}
     }
     Tabs.Projects->{
      paint(shape,if(fill==null).65f else .23f*k)
      if(k>0f)translate(0f,-.5f*k){drawPath(detail,color,alpha=k)}
     }
     Tabs.Providers->{
      translate(0f,-.45f*k){paint(shape)}
      drawPath(detail,color,style=outline)
      translate(0f,4.85f+.35f*k){drawPath(detail,color,style=outline)}
     }
     else->rotate(22.5f*k,Offset(12f,12f)){paint(shape)}
    }
   }
  }
}
