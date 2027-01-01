package dev.nksv.omp

import android.os.Build
import android.view.HapticFeedbackConstants as H
import android.view.View
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView

internal enum class Pulse { Tick, Open, Confirm, Cancel, Record, Stop, Send }

// View feedback honours the system setting and lets the device choose its own
// actuator effects. Do not request VIBRATE or override the user's preferences.
@Composable internal fun rememberPulse():(Pulse)->Unit {
 val view=LocalView.current
 val enabled=LocalTouch.current
 return remember(view,enabled){
  {kind:Pulse->if(enabled)view.pulse(kind)}
 }
}

private fun View.pulse(kind:Pulse){
 val modern=Build.VERSION.SDK_INT>=30
 val effect=when(kind){
  Pulse.Tick->H.TEXT_HANDLE_MOVE
  Pulse.Open->H.LONG_PRESS
  Pulse.Record->if(modern)H.GESTURE_START else H.CONTEXT_CLICK
  Pulse.Stop->if(modern)H.GESTURE_END else H.VIRTUAL_KEY_RELEASE
  Pulse.Cancel->if(modern)H.REJECT else H.VIRTUAL_KEY_RELEASE
  Pulse.Confirm->if(modern)H.CONFIRM else H.VIRTUAL_KEY
  Pulse.Send->H.CLOCK_TICK
 }
 if(performHapticFeedback(effect)&&kind==Pulse.Send){
  // A light pickup followed by a distinct release, including when the send
  // button leaves composition immediately after the draft is consumed.
  postDelayed({if(isShown&&hasWindowFocus())pulse(Pulse.Confirm)},62L)
 }
}

// A burst of decoded tokens can arrive in one frame. Tick on visible growth,
// never on recomposition, a disappearing commentary block, or history replay.
internal fun tickPeriod(growth:Int)=when{
 growth>=32->92L
 growth>=12->70L
 else->46L
}
@Composable internal fun ReplyHaptics(vm:Pocket,row:Line,running:Boolean){
 val view=LocalView.current
 val visible=vm.visible&&vm.tab==Tabs.Chat&&vm.panel==PocketPanel.None&&vm.sheet==PocketSheet.None&&
  vm.active.lines.lastOrNull()?.id==row.id&&!vm.draftExpanded&&vm.feedback>0&&LocalTouch.current
 if(!visible)return
 val eligible=row.body.isNotBlank()&&row.note.isBlank()&&row.steps.none{it.phase=="run"}&&vm.pending==null
 var previous by remember(row.id){mutableIntStateOf(row.body.length)}
 var last by remember(row.id){mutableLongStateOf(0L)}
 var started by remember(row.id){mutableStateOf(running)}
 LaunchedEffect(row.id,row.body.length,running,eligible,vm.feedback){
  val growth=row.body.length-previous
  previous=row.body.length
  if(running)started=true
  val now=android.os.SystemClock.elapsedRealtime()
  if(!eligible||!view.isShown||!view.hasWindowFocus())return@LaunchedEffect
  if(running&&growth>0&&now-last>=tickPeriod(growth)){
   last=now
   view.replyTick(vm.feedback)
  }else if(!running&&started){
   started=false
   view.performHapticFeedback(H.TEXT_HANDLE_MOVE)
   kotlinx.coroutines.delay(62)
   if(view.isShown&&view.hasWindowFocus())view.performHapticFeedback(H.TEXT_HANDLE_MOVE)
  }
 }
}


internal fun View.replyTick(level:Int){
 val effect=when(level){
  1->if(Build.VERSION.SDK_INT>=34)H.SEGMENT_FREQUENT_TICK else H.TEXT_HANDLE_MOVE
  2->H.CLOCK_TICK
  3->H.VIRTUAL_KEY
  else->return
 }
 performHapticFeedback(effect)
}
