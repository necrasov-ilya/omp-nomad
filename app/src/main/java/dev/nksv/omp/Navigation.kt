package dev.nksv.omp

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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal data class Destination(val tab:Int,val icon:Int,val title:String)
internal val destinations=listOf(
 Destination(0,R.drawable.ic_messages_square,"Чат"),Destination(3,R.drawable.ic_folder,"Проекты"),
 Destination(1,R.drawable.ic_layers,"Провайдеры"),Destination(2,R.drawable.ic_grid_2x2,"Ещё"))

private fun Pocket.selectTab(target:Int){
 if(target==3)projectPage=null
 tab=target;panel=""
}

@Composable internal fun PocketScaffold(vm:Pocket,showNav:Boolean,body:@Composable (String,Int)->Unit){
 val motion=LocalMotion.current
 var preview by remember(showNav){mutableIntStateOf(-1)}
 var recent by remember(showNav,vm.tab,vm.sheet){mutableStateOf(false)}
 val dim by animateFloatAsState(if(preview>=0).36f else 1f,tween(if(motion)120 else 0),label="focus")
 val slot=destinations.indexOfFirst{it.tab==vm.tab}
 val current=if(preview>=0)preview else slot
 val haptic=LocalHapticFeedback.current
 val tactile=LocalTouch.current
 fun tick(){if(tactile)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)}
 fun choose(index:Int){
  val target=destinations[index].tab
  recent=false
  vm.selectTab(target)
 }
 BackHandler(recent){recent=false}
 Box(Modifier.fillMaxSize()){
  val route=vm.panel to vm.tab
  val area=Modifier.fillMaxSize().padding(bottom=if(showNav)66.dp else 0.dp).graphicsLayer{alpha=dim}
  if(motion)AnimatedContent(route,modifier=area,transitionSpec={
   val direction=when{
    targetState.first!=initialState.first->if(targetState.first.isEmpty())-1 else 1
    else->if(destinations.indexOfFirst{it.tab==targetState.second}>destinations.indexOfFirst{it.tab==initialState.second})1 else -1
   }
   (fadeIn(tween(160,45))+slideInHorizontally(tween(220,easing=LinearOutSlowInEasing)){direction*it/10}) togetherWith
    (fadeOut(tween(100))+slideOutHorizontally(tween(130)){-direction*it/14})
  },label="page"){(panel,tab)->body(panel,tab)}
  else Box(area){body(route.first,route.second)}
  if(showNav){
   if(recent)Box(Modifier.matchParentSize().clickable(remember{MutableInteractionSource()},indication=null){recent=false})
   BoxWithConstraints(Modifier.align(Alignment.BottomCenter).widthIn(max=384.dp).fillMaxWidth().padding(horizontal=20.dp,vertical=9.dp)){
    val barWidth=maxWidth
    val cell=barWidth/destinations.size
    val offset by animateDpAsState(cell*current,tween(if(motion)165 else 0,easing=FastOutSlowInEasing),label="destination")
    Column(Modifier.fillMaxWidth()){
     AnimatedVisibility(recent,enter=fadeIn(tween(if(motion)130 else 0))+expandVertically(tween(if(motion)180 else 0),expandFrom=Alignment.Bottom),
      exit=fadeOut(tween(if(motion)85 else 0))+shrinkVertically(tween(if(motion)115 else 0),shrinkTowards=Alignment.Bottom)){
      Column(Modifier.padding(bottom=10.dp).widthIn(max=300.dp).fillMaxWidth().shadow(10.dp,rounded(24)).background(Panel).padding(10.dp)){
       Text("Недавние чаты",fontSize=13.sp,color=Muted,modifier=Modifier.padding(12.dp,7.dp))
       for(chat in vm.chats.take(4))Row(Modifier.fillMaxWidth().clip(rounded(14)).clickable(onClick=touch{recent=false;vm.open(chat)})
        .heightIn(min=48.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Glyph(if(chat.projectId==null)R.drawable.ic_message_square else R.drawable.ic_folder,Muted,18)
        Text(chat.pretty,Modifier.weight(1f),fontSize=15.sp,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
       }
       Item(R.drawable.ic_plus,"Новый чат",arrow=false){recent=false;vm.newChat()}
      }
     }
     if(preview>=0&&!recent){
      Box(Modifier.fillMaxWidth().height(46.dp)){
       val captionWidth=minOf(160.dp,cell*2)
       Box(Modifier.offset(x=(offset+(cell-captionWidth)/2).coerceIn(0.dp,barWidth-captionWidth)).width(captionWidth),contentAlignment=Alignment.Center){
        Text(destinations[preview].title,Modifier.background(Ink,CircleShape).padding(13.dp,8.dp),fontSize=13.sp,color=Ground,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
       }
      }
     }
     Box(Modifier.fillMaxWidth().height(48.dp)){
      val pillWidth=minOf(cell-6.dp,68.dp)
      Box(Modifier.offset(x=offset+(cell-pillWidth)/2).size(pillWidth,48.dp).background(if(preview>=0)Blue else Surface2,CircleShape))
      Row(Modifier.fillMaxSize().selectableGroup().pointerInput(tactile,vm.tab){
       awaitEachGesture{
        val first=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
        first.consume()
        fun index(x:Float)=(x*destinations.size/size.width).toInt().coerceIn(destinations.indices)
        val initial=index(first.position.x)
        var moved=false
        var held=false
        val timeout=viewConfiguration.longPressTimeoutMillis
        var remaining=timeout
        try{
         while(true){
          val event=if(held||moved)awaitPointerEvent(PointerEventPass.Initial)
           else withTimeoutOrNull(remaining){awaitPointerEvent(PointerEventPass.Initial)}
          if(event==null){
           held=true;preview=initial;recent=initial==0;tick();continue
          }
          val point=event.changes.firstOrNull{it.id==first.id}?:break
          if(event.changes.size>1)break
          point.consume()
          remaining=(timeout-(point.uptimeMillis-first.uptimeMillis)).coerceAtLeast(1L)
          val hit=index(point.position.x)
          if(!point.pressed){
           if(point.position.y in -size.height.toFloat()..size.height*2f){
            if(!held&&!moved)tick()
            if(!recent||!held||moved)choose(hit)
           }else recent=false
           break
          }
          if(!moved&&(point.position-first.position).getDistance()>viewConfiguration.touchSlop){moved=true;recent=false}
          if(moved&&preview!=hit){preview=hit;tick()}
         }
        }finally{preview=-1}
       }
      }){
       destinations.forEachIndexed{i,dest->
        val selectedNow=i==current
        val scale by animateFloatAsState(if(selectedNow&&preview>=0)1.14f else 1f,tween(if(motion)120 else 0),label="press")
        Box(Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants=true){
         role=Role.Tab;selected=i==slot;contentDescription=dest.title
         onClick{choose(i);true}
         if(i==0)onLongClick("Недавние чаты"){recent=true;true}
        }.graphicsLayer{scaleX=scale;scaleY=scale},contentAlignment=Alignment.Center){
         Glyph(dest.icon,if(selectedNow&&preview>=0)OnBlue else if(selectedNow)Ink else Muted,23)
         if(dest.tab==1&&vm.accounts.isEmpty())Box(Modifier.offset(11.dp,(-10).dp)){Dot(Sky,6)}
        }
       }
      }
     }
    }
   }
  }
 }
}
