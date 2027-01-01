@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.nksv.omp

import androidx.compose.ui.res.stringResource

import android.content.*
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import kotlinx.coroutines.launch
import kotlin.math.*

val Ground:Color @Composable get()=MaterialTheme.colorScheme.background
val Ink:Color @Composable get()=MaterialTheme.colorScheme.onSurface
val Muted:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
val Quiet:Color @Composable get()=MaterialTheme.colorScheme.outline
val Panel:Color @Composable get()=MaterialTheme.colorScheme.surface
val Surface2:Color @Composable get()=MaterialTheme.colorScheme.surfaceVariant
val LineColor:Color @Composable get()=MaterialTheme.colorScheme.outlineVariant
// Solid controls keep the exact brand dye. Material also uses primary as
// text and selection ink, so that role must remain legible on dark surfaces.
val Blue:Color @Composable get()=if(LocalLook.current.graphiteAccent)Color(GraphiteAccent) else MaterialTheme.colorScheme.primary
val OnBlue:Color @Composable get()=if(LocalLook.current.graphiteAccent)Color.White else MaterialTheme.colorScheme.onPrimary
val Bubble:Color @Composable get()=MaterialTheme.colorScheme.primaryContainer
val Sky:Color @Composable get()=LocalLink.current
val Mint:Color @Composable get()=MaterialTheme.colorScheme.tertiary
val Alarm:Color @Composable get()=MaterialTheme.colorScheme.error
val Violet:Color @Composable get()=MaterialTheme.colorScheme.secondary
val Mono=FontFamily.Monospace
val Medium=FontWeight.Medium
val Bold=FontWeight.SemiBold
internal val LocalCompactUi=staticCompositionLocalOf{true}
val LocalTouch=staticCompositionLocalOf{true}
val LocalMotion=compositionLocalOf{true}
private val LocalLink=staticCompositionLocalOf{Color.Unspecified}
private val LocalRadius=staticCompositionLocalOf{1f}
internal val LocalLook=staticCompositionLocalOf{DefaultLook}
internal val LocalPartner=staticCompositionLocalOf{Color.Unspecified}
internal val RowGap:Dp @Composable get()=LocalLook.current.spacing.delta.dp

@Composable fun rounded(n:Int)=RoundedCornerShape((n*LocalRadius.current).dp)

// Keep text on the most demanding surface legible even with a custom accent or a system palette.
private fun Color.readableOn(bg:Color,dark:Boolean):Color{
 val backdrop=bg.luminance()+.05f
 fun enough(c:Color):Boolean{
  val light=c.luminance()+.05f
  return if(dark)light>=4.5f*backdrop else backdrop>=4.5f*light
 }
 if(enough(this))return this
 val end=if(dark)Color.White else Color.Black
 var low=0f
 var high=1f
 repeat(8){
  val mid=(low+high)*.5f
  if(enough(lerp(this,end,mid)))high=mid else low=mid
 }
 return lerp(this,end,high)
}

