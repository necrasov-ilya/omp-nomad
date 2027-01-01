package dev.nksv.omp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*

internal val hueWheel=(0..12).map{Color.hsv(it*30f,1f,1f)}
private fun Modifier.colorGesture(move:(Float,Float)->Unit)=pointerInput(Unit){
 awaitEachGesture{
  val down=awaitFirstDown(false)
  fun change(p:Offset)=move((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f))
  change(down.position);down.consume()
  drag(down.id){change(it.position);it.consume()}
 }
}

@Composable internal fun AccentPicker(a:Appearance,close:()->Unit){
 val before=remember{a.look}
 var hsv by remember{mutableStateOf(FloatArray(3).also{android.graphics.Color.colorToHSV(before.custom,it)})}
 fun hex(rgb:Int)="#%06X".format(rgb and 0xffffff)
 var input by remember{mutableStateOf(hex(before.custom))}
 var committed by remember{mutableStateOf(false)}
 fun preview(value:FloatArray){
  hsv=value
  val rgb=android.graphics.Color.HSVToColor(value)
  input=hex(rgb)
  a.preview(before.copy(accent=Accent.CUSTOM,custom=rgb))
 }
 fun pick(rgb:Int)=preview(FloatArray(3).also{android.graphics.Color.colorToHSV(rgb,it)})
 DisposableEffect(Unit){onDispose{if(!committed)a.preview(before)}}
 BackHandler(onBack=close)
 Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  Canvas(Modifier.fillMaxWidth().height(160.dp).clip(rounded(15)).colorGesture{x,y->preview(floatArrayOf(hsv[0],x,1-y))}){
   drawRect(Brush.horizontalGradient(listOf(Color.White,Color.hsv(hsv[0],1f,1f))))
   drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
   val p=Offset(hsv[1]*size.width,(1-hsv[2])*size.height)
   drawCircle(Color.Black,9.dp.toPx(),p,style=Stroke(4.dp.toPx()))
   drawCircle(Color.White,9.dp.toPx(),p,style=Stroke(2.dp.toPx()))
  }
  Canvas(Modifier.fillMaxWidth().height(36.dp).colorGesture{x,_->preview(floatArrayOf(360*x,hsv[1],hsv[2]))}){
   drawRoundRect(Brush.horizontalGradient(hueWheel),Offset(0f,9.dp.toPx()),Size(size.width,18.dp.toPx()),CornerRadius(9.dp.toPx()))
   drawCircle(Color.White,11.dp.toPx(),Offset(size.width*hsv[0]/360f,center.y),style=Stroke(3.dp.toPx()))
  }
  Field(input,"#RRGGBB"){value->
   val digits=value.removePrefix("#").uppercase()
   if(digits.length<=6&&digits.all{it in "0123456789ABCDEF"}){
    input="#$digits"
    if(digits.length==6)pick(digits.toInt(16))
   }
  }
  Row(verticalAlignment=Alignment.CenterVertically){
   before.recentColors.forEach{rgb->
    Box(Modifier.size(35.dp).padding(4.dp).background(Color(rgb),CircleShape).clickable{pick(rgb)})
   }
   Spacer(Modifier.weight(1f))
   TextButton(onClick=close){Text(bi("Отмена","Cancel"))}
  }
  Primary(bi("Применить","Apply"),input.length==7){
   val next=a.look
   committed=true
   a.preview(before)
   a.update{next.copy(recentColors=(listOf(next.custom)+recentColors).distinct().take(6))}
   close()
  }
 }
}
