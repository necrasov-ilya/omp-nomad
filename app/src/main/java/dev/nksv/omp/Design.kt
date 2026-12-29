@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.nksv.omp

import android.content.*
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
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
import androidx.core.view.WindowCompat
import kotlin.math.*
import kotlin.random.Random

val Ground:Color @Composable get()=MaterialTheme.colorScheme.background
val Ink:Color @Composable get()=MaterialTheme.colorScheme.onSurface
val Muted:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
val Quiet:Color @Composable get()=MaterialTheme.colorScheme.outline
val Panel:Color @Composable get()=MaterialTheme.colorScheme.surface
val Surface2:Color @Composable get()=MaterialTheme.colorScheme.surfaceVariant
val LineColor:Color @Composable get()=MaterialTheme.colorScheme.outlineVariant
val Blue:Color @Composable get()=MaterialTheme.colorScheme.primary
val OnBlue:Color @Composable get()=MaterialTheme.colorScheme.onPrimary
val Bubble:Color @Composable get()=MaterialTheme.colorScheme.primaryContainer
val Sky:Color @Composable get()=LocalLink.current
val Mint:Color @Composable get()=MaterialTheme.colorScheme.tertiary
val Alarm:Color @Composable get()=MaterialTheme.colorScheme.error
val Violet:Color @Composable get()=MaterialTheme.colorScheme.secondary
val Mono=FontFamily.Monospace
val Medium=FontWeight.Medium
val Bold=FontWeight.SemiBold
val LocalTouch=staticCompositionLocalOf{true}
val LocalMotion=compositionLocalOf{true}
private val LocalLink=staticCompositionLocalOf{Color.Unspecified}
private val LocalRadius=staticCompositionLocalOf{1f}
private val LocalPaper=staticCompositionLocalOf{false}

@Composable fun rounded(n:Int)=RoundedCornerShape((n*LocalRadius.current).dp)

private fun palette(dark:Boolean,oled:Boolean,accent:Color,finish:Finish,contrast:Boolean):ColorScheme{
 val paper=finish==Finish.PAPER
 fun shade(day:Long,night:Long)=Color(if(dark)night else day)
 fun tone(base:Color,day:Float,night:Float)=if(finish==Finish.TONAL)
  accent.copy(alpha=if(dark)night else day).compositeOver(base) else base
 val ground=when{
  oled->Color.Black
  paper->shade(0xFFF0E8D8,0xFF191613)
  else->tone(shade(0xFFF3F4F7,0xFF101114),.075f,.055f)
 }
 val surface=when{
  paper->shade(0xFFFFF9EE,0xFF2A2520)
  else->tone(if(oled)Color(0xFF19191C) else shade(0xFFFFFFFF,0xFF202125),.035f,.11f)
 }
 val raised=if(paper)shade(0xFFE9DFCD,0xFF39312B) else tone(shade(0xFFE5E7ED,0xFF2D2E33),.095f,.13f)
 val ink=when{
  contrast->if(dark)Color.White else Color.Black
  paper->shade(0xFF241E17,0xFFFFF7E9)
  else->shade(0xFF111217,0xFFF7F7FA)
 }
 val onAccent=if(dark)Color.Black else Color.White
 val bubble=accent.copy(alpha=if(dark).29f else .16f).compositeOver(surface)
 val base=if(dark)darkColorScheme() else lightColorScheme()
 return base.copy(
  primary=accent,onPrimary=onAccent,primaryContainer=bubble,onPrimaryContainer=ink,
  secondary=shade(0xFF5C34A7,0xFFCAB6FF),onSecondary=onAccent,secondaryContainer=raised,onSecondaryContainer=ink,
  tertiary=shade(0xFF006346,0xFF75EAC0),onTertiary=onAccent,
  error=shade(0xFFAA1727,0xFFFF9891),onError=onAccent,
  background=ground,onBackground=ink,surface=surface,onSurface=ink,surfaceVariant=raised,
  onSurfaceVariant=ink.copy(alpha=if(contrast).94f else .78f).compositeOver(surface),
  outline=ink.copy(alpha=if(contrast).85f else .67f).compositeOver(surface),
  outlineVariant=ink.copy(alpha=if(contrast).22f else .11f),surfaceTint=accent,
  surfaceContainerLowest=ground,surfaceContainerLow=surface,surfaceContainer=surface,
  surfaceContainerHigh=raised,surfaceContainerHighest=raised
 )
}