internal fun palette(pack:PackColors,dark:Boolean,look:Look):ColorScheme{
 val accent=if(look.accent==Accent.CUSTOM)Color(look.custom) else look.accent.color(dark,pack.accent)
 val contrast=look.highContrast
 fun shade(day:Long,night:Long)=Color(if(dark)night else day)
 val edge=if(dark)Color.White else Color.Black
 fun tone(base:Color,amount:Float)=when(look.finish){
  Finish.SOLID->base
  Finish.GLASS->accent.copy(alpha=.055f*amount).compositeOver(base)
  Finish.SOFT->accent.copy(alpha=.105f*amount).compositeOver(base)
 }
 val ground=if(look.black)Color.Black else tone(pack.ground,.62f)
 val surface=tone(pack.panel,1f)
 val raised=tone(pack.surface,1.08f)
 fun limiting(a:Color,b:Color)=if((a.luminance()>b.luminance())==dark)a else b
 val baseTone=limiting(ground,limiting(surface,raised))
 // Allow for highlights in the finish, not just the unpainted swatch.
 val lift=when(look.finish){
  Finish.SOLID->0f
  Finish.SOFT,Finish.GLASS->if(dark).05f else 0f
 }
 val backdrop=if(lift==0f)baseTone else edge.copy(alpha=lift).compositeOver(baseTone)
 val primary=(if(dark&&look.graphiteAccent)Color(0xFFFF8FB5) else accent).readableOn(backdrop,dark)
 val onAccent=if(dark)Color.Black else Color.White
 val bubble=(if(look.graphiteAccent)accent else primary).copy(alpha=if(dark).24f else .14f).compositeOver(surface)
 val ink=if(contrast)edge else pack.ink.readableOn(limiting(bubble,backdrop),dark)
 val base=if(dark)darkColorScheme() else lightColorScheme()
 fun label(opacity:Float)=ink.copy(alpha=opacity).compositeOver(surface).readableOn(backdrop,dark)
 val partner=pack.partner.readableOn(backdrop,dark)
 return base.copy(
  primary=primary,onPrimary=onAccent,primaryContainer=bubble,onPrimaryContainer=ink,
  secondary=partner,onSecondary=onAccent,secondaryContainer=raised,onSecondaryContainer=ink,
  tertiary=shade(0xFF006346,0xFF75EAC0).readableOn(backdrop,dark),onTertiary=onAccent,
  error=shade(0xFFAA1727,0xFFFF9891).readableOn(backdrop,dark),
  background=ground,onBackground=ink,surface=surface,onSurface=ink,surfaceVariant=raised,
  onSurfaceVariant=label(if(contrast).94f else .78f),outline=label(if(contrast).85f else .67f),
  outlineVariant=ink.copy(alpha=if(contrast).22f else .11f),surfaceTint=primary,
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

// First run is always on black. Keep sheet surfaces, links and text in the
// same palette even when the user has selected a light application theme.
@Composable internal fun IntroTheme(content:@Composable ()->Unit){
 val pack=DefaultLook.pack.swatch(true)
 val colors=remember(pack){palette(pack,true,DefaultLook).copy(
  background=Color.Black,onBackground=Color.White,surface=Color(0xFF151519),
  onSurface=Color.White,onSurfaceVariant=Color(0xFFBEBEC8),primary=Color(0xFFFF94AF),onPrimary=Color.Black)}
 CompositionLocalProvider(LocalLink provides colors.primary,LocalContentColor provides colors.onSurface){
  MaterialTheme(colorScheme=colors,content=content)
 }
}

@Composable fun PocketTheme(appearance:Appearance?=null,darkBars:Boolean=false,content:@Composable ()->Unit){
 val saved=appearance?.look?:DefaultLook
 val duration=rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor?:1f
 val look=remember(saved,duration){saved.effective(duration>0f)}
 val dark=when(look.theme){
  ThemeMode.SYSTEM->isSystemInDarkTheme()
  ThemeMode.LIGHT->false
  else->true
 }
 val pack=look.pack.swatch(dark)
 val colors=remember(dark,look.theme,look.pack,pack,look.custom,look.accent,look.finish,look.contrast){palette(pack,dark,look)}
 val link=remember(colors){colors.onSurface.copy(alpha=.13f).compositeOver(colors.primary)}
 val type=remember(look.font){typography(look.font.family)}
 val radius=look.corners.factor
 val shapes=remember(radius){
  fun corner(n:Int)=RoundedCornerShape((n*radius).dp)
  Shapes(extraSmall=corner(5),small=corner(10),medium=corner(14),large=corner(20),extraLarge=corner(28))
 }
 val system=LocalDensity.current
 val density=remember(system,look.scale,look.font){
  val scale=look.scale/100f*(if(look.font==Lettering.SERIF)1.06f else 1f)
  if(scale==1f)system else Density(system.density,system.fontScale*scale)
 }
 LocalActivity.current?.window?.let{window->
  LaunchedEffect(window,dark,darkBars){
   WindowCompat.getInsetsController(window,window.decorView).apply{
    isAppearanceLightStatusBars=!dark&&!darkBars
    isAppearanceLightNavigationBars=!dark&&!darkBars
   }
  }
 }
 CompositionLocalProvider(
  LocalDensity provides density,LocalMotion provides (look.motion!=Motion.OFF),
  LocalRadius provides radius,LocalLink provides link,LocalLook provides look,LocalPartner provides pack.partner,
  LocalContentColor provides colors.onSurface
 ){
  MaterialTheme(colorScheme=colors,typography=type,shapes=shapes,content=content)
 }
}

@Composable fun touch(onClick:()->Unit):()->Unit{
 val pulse=rememberPulse()
 return {pulse(Pulse.Tick);onClick()}
}
@Composable fun Glyph(icon:Int,tint:Color=Ink,size:Int=21,label:String?=null,mod:Modifier=Modifier){
 Icon(painterResource(icon),label,mod.size(size.dp),tint=tint)
}
internal val HeaderHeight=60.dp
internal val HeaderTone:Color @Composable get()=if(LocalLook.current.black)Ground else Panel
internal val HeaderGap:Dp @Composable get()=when{
 LocalConfiguration.current.screenHeightDp<480->8.dp
 else->15.dp+RowGap*.5f
}
private val LocalHeader=compositionLocalOf{false}

@Composable fun Round(icon:Int,label:String,bg:Color=Surface2,tint:Color=Ink,size:Int=48,glyph:Int=22,onTap:()->Unit){
 val header=LocalHeader.current
 val compact=LocalCompactUi.current
 val visual=when{header->48;compact->minOf(size,41);else->size}
 val face=if(bg==Surface2)Modifier.pane(bg,visual/2) else Modifier.clip(CircleShape).background(bg)
 val pulse=rememberPulse()
 val press=if(icon==R.drawable.ic_ellipsis_vertical||icon==R.drawable.ic_panel_left)Pulse.Open else Pulse.Tick
 val source=remember{androidx.compose.foundation.interaction.MutableInteractionSource()}
 TooltipBox(positionProvider=TooltipDefaults.rememberPlainTooltipPositionProvider(),
  tooltip={PlainTooltip{Text(label)}},state=rememberTooltipState()){
  // Keep the entire cell clickable, including the space outside the painted circle.
  Box(Modifier.size(maxOf(48,visual).dp).clickable(source,null,role=Role.Button){pulse(press);onTap()},
   contentAlignment=Alignment.Center){
   Box(Modifier.size(visual.dp).then(face).indication(source,LocalIndication.current),contentAlignment=Alignment.Center){
    Glyph(icon,tint,when{header->20;compact->minOf(glyph,19);else->glyph},label)
   }
  }
 }
}
@Composable internal fun HeaderRow(content:@Composable RowScope.()->Unit)=
 HeaderRow(Modifier.padding(bottom=HeaderGap).background(HeaderTone),content)

@Composable internal fun HeaderRow(modifier:Modifier,content:@Composable RowScope.()->Unit){
 CompositionLocalProvider(LocalHeader provides true,LocalFrost provides null){
  Row(modifier.fillMaxWidth().padding(horizontal=13.dp).heightIn(min=HeaderHeight),
   verticalAlignment=Alignment.CenterVertically,content=content)
 }
}
@Composable fun Head(title:String,leftIcon:Int=R.drawable.ic_arrow_left,onBack:()->Unit,right:@Composable ()->Unit={}){
 HeaderRow{
  Round(leftIcon,if(leftIcon==R.drawable.ic_arrow_left)bi("Назад","Back") else bi("Меню","Menu"),onTap=onBack)
  Text(title,Modifier.weight(1f).padding(horizontal=7.dp).semantics{heading()},color=Ink,fontSize=16.sp,lineHeight=22.sp,
   fontWeight=Medium,maxLines=2,textAlign=TextAlign.Center,overflow=TextOverflow.Ellipsis)
  Box(Modifier.widthIn(min=48.dp),contentAlignment=Alignment.CenterEnd){right()}
 }
}
@Composable fun Dot(color:Color,size:Int=7){Box(Modifier.size(size.dp).background(color,CircleShape))}
@Composable fun Primary(text:String,enabled:Boolean=true,background:Color=Blue,fg:Color=OnBlue,icon:Int=0,onTap:()->Unit){
 val compact=LocalCompactUi.current
 Row(Modifier.fillMaxWidth().heightIn(min=if(compact)48.dp+RowGap.coerceAtLeast(0.dp) else 54.dp+RowGap).pane(if(enabled)background else Surface2,27,solidInk=true)
   .clickable(enabled=enabled,role=Role.Button,onClick=touch(onTap)).padding(horizontal=16.dp,vertical=11.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
   if(icon!=0){Glyph(icon,if(enabled)fg else Quiet,20);Spacer(Modifier.width(8.dp))}
   Text(text,fontSize=if(compact)14.5.sp else 16.sp,lineHeight=21.sp,fontWeight=Bold,color=if(enabled)fg else Quiet,textAlign=TextAlign.Center)
 }
}
// Route presses from the larger accessibility target to the actual painted face.
@Composable internal fun SelectableCell(selected:Boolean,modifier:Modifier,face:Modifier,shape:Shape,
 color:Color=Color.Transparent,role:Role=Role.RadioButton,onClick:()->Unit,content:@Composable BoxScope.()->Unit){
 val press=remember{MutableInteractionSource()}
 Box(modifier.selectable(selected,press,null,role=role,onClick=touch(onClick)),contentAlignment=Alignment.Center){
  Box(face.clip(shape).background(color).indication(press,LocalIndication.current),
   contentAlignment=Alignment.Center,content=content)
 }
}

@Composable fun Tag(label:String,selected:Boolean=false,icon:Int=0,onTap:()->Unit){
 SelectableCell(selected,Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp),Modifier.heightIn(min=40.dp),
  rounded(20),if(selected)Blue else Surface2,onClick=onTap){
  Row(Modifier.padding(horizontal=15.dp,vertical=8.dp),
   horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
   val c=if(selected)OnBlue else Ink
   if(icon!=0)Glyph(icon,c,16)
   Text(label,color=c,fontSize=14.sp,maxLines=1,fontWeight=Medium)
  }
 }
}

@Composable fun ChoiceBar(options:List<String>,selected:Int,onSelect:(Int)->Unit){
 val compact=LocalCompactUi.current
 val style=LocalTextStyle.current.copy(fontWeight=Medium,fontSize=if(compact)13.5.sp else 14.sp,lineHeight=19.sp,letterSpacing=0.sp)
 val measurer=rememberTextMeasurer()
 val density=LocalDensity.current
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 val color=if(compact)Ink.copy(alpha=.105f).compositeOver(Surface2) else Blue
 val radius=LocalRadius.current
 val motion=LocalMotion.current
 val latestSelect by rememberUpdatedState(onSelect)
  BoxWithConstraints(Modifier.fillMaxWidth().pane(Surface2,if(compact)18 else 24)
  .padding(if(compact)0.dp else 4.dp).selectableGroup()){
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
   val inset=if(compact)4.dp.toPx() else 0f
   val r=min((if(compact)14.dp else 20.dp).toPx()*radius,min(w,h)/2f)
   drawRoundRect(color,origin+Offset(inset,inset),Size((w-2*inset).coerceAtLeast(0f),h-2*inset),CornerRadius(r))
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
   SelectableCell(index==selected,mod.height(cellHeight),Modifier.fillMaxSize().padding(if(compact)4.dp else 0.dp),
    rounded(if(compact)14 else 20),onClick={onSelect(index)}){
    Text(options[index],modifier=Modifier.padding(horizontal=if(compact)1.dp else 5.dp),style=style,
     color=if(compact){if(active==index)Ink else Muted}else if(active==index)OnBlue else Ink,textAlign=TextAlign.Center)
   }
  }
  if(stacked)Column(track){options.indices.forEach{choice(it,Modifier.fillMaxWidth())}}
  else Row(track){options.indices.forEach{choice(it,Modifier.weight(1f))}}
 }
}
@Composable fun Section(title:String){
 val compact=LocalCompactUi.current
 Text(title,color=Muted,fontSize=if(compact)13.sp else 14.sp,fontWeight=Medium,modifier=Modifier.padding(start=5.dp,top=if(compact)14.dp else 20.dp,bottom=if(compact)7.dp else 11.dp).semantics{heading()})
}
@Composable fun Group(bg:Color=Panel,items:@Composable ColumnScope.()->Unit){
 Column(Modifier.fillMaxWidth().pane(bg,if(LocalCompactUi.current)19 else 24),content=items)
}
// The outer clip rounds only the exposed ends, even when search leaves a single row.
private val LocalTile=staticCompositionLocalOf{Color.Unspecified}
private val LocalSymbols=staticCompositionLocalOf{false}
@Composable internal fun SettingGroup(bg:Color=Color.Unspecified,symbols:Boolean=bg==Color.Unspecified,items:@Composable ColumnScope.()->Unit){
 CompositionLocalProvider(LocalTile provides (if(bg.isSpecified)bg else Panel),LocalSymbols provides symbols){
  Column(Modifier.fillMaxWidth().clip(rounded(17)),content=items)
 }
}
@Composable internal fun Modifier.settingTile():Modifier{
 val tile=LocalTile.current
 return if(tile==Color.Unspecified)this else pane(tile,4)
}
@Composable fun Rule(){
 if(LocalTile.current!=Color.Unspecified)Spacer(Modifier.height(2.dp))
 else HorizontalDivider(color=LineColor,modifier=Modifier.padding(start=48.dp))
}

@Composable private fun PreferenceSwitch(checked:Boolean){
 val fraction=animateFloatAsState(if(checked)1f else 0f,
  if(LocalMotion.current)tween(160,easing=FastOutSlowInEasing) else snap(),label="switch")
 val off=Ink.copy(alpha=.26f).compositeOver(Surface2)
 val on=Blue
 val thumb=if(on.luminance()>.52f)Color(0xFF16181B) else Color.White
 Canvas(Modifier.size(39.dp,22.dp)){
  val f=fraction.value
  val track=lerp(off,on,f)
  val r=size.height/2f
  val x=r+(size.width-2*r)*(if(layoutDirection==LayoutDirection.Rtl)1f-f else f)
  drawRoundRect(track,cornerRadius=CornerRadius(r))
  drawCircle(lerp(Color.White,thumb,f),r-2.dp.toPx(),Offset(x,r))
 }
}
@Composable internal fun SettingSymbol(icon:Int,tint:Color,size:Int){
 val look=LocalLook.current
 if(!LocalSymbols.current||!look.colorIcons){
  Glyph(icon,tint,size)
  return
 }
 val dark=Panel.luminance()<.5f
 val color=if(tint!=Ink)tint else if(look.highContrast||look.accent==Accent.MONO)Sky else when(icon){
  R.drawable.ic_terminal,R.drawable.ic_vibrate,R.drawable.ic_shield_check,R.drawable.ic_activity->Violet
  R.drawable.ic_clock,R.drawable.ic_list_tree,R.drawable.ic_book_open->if(dark)Color(0xFFFFC371) else Color(0xFF954B09)
  R.drawable.ic_globe,R.drawable.ic_layers,R.drawable.ic_info->if(dark)Color(0xFF81C2FF) else Color(0xFF165AB2)
  R.drawable.ic_brain,R.drawable.ic_sparkles->if(dark)Color(0xFFC7A6FF) else Color(0xFF6D33A6)
  else->Sky
 }
 val shape=rounded(10)
 Box(Modifier.size(29.dp).background(color.copy(.13f),shape).border(1.dp,color.copy(.09f),shape),
  contentAlignment=Alignment.Center){Glyph(icon,color,size)}
}
@Composable fun Item(icon:Int,title:String,detail:String="",tint:Color=Ink,extra:String="",arrow:Boolean=true,toggle:Boolean?=null,action:()->Unit){
 val pulse=rememberPulse()
 val compact=LocalCompactUi.current
 val click={pulse(if(toggle==null)Pulse.Tick else Pulse.Confirm);action()}
 val hit=if(toggle==null)Modifier.clickable(role=Role.Button,onClick=click) else Modifier.toggleable(toggle,role=Role.Switch){click()}
 val stackExtra=extra.isNotEmpty()&&(LocalDensity.current.fontScale>1.25f||LocalConfiguration.current.screenWidthDp<360)
 val height=if(compact)maxOf(48.dp,48.dp+RowGap*2) else 56.dp+RowGap*2
 val padding=if(compact)maxOf(4.dp,8.dp+RowGap) else (if(toggle==null)13.dp else 5.dp)+RowGap
 Row(Modifier.fillMaxWidth().settingTile().then(hit).heightIn(min=height).padding(horizontal=if(compact)14.dp else 15.dp,vertical=padding),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(compact)11.dp else 13.dp)){
  SettingSymbol(icon,tint,if(compact)18 else 21)
  Column(Modifier.weight(1f)){
   Text(title,color=tint,fontSize=if(compact)14.5.sp else 15.5.sp,lineHeight=20.sp,overflow=TextOverflow.Ellipsis)
   if(detail.isNotBlank())Text(detail,fontSize=if(compact)12.5.sp else 13.sp,lineHeight=if(compact)17.sp else 18.sp,color=Muted,modifier=Modifier.padding(top=if(compact)1.dp else 3.dp))
   if(stackExtra)Text(extra,fontSize=13.sp,lineHeight=18.sp,color=Muted,maxLines=2,overflow=TextOverflow.Ellipsis)
  }
  if(extra.isNotEmpty()&&!stackExtra)Text(extra,fontSize=13.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=125.dp))
  if(toggle!=null&&compact)PreferenceSwitch(toggle)
  else if(toggle!=null)Switch(toggle,null,colors=SwitchDefaults.colors(
   checkedThumbColor=OnBlue,checkedTrackColor=Blue,checkedBorderColor=Color.Transparent,
   uncheckedThumbColor=Ink,uncheckedTrackColor=Ink.copy(alpha=.19f).compositeOver(Surface2),uncheckedBorderColor=Color.Transparent))
  else if(arrow)Glyph(R.drawable.ic_chevron_right,Quiet,17)
 }
}
@Composable fun Field(value:String,hint:String,icon:Int=0,password:Boolean=false,lines:Int=1,onChange:(String)->Unit){
 var visible by remember{mutableStateOf(false)}
 Row(Modifier.fillMaxWidth().pane(Surface2,if(lines==1)28 else 20).padding(start=16.dp,end=6.dp).heightIn(min=maxOf(48.dp,50.dp+RowGap)),verticalAlignment=Alignment.CenterVertically){
  if(icon!=0){Glyph(icon,Muted,20);Spacer(Modifier.width(10.dp))}
  BasicTextField(value,onChange,Modifier.weight(1f).semantics{if(value.isNotEmpty())contentDescription=hint}.padding(vertical=11.dp),
   textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=15.5.sp,lineHeight=22.sp),
   cursorBrush=SolidColor(Sky),maxLines=lines,singleLine=lines==1,
   keyboardOptions=KeyboardOptions(autoCorrectEnabled=false,keyboardType=if(password)KeyboardType.Password else KeyboardType.Text),
   visualTransformation=if(password&&!visible)PasswordVisualTransformation() else VisualTransformation.None,
   decorationBox={inner->Box{if(value.isEmpty())Text(hint,color=Quiet,fontSize=15.sp,lineHeight=21.sp,maxLines=lines,overflow=TextOverflow.Ellipsis);inner()}})
  if(password)Round(if(visible)R.drawable.ic_eye_off else R.drawable.ic_eye,stringResource(if(visible)R.string.nav_hide_key else R.string.nav_show_key),Color.Transparent,Muted,42,19){visible=!visible}
  else if(value.isNotEmpty())Round(R.drawable.ic_x,bi("Очистить","Clear"),Color.Transparent,Muted,40,17){onChange("")}
 }
}
@Composable fun Sheet(vm:Pocket,title:String,close:()->Unit={vm.sheet=PocketSheet.None},handleBack:Boolean=true,canDismiss:Boolean=true,content:@Composable ColumnScope.()->Unit){
 val allowed by rememberUpdatedState(canDismiss)
 val state=rememberModalBottomSheetState(skipPartiallyExpanded=true,confirmValueChange={it!=SheetValue.Hidden||allowed})
 val scope=rememberCoroutineScope()
 val latestClose by rememberUpdatedState(close)
 val animate=LocalMotion.current
 var closing by remember{mutableStateOf(false)}
 // The close button follows the same sheet anchors as a drag or system Back.
 // The host can replace a modal mid-transition, cancelling this scope.
 val dismiss:()->Unit={
  if(allowed&&!closing){
   if(!animate)latestClose() else{
    closing=true
    scope.launch{
     try{
      state.hide()
      if(!state.isVisible&&allowed)latestClose()
     }finally{closing=false}
    }
   }
  }
 }
 val floating=LocalCompactUi.current
 val corner=((if(floating)26 else 30)*LocalRadius.current).dp
 val shape=if(floating)RoundedCornerShape(corner) else RoundedCornerShape(topStart=corner,topEnd=corner)
 val gap=if(LocalConfiguration.current.screenHeightDp<600)16.dp else 20.dp
 // Outside both the surface and Material's drag anchors. The dialog already removes the IME.
 val bounds=Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top=gap)
 ModalBottomSheet(onDismissRequest={if(!closing&&allowed)latestClose()},modifier=bounds,sheetState=state,containerColor=if(floating)Color.Transparent else Panel,contentColor=Ink,
  scrimColor=Color.Black.copy(if(floating).50f else .58f),shape=shape,dragHandle=null,
  properties=ModalBottomSheetProperties(shouldDismissOnBackPress=handleBack),
  contentWindowInsets={WindowInsets(0,0,0,0)}){
  SheetFace(title,dismiss,shape,floating,content=content)
 }
}

