@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.math.*

val Ink=Color(0xFFF4F4F7)
val Muted=Color(0xFFABABB5)
val Quiet=Color(0xFF92929D)
val Panel=Color(0xFF202022)
val Surface2=Color(0xFF2C2C2F)
val LineColor=Color.White.copy(.105f)
val Blue=Color(0xFF4689FF)
val Sky=Color(0xFF96BCFF)
val Mint=Color(0xFF7BE8C3)
val Alarm=Color(0xFFFF7B76)
val Violet=Color(0xFFB7A1FF)
val Mono=FontFamily.Monospace
val Medium=FontWeight.Medium
val Bold=FontWeight.SemiBold
fun rounded(n:Int)=RoundedCornerShape(n.dp)
val LocalTouch=staticCompositionLocalOf{true}

@Composable fun PocketTheme(content:@Composable ()->Unit){
 MaterialTheme(colorScheme=darkColorScheme(primary=Sky,secondary=Violet,tertiary=Mint,background=Color.Black,
  onBackground=Ink,surface=Panel,onSurface=Ink,surfaceVariant=Surface2,onSurfaceVariant=Muted,outline=Quiet,error=Alarm),content=content)
}
@Composable fun touch(onClick:()->Unit):()->Unit{
 val h=LocalHapticFeedback.current
 val enabled=LocalTouch.current
 return {if(enabled)h.performHapticFeedback(HapticFeedbackType.TextHandleMove);onClick()}
}
@Composable fun Glyph(icon:Int,tint:Color=Ink,size:Int=21,label:String?=null,mod:Modifier=Modifier){
 Icon(painterResource(icon),label,mod.size(size.dp),tint=tint)
}
@Composable fun Round(icon:Int,label:String,bg:Color=Surface2,tint:Color=Ink,size:Int=46,glyph:Int=22,onTap:()->Unit){
 Box(Modifier.size(size.dp).clip(CircleShape).background(bg).clickable(onClick=touch(onTap)),contentAlignment=Alignment.Center){
  Glyph(icon,tint,glyph,label)
 }
}
@Composable fun Head(title:String,leftIcon:Int=R.drawable.ic_arrow_left,onBack:()->Unit,right:@Composable ()->Unit={}){
 Box(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=9.dp).height(48.dp)){
  Box(Modifier.align(Alignment.CenterStart)){Round(leftIcon,if(leftIcon==R.drawable.ic_arrow_left)"Назад" else "Меню",onTap=onBack)}
  Text(title,Modifier.align(Alignment.Center).padding(horizontal=55.dp),color=Ink,fontSize=18.sp,fontWeight=Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
  Box(Modifier.align(Alignment.CenterEnd)){right()}
 }
}
@Composable fun Dot(color:Color,size:Int=7){Box(Modifier.size(size.dp).background(color,CircleShape))}
@Composable fun Primary(text:String,enabled:Boolean=true,background:Color=Ink,fg:Color=Color.Black,icon:Int=0,onTap:()->Unit){
 Row(Modifier.fillMaxWidth().height(54.dp).clip(CircleShape).background(if(enabled)background else Color.White.copy(.085f))
   .clickable(enabled=enabled,onClick=touch(onTap)),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
   if(icon!=0){Glyph(icon,if(enabled)fg else Quiet,20);Spacer(Modifier.width(8.dp))}
   Text(text,fontSize=16.sp,fontWeight=Bold,color=if(enabled)fg else Quiet,maxLines=1)
 }
}
@Composable fun Tag(label:String,selected:Boolean=false,icon:Int=0,onTap:()->Unit){
 Row(Modifier.height(40.dp).clip(CircleShape).background(if(selected)Ink else Surface2).clickable(onClick=touch(onTap)).padding(horizontal=15.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
  val c=if(selected)Color.Black else Ink
  if(icon!=0)Glyph(icon,c,16)
  Text(label,color=c,fontSize=14.sp,maxLines=1,fontWeight=Medium)
 }
}
@Composable fun Section(title:String){
 Text(title,color=Muted,fontSize=14.sp,fontWeight=Medium,modifier=Modifier.padding(start=5.dp,top=20.dp,bottom=11.dp))
}
@Composable fun Group(bg:Color=Panel,items:@Composable ColumnScope.()->Unit){
 Column(Modifier.fillMaxWidth().clip(rounded(24)).background(bg).border(1.dp,LineColor,rounded(24)),content=items)
}
@Composable fun Rule(){HorizontalDivider(color=LineColor,modifier=Modifier.padding(start=48.dp))}
@Composable fun Item(icon:Int,title:String,detail:String="",tint:Color=Ink,extra:String="",arrow:Boolean=true,toggle:Boolean?=null,action:()->Unit){
 Row(Modifier.fillMaxWidth().clickable(onClick=touch(action)).defaultMinSize(minHeight=56.dp).padding(horizontal=15.dp,vertical=if(toggle==null)13.dp else 5.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
  Glyph(icon,tint,21)
  Column(Modifier.weight(1f)){
   Text(title,color=tint,fontSize=15.5.sp,lineHeight=20.sp,overflow=TextOverflow.Ellipsis)
   if(detail.isNotBlank())Text(detail,fontSize=13.sp,lineHeight=18.sp,color=Muted,modifier=Modifier.padding(top=3.dp))
  }
  if(extra.isNotEmpty())Text(extra,fontSize=13.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=125.dp))
  if(toggle!=null)Switch(toggle,{action()},colors=SwitchDefaults.colors(checkedThumbColor=Color.Black,checkedTrackColor=Ink,uncheckedThumbColor=Muted,uncheckedTrackColor=Surface2,uncheckedBorderColor=Quiet))
  else if(arrow)Glyph(R.drawable.ic_chevron_right,Quiet,17)
 }
}
@Composable fun Field(value:String,hint:String,icon:Int=0,password:Boolean=false,lines:Int=1,onChange:(String)->Unit){
 var visible by remember{mutableStateOf(false)}
 Row(Modifier.fillMaxWidth().clip(rounded(if(lines==1)28 else 20)).background(Surface2).border(1.dp,LineColor,rounded(if(lines==1)28 else 20)).padding(start=16.dp,end=6.dp).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically){
  if(icon!=0){Glyph(icon,Muted,20);Spacer(Modifier.width(10.dp))}
  BasicTextField(value,onChange,Modifier.weight(1f).padding(vertical=11.dp),
   textStyle=TextStyle(color=Ink,fontSize=15.5.sp,lineHeight=22.sp),
   cursorBrush=SolidColor(Sky),maxLines=lines,singleLine=lines==1,
   keyboardOptions=KeyboardOptions(autoCorrectEnabled=false,keyboardType=if(password)KeyboardType.Password else KeyboardType.Text),
   visualTransformation=if(password&&!visible)PasswordVisualTransformation() else VisualTransformation.None,
   decorationBox={inner->Box{if(value.isEmpty())Text(hint,color=Quiet,fontSize=15.sp,lineHeight=21.sp,maxLines=lines,overflow=TextOverflow.Ellipsis);inner()}})
  if(password)Round(if(visible)R.drawable.ic_eye_off else R.drawable.ic_eye,"Показать или скрыть ключ",Color.Transparent,Muted,42,19){visible=!visible}
  else if(value.isNotEmpty())Round(R.drawable.ic_x,"Очистить",Color.Transparent,Muted,40,17){onChange("")}
 }
}
@Composable fun Sheet(vm:Pocket,title:String,close:()->Unit={vm.sheet=""},content:@Composable ColumnScope.()->Unit){
 val state=rememberModalBottomSheetState(skipPartiallyExpanded=true)
 ModalBottomSheet(onDismissRequest=close,sheetState=state,containerColor=Color(0xFF222225),contentColor=Ink,
  scrimColor=Color.Black.copy(.68f),shape=RoundedCornerShape(topStart=30.dp,topEnd=30.dp),dragHandle=null){
   Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=15.dp)){
    Box(Modifier.fillMaxWidth().padding(top=10.dp,bottom=10.dp),contentAlignment=Alignment.Center){Box(Modifier.size(39.dp,4.dp).background(Color.White.copy(.24f),CircleShape))}
    if(title.isNotEmpty())Box(Modifier.fillMaxWidth().height(48.dp),contentAlignment=Alignment.Center){
     Text(title,fontSize=17.sp,fontWeight=Bold,color=Ink,modifier=Modifier.padding(horizontal=37.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
     Box(Modifier.align(Alignment.CenterEnd)){Round(R.drawable.ic_x,"Закрыть",Surface2,Ink,37,18,close)}
    }
    Spacer(Modifier.height(9.dp))
    content()
   }
 }
}
@Composable fun Brand(v:Vendor,size:Int=44){
 Box(Modifier.size(size.dp).background(v.tint.copy(.13f),rounded(size/3)),contentAlignment=Alignment.Center){
  Glyph(v.icon,v.tint,(size*.57f).roundToInt())
 }
}
@Composable fun Wordmark(mod:Modifier=Modifier){
 Canvas(mod.semantics{contentDescription="OMP Pocket"}.aspectRatio(4.05f)){
  val u=size.width/27f
  val ramp=Brush.linearGradient(listOf(Color(0xFF82E3D8),Color(0xFF7BAFFF),Color(0xFFB696FF),Color(0xFFD4A3F7)),start=Offset.Zero,end=Offset(size.width,size.height))
  val matrix=listOf(
   "011110 1100100 111110 00000",
   "110011 1111110 110011 00000",
   "110011 1101011 110011 00000",
   "110011 1101011 111110 00000",
   "011110 1101011 110000 00000",
   "000000 0000000 110000 11111",
   "000000 0000000 110000 00000")
  matrix.forEachIndexed{r,s->s.forEachIndexed{c,ch->if(ch=='1')drawRect(ramp,Offset(c*u,r*u),Size(u+.26f,u+.26f))}}
 }
}
fun shortModel(s:String):String=s.substringAfterLast(" / ").take(80)
fun nameFor(count:Int):String{
 val word=when{count%100 in 11..14->"моделей";count%10==1->"модель";count%10 in 2..4->"модели";else->"моделей"}
 return "$count $word"
}
fun share(ctx:Context,s:String){
 ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,s),null))
}
fun copy(ctx:Context,s:String){ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("OMP",s))}