private fun typography(family:FontFamily):Typography{
 val base=Typography()
 return base.copy(
  bodyLarge=base.bodyLarge.copy(fontFamily=family),bodyMedium=base.bodyMedium.copy(fontFamily=family),
  bodySmall=base.bodySmall.copy(fontFamily=family),labelLarge=base.labelLarge.copy(fontFamily=family),
  labelMedium=base.labelMedium.copy(fontFamily=family),labelSmall=base.labelSmall.copy(fontFamily=family),
  titleLarge=base.titleLarge.copy(fontFamily=family),titleMedium=base.titleMedium.copy(fontFamily=family),
  titleSmall=base.titleSmall.copy(fontFamily=family),headlineSmall=base.headlineSmall.copy(fontFamily=family)
 )
}

@Composable fun PocketTheme(appearance:Appearance?=null,content:@Composable ()->Unit){
 val look=appearance?.look?:DefaultLook
 val dark=when(look.theme){
  ThemeMode.SYSTEM->isSystemInDarkTheme()
  ThemeMode.LIGHT->false
  ThemeMode.DARK,ThemeMode.OLED->true
 }
 val accent=look.accent.color(dark)
 val colors=remember(dark,look.theme,accent,look.finish,look.contrast){
  palette(dark,look.theme==ThemeMode.OLED,accent,look.finish,look.contrast)
 }
 val link=remember(colors){colors.onSurface.copy(alpha=.19f).compositeOver(colors.primary)}
 val type=remember(look.font){typography(look.font.family)}
 val radius=look.corners.factor
 val shapes=remember(radius){
  fun corner(n:Int)=RoundedCornerShape((n*radius).dp)
  Shapes(extraSmall=corner(5),small=corner(10),medium=corner(14),large=corner(20),extraLarge=corner(28))
 }
 val system=LocalDensity.current
 val density=remember(system,look.scale){
  if(look.scale==100)system else Density(system.density,system.fontScale*look.scale/100f)
 }
 val duration=rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor?:1f
 LocalActivity.current?.window?.let{window->
  SideEffect{
   WindowCompat.getInsetsController(window,window.decorView).apply{
    isAppearanceLightStatusBars=!dark
    isAppearanceLightNavigationBars=!dark
   }
  }
 }
 CompositionLocalProvider(
  LocalDensity provides density,LocalMotion provides (!look.reduceMotion&&duration>0f),
  LocalRadius provides radius,LocalLink provides link,LocalPaper provides (look.finish==Finish.PAPER),
  LocalContentColor provides colors.onSurface
 ){
  MaterialTheme(colorScheme=colors,typography=type,shapes=shapes,content=content)
 }
}

// One small repeatable fibre tile. Apply it under content, never over type, icons or the OLED ground.
private val fibres by lazy {
 val edge=144
 val random=Random(72)
 val pixels=IntArray(edge*edge){
  val a=random.nextInt(13) shl 24
  if(random.nextBoolean())a or 0x00FFE8C5 else a or 0x0041260F
 }
 repeat(120){
  val start=random.nextInt(pixels.size-5)
  val color=if(random.nextBoolean())0x10FFF1D8 else 0x10361E0A
  repeat(random.nextInt(2,6)){pixels[start+it]=color}
 }
 val image=Bitmap.createBitmap(pixels,edge,edge,Bitmap.Config.ARGB_8888).asImageBitmap()
 ShaderBrush(ImageShader(image,TileMode.Repeated,TileMode.Repeated))
}
@Composable private fun Modifier.layer(color:Color):Modifier{
 val plain=background(color)
 return if(LocalPaper.current)plain.background(fibres) else plain
}

