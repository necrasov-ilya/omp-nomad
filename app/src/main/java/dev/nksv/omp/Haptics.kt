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