@Composable internal fun SheetFace(title:String,close:()->Unit,shape:Shape,floating:Boolean,
 aboveIme:Boolean=false,content:@Composable ColumnScope.()->Unit){
  CompositionLocalProvider(LocalFrost provides null){
   val insets=WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)
   val face=if(floating)Modifier.windowInsetsPadding(insets).padding(horizontal=10.dp).padding(bottom=8.dp)
    .clip(shape).background(Panel).border(1.dp,Ink.copy(.065f),shape).padding(horizontal=14.dp)
   else Modifier.windowInsetsPadding(insets).padding(horizontal=18.dp)
   BoxWithConstraints(Modifier.fillMaxWidth().then(face)){
    val compact=maxHeight<520.dp
    // Keep the header fixed. Short windows need room for forms and footers; lists must
    // still receive finite constraints, even inside the overflow scroller.
    val bodyHeight=(260+200*LocalDensity.current.fontScale).dp
    val minRoom=if(aboveIme)295.dp else bodyHeight+100.dp
    val overflow=if(maxHeight<minRoom)Modifier.verticalScroll(rememberScrollState()).heightIn(max=bodyHeight) else Modifier
    Column(Modifier.fillMaxWidth().padding(bottom=if(compact)8.dp else 14.dp)){
     Box(Modifier.fillMaxWidth().padding(vertical=if(floating)6.dp else if(compact)6.dp else 10.dp),contentAlignment=Alignment.Center){
      Box(Modifier.size(if(floating)30.dp else 39.dp,if(floating)3.dp else 4.dp).background(Ink.copy(.28f),CircleShape))
     }
     if(title.isNotEmpty())Box(Modifier.fillMaxWidth().heightIn(min=48.dp),contentAlignment=if(floating)Alignment.CenterStart else Alignment.Center){
      Text(title,fontSize=if(floating)16.sp else 17.sp,lineHeight=22.sp,fontWeight=Bold,color=Ink,
       textAlign=if(floating)TextAlign.Start else TextAlign.Center,
       modifier=Modifier.padding(start=if(floating)7.dp else 45.dp,end=45.dp,top=4.dp,bottom=4.dp).semantics{heading()},
       maxLines=if(compact)1 else 2,overflow=TextOverflow.Ellipsis)
      Box(Modifier.align(Alignment.CenterEnd)){Round(R.drawable.ic_x,bi("Закрыть","Close"),Surface2,Ink,if(floating)32 else 40,if(floating)16 else 18,close)}
     }
     Spacer(Modifier.height(if(compact||floating)4.dp else 9.dp))
     Column(Modifier.fillMaxWidth().then(overflow),content=content)
    }
   }
  }
}
@Composable fun Brand(v:Vendor,size:Int=44){
 val tint=if(Panel.luminance()>.5f)Color.Black.copy(alpha=.48f).compositeOver(v.tint) else v.tint
 Glyph(v.icon,tint,size)
}
@Composable internal fun PocketEmblem(){
 Wordmark(Modifier.width(136.dp))
}
@Composable fun Wordmark(mod:Modifier=Modifier){
 Icon(painterResource(R.drawable.bivak_wordmark),"OMP Bivak",mod.aspectRatio(888f/256f),tint=Ink)
}
fun shortModel(s:String):String=s.substringAfterLast(" / ").take(80)
fun nameFor(count:Int):String{
 if(Language.english)return "$count "+if(count==1)"model" else "models"
 val word=when{count%100 in 11..14->"моделей";count%10==1->"модель";count%10 in 2..4->"модели";else->"моделей"}
 return "$count $word"
}
fun copy(ctx:Context,s:String){ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("OMP",s))}