@Composable fun touch(onClick:()->Unit):()->Unit{
 val h=LocalHapticFeedback.current
 val enabled=LocalTouch.current
 return {if(enabled)h.performHapticFeedback(HapticFeedbackType.TextHandleMove);onClick()}
}
@Composable fun Glyph(icon:Int,tint:Color=Ink,size:Int=21,label:String?=null,mod:Modifier=Modifier){
 Icon(painterResource(icon),label,mod.size(size.dp),tint=tint)
}
@Composable fun Round(icon:Int,label:String,bg:Color=Surface2,tint:Color=Ink,size:Int=48,glyph:Int=22,onTap:()->Unit){
 Box(Modifier.size(size.dp).clip(CircleShape).background(bg).clickable(role=Role.Button,onClick=touch(onTap)),contentAlignment=Alignment.Center){
  Glyph(icon,tint,glyph,label)
 }
}
@Composable fun Head(title:String,leftIcon:Int=R.drawable.ic_arrow_left,onBack:()->Unit,right:@Composable ()->Unit={}){
 Box(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=9.dp).heightIn(min=48.dp)){
  Box(Modifier.align(Alignment.CenterStart)){Round(leftIcon,if(leftIcon==R.drawable.ic_arrow_left)"Назад" else "Меню",onTap=onBack)}
  Text(title,Modifier.align(Alignment.Center).padding(horizontal=55.dp).semantics{heading()},color=Ink,fontSize=18.sp,lineHeight=23.sp,fontWeight=Medium,maxLines=2,textAlign=TextAlign.Center,overflow=TextOverflow.Ellipsis)
  Box(Modifier.align(Alignment.CenterEnd)){right()}
 }
}
@Composable fun Dot(color:Color,size:Int=7){Box(Modifier.size(size.dp).background(color,CircleShape))}
@Composable fun Primary(text:String,enabled:Boolean=true,background:Color=Blue,fg:Color=OnBlue,icon:Int=0,onTap:()->Unit){
 Row(Modifier.fillMaxWidth().heightIn(min=54.dp).clip(rounded(27)).background(if(enabled)background else Surface2)
   .clickable(enabled=enabled,role=Role.Button,onClick=touch(onTap)).padding(horizontal=16.dp,vertical=11.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
   if(icon!=0){Glyph(icon,if(enabled)fg else Quiet,20);Spacer(Modifier.width(8.dp))}
   Text(text,fontSize=16.sp,lineHeight=21.sp,fontWeight=Bold,color=if(enabled)fg else Quiet,textAlign=TextAlign.Center)
 }
}
@Composable fun Tag(label:String,selected:Boolean=false,icon:Int=0,onTap:()->Unit){
 Row(Modifier.heightIn(min=40.dp).clip(rounded(20)).background(if(selected)Blue else Surface2)
  .selectable(selected,role=Role.RadioButton,onClick=touch(onTap)).padding(horizontal=15.dp,vertical=8.dp),
  horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
  val c=if(selected)OnBlue else Ink
  if(icon!=0)Glyph(icon,c,16)
  Text(label,color=c,fontSize=14.sp,maxLines=1,fontWeight=Medium)
 }
}

@Composable fun ChoiceBar(options:List<String>,selected:Int,onSelect:(Int)->Unit){
 val style=LocalTextStyle.current.copy(fontWeight=Medium,fontSize=14.sp,lineHeight=19.sp,letterSpacing=0.sp)
 val measurer=rememberTextMeasurer()
 val density=LocalDensity.current
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val color=Blue
 val radius=LocalRadius.current
 val motion=LocalMotion.current
 val latestSelect by rememberUpdatedState(onSelect)
 BoxWithConstraints(Modifier.fillMaxWidth().clip(rounded(24)).layer(Surface2).padding(4.dp).selectableGroup()){
  val width=constraints.maxWidth
  val (stacked,cellHeight)=remember(width,options,style,measurer,density){
   with(density){
    val pad=10.dp.roundToPx()
    val stack=options.any{measurer.measure(it,style,softWrap=false).size.width+pad>width/options.size}
    val textWidth=if(stack)width else width/options.size
    val space=Constraints(maxWidth=(textWidth-pad).coerceAtLeast(1))
    val height=options.maxOf{measurer.measure(it,style,constraints=space).size.height}
    stack to maxOf(48.dp,height.toDp()+14.dp)
   }
  }
  var drag by remember(options,stacked){mutableFloatStateOf(Float.NaN)}
  val sliding=!drag.isNaN()
  val position=animateFloatAsState(if(sliding)drag else selected.toFloat(),
   animationSpec=if(motion&&!sliding)tween(190,easing=FastOutSlowInEasing) else snap(),label="choice")
  val active by remember(position){derivedStateOf{position.value.roundToInt()}}
  val track=Modifier.fillMaxWidth().drawBehind{
   val w=if(stacked)size.width else size.width/options.size
   val h=if(stacked)size.height/options.size else size.height
   val index=if(rtl&&!stacked)options.lastIndex-position.value else position.value
   val origin=if(stacked)Offset(0f,index*h) else Offset(index*w,0f)
   drawRoundRect(color,origin,Size(w,h),CornerRadius(min(20.dp.toPx()*radius,min(w,h)/2f)))
  }.pointerInput(options,stacked,rtl){
   fun slide(point:Offset){
    val fraction=when{stacked->point.y/size.height;rtl->1f-point.x/size.width;else->point.x/size.width}
    drag=(fraction*options.size-.5f).coerceIn(0f,options.lastIndex.toFloat())
   }
   fun finish(){
    val next=drag.roundToInt()
    drag=Float.NaN
    latestSelect(next)
   }
   fun cancel(){drag=Float.NaN}
   // Large labels stack. A long press then drags vertically without taking over page scrolling.
   if(stacked)detectDragGesturesAfterLongPress(::slide,::finish,::cancel){change,_->slide(change.position)}
   else detectHorizontalDragGestures(::slide,::finish,::cancel){change,_->slide(change.position)}
  }
  @Composable fun choice(index:Int,mod:Modifier){
   Box(mod.height(cellHeight).clip(rounded(20))
    .selectable(index==selected,role=Role.RadioButton,onClick=touch{onSelect(index)})
    .padding(horizontal=5.dp),contentAlignment=Alignment.Center){
    Text(options[index],style=style,color=if(active==index)OnBlue else Ink,textAlign=TextAlign.Center)
   }
  }
  if(stacked)Column(track){options.indices.forEach{choice(it,Modifier.fillMaxWidth())}}
  else Row(track){options.indices.forEach{choice(it,Modifier.weight(1f))}}
 }
}
@Composable fun Section(title:String){
 Text(title,color=Muted,fontSize=14.sp,fontWeight=Medium,modifier=Modifier.padding(start=5.dp,top=20.dp,bottom=11.dp).semantics{heading()})
}
@Composable fun Group(bg:Color=Panel,items:@Composable ColumnScope.()->Unit){
 Column(Modifier.fillMaxWidth().clip(rounded(24)).layer(bg),content=items)
}
@Composable fun Rule(){HorizontalDivider(color=LineColor,modifier=Modifier.padding(start=48.dp))}
@Composable fun Item(icon:Int,title:String,detail:String="",tint:Color=Ink,extra:String="",arrow:Boolean=true,toggle:Boolean?=null,action:()->Unit){
 val click=touch(action)
 val hit=if(toggle==null)Modifier.clickable(onClick=click) else Modifier.toggleable(toggle,role=Role.Switch){click()}
 Row(Modifier.fillMaxWidth().then(hit).heightIn(min=56.dp).padding(horizontal=15.dp,vertical=if(toggle==null)13.dp else 5.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
  Glyph(icon,tint,21)
  Column(Modifier.weight(1f)){
   Text(title,color=tint,fontSize=15.5.sp,lineHeight=20.sp,overflow=TextOverflow.Ellipsis)
   if(detail.isNotBlank())Text(detail,fontSize=13.sp,lineHeight=18.sp,color=Muted,modifier=Modifier.padding(top=3.dp))
  }
  if(extra.isNotEmpty())Text(extra,fontSize=13.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=125.dp))
  if(toggle!=null)Switch(toggle,null,colors=SwitchDefaults.colors(
   checkedThumbColor=OnBlue,checkedTrackColor=Blue,checkedBorderColor=Color.Transparent,
   uncheckedThumbColor=Ink,uncheckedTrackColor=Ink.copy(alpha=.19f).compositeOver(Surface2),uncheckedBorderColor=Color.Transparent))
  else if(arrow)Glyph(R.drawable.ic_chevron_right,Quiet,17)
 }
}
@Composable fun Field(value:String,hint:String,icon:Int=0,password:Boolean=false,lines:Int=1,onChange:(String)->Unit){
 var visible by remember{mutableStateOf(false)}
 Row(Modifier.fillMaxWidth().clip(rounded(if(lines==1)28 else 20)).layer(Surface2).padding(start=16.dp,end=6.dp).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically){
  if(icon!=0){Glyph(icon,Muted,20);Spacer(Modifier.width(10.dp))}
  BasicTextField(value,onChange,Modifier.weight(1f).padding(vertical=11.dp),
   textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=15.5.sp,lineHeight=22.sp),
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
 val corner=(30*LocalRadius.current).dp
 ModalBottomSheet(onDismissRequest=close,sheetState=state,containerColor=Panel,contentColor=Ink,
  scrimColor=Color.Black.copy(.58f),shape=RoundedCornerShape(topStart=corner,topEnd=corner),dragHandle=null){
   Column(Modifier.fillMaxWidth().layer(Color.Transparent).padding(horizontal=18.dp).padding(bottom=15.dp)){
    Box(Modifier.fillMaxWidth().padding(top=10.dp,bottom=10.dp),contentAlignment=Alignment.Center){Box(Modifier.size(39.dp,4.dp).background(Ink.copy(.28f),CircleShape))}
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
 val tint=if(Panel.luminance()>.5f)Color.Black.copy(alpha=.48f).compositeOver(v.tint) else v.tint
 Glyph(v.icon,tint,size)
}
private val wordmarkRows=arrayOf(
 "011110 1100100 111110 00000",
 "110011 1111110 110011 00000",
 "110011 1101011 110011 00000",
 "110011 1101011 111110 00000",
 "011110 1101011 110000 00000",
 "000000 0000000 110000 11111",
 "000000 0000000 110000 00000")
@Composable fun Wordmark(mod:Modifier=Modifier){
 val color=Sky
 Canvas(mod.semantics{contentDescription="OMP Pocket"}.aspectRatio(27f/7f)){
  val u=size.width/27f
  wordmarkRows.forEachIndexed{r,s->
   val y=round(r*u)
   s.forEachIndexed{c,ch->if(ch=='1'){
    val x=round(c*u)
    drawRect(color,Offset(x,y),Size(round((c+1)*u)-x,round((r+1)*u)-y))
   }}
  }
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

