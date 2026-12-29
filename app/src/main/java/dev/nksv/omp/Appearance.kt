package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val tabs=listOf("Цвета","Стиль","Фон","Текст")
private val tileShape=RoundedCornerShape(14.dp)

@Composable fun AppearancePanel(vm:Pocket){
 val appearance=vm.appearance
 val look=appearance.look
 val pager=rememberPagerState{tabs.size}
 var reset by rememberSaveable{mutableStateOf(false)}
 var sampleScale by remember(look.scale){mutableIntStateOf(look.scale)}
 val config=LocalConfiguration.current
 val pin=config.screenHeightDp>=620&&LocalDensity.current.fontScale<=1.4f
 val close={vm.panel=vm.appearanceParent}
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Head("Оформление",onBack=close){
   IconButton(onClick=touch{reset=true},enabled=look!=DefaultLook){
    Glyph(R.drawable.ic_rotate_ccw,if(look==DefaultLook)Quiet.copy(.45f) else Ink,21,"Сбросить оформление")
   }
  }
  if(pin)ChatSample(sampleScale)
  val corner=(26*LocalLook.current.corners.factor).dp
  Column(Modifier.widthIn(max=640.dp).fillMaxWidth().weight(1f).clip(RoundedCornerShape(topStart=corner,topEnd=corner))
   .background(Panel).materialCoat(strength=.5f)){
   ProvideTextStyle(LocalTextStyle.current.copy(fontFamily=FontFamily.Default,letterSpacing=0.sp)){
    Tabs(pager)
    HorizontalPager(pager,Modifier.fillMaxWidth().weight(1f),verticalAlignment=Alignment.Top){page->
     Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp)){
      if(!pin)Box(Modifier.fillMaxWidth().padding(top=8.dp).clip(tileShape).background(Ground)){
       val effective=LocalLook.current
       if(effective.backdrop!=Backdrop.NONE)BackdropArt(effective.backdrop,Blue,LocalPartner.current,Ground.luminance()<.5f,
        effective.strength.factor*(if(effective.highContrast).55f else 1f),false,Modifier.matchParentSize())
       CompositionLocalProvider(LocalFrost provides null){ChatSample(sampleScale)}
      }
      if(look.theme==ThemeMode.SAVER&&page in 1..2){
       Note("В режиме «Эко» используется чёрный фон без эффектов. Выбранные стиль и фон сохранены.")
       TextButton(onClick=touch{appearance.update{copy(theme=ThemeMode.OLED)}}){Text("Выключить «Эко»")}
      }else when(page){
       0->Colours(appearance)
       1->Materials(appearance)
       2->Backgrounds(appearance)
       3->Reading(appearance,sampleScale,{sampleScale=it}){appearance.update{copy(scale=sampleScale)}}
      }
      Spacer(Modifier.padding(top=12.dp).windowInsetsBottomHeight(WindowInsets.safeDrawing))
     }
    }
   }
  }
 }
 if(reset)Confirm("Сбросить оформление?","Цвета, стиль, фон, текст и анимация вернутся к исходным настройкам.",
  "Сбросить",{reset=false}){appearance.update{DefaultLook};reset=false}
}

@Composable private fun Tabs(pager:PagerState){
 val scope=rememberCoroutineScope()
 val motion=LocalLook.current.motion
 val tint=Blue
 val density=LocalDensity.current
 val label=if(density.fontScale>1.45f)13.sp else 15.sp
 BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=8.dp)){
  val viewport=maxWidth
  val cell=with(density){label.toDp()}*4
  val track=if(cell*tabs.size<=viewport)Modifier.fillMaxWidth() else{
   val scroll=rememberScrollState()
   val page=pager.currentPage
   LaunchedEffect(page,viewport,cell,motion){
    val x=with(density){(cell*(page+.5f)-viewport/2).roundToPx()}.coerceIn(0,scroll.maxValue)
    if(motion==Motion.FULL)scroll.animateScrollTo(x) else scroll.scrollTo(x)
   }
   Modifier.horizontalScroll(scroll).width(cell*tabs.size)
  }
  Row(track.selectableGroup().drawBehind{
   val step=size.width/tabs.size
   val slot=pager.currentPage+pager.currentPageOffsetFraction
   val x=if(layoutDirection==LayoutDirection.Rtl)size.width-(slot+.5f)*step else (slot+.5f)*step
   drawRoundRect(tint,Offset(x-16.dp.toPx(),size.height-3.dp.toPx()),Size(32.dp.toPx(),3.dp.toPx()),CornerRadius(3.dp.toPx()))
  }){
   tabs.forEachIndexed{i,title->
    val selected=pager.currentPage==i
    Box(Modifier.weight(1f).heightIn(min=54.dp).selectable(selected,role=Role.Tab,onClick=touch{
     scope.launch{if(motion==Motion.FULL)pager.animateScrollToPage(i) else pager.scrollToPage(i)}
    }).padding(vertical=10.dp),contentAlignment=Alignment.Center){
     Text(title,color=if(selected)Sky else Muted,fontWeight=if(selected)Bold else Medium,fontSize=label,lineHeight=20.sp,textAlign=TextAlign.Center)
    }
   }
  }
 }
}

@Composable private fun ChatSample(scale:Int){
 val look=LocalLook.current
 val base=LocalDensity.current
 val density=remember(base,scale,look.scale){Density(base.density,base.fontScale*scale/look.scale)}
 CompositionLocalProvider(LocalDensity provides density){
  Column(Modifier.widthIn(max=600.dp).fillMaxWidth().clearAndSetSemantics{contentDescription="Пример чата, размер текста $scale %"}
   .padding(horizontal=20.dp).padding(top=6.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp+RowGap)){
   Text("Где лежат тесты?",Modifier.align(Alignment.End).pane(Bubble,22).padding(horizontal=15.dp,vertical=9.dp+RowGap/2),
    fontSize=16.sp,lineHeight=22.sp,fontFamily=look.font.family,color=Ink)
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
    Wordmark(Modifier.width(44.dp))
    Text(buildAnnotatedString{append("В папке ");withStyle(SpanStyle(fontFamily=Mono,color=Sky)){append("app/src/test")}},
     color=Ink,fontFamily=look.font.family,fontSize=15.sp,lineHeight=21.sp)
   }
   Row(Modifier.fillMaxWidth().pane(Surface2,26).padding(start=13.dp,end=6.dp,top=6.dp,bottom=6.dp),
    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Glyph(R.drawable.ic_plus,Muted,20)
    Text("Открой папку",Modifier.weight(1f),color=Ink,fontFamily=look.font.family,fontSize=15.sp,lineHeight=21.sp)
    Box(Modifier.size(34.dp).background(Blue,CircleShape),contentAlignment=Alignment.Center){Glyph(R.drawable.ic_arrow_up,OnBlue,19)}
   }
  }
 }
}

@Composable private fun Label(title:String,action:@Composable ()->Unit={}){
 Row(Modifier.fillMaxWidth().padding(top=9.dp).heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically){
  Text(title,Modifier.weight(1f).semantics{heading()},color=Ink,fontWeight=Bold,fontSize=16.sp,lineHeight=21.sp)
  action()
 }
}
@Composable private fun Note(text:String){
 Text(text,Modifier.fillMaxWidth().padding(top=10.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
}

// Keep the chosen option visible in the short list, even when it came from the full gallery.
@Composable private fun <T> Gallery(title:String,items:List<T>,current:T,name:(T)->String,select:(T)->Unit,
 height:Dp=64.dp,picture:@Composable BoxScope.(T)->Unit){
 var all by rememberSaveable{mutableStateOf(false)}
 val values=remember(items,all,current){
  if(all||items.size<=6)items else if(current in items.take(6))items.take(6) else items.take(5)+current
 }
 Label(title){
  if(items.size>6)TextButton(onClick=touch{all=!all},contentPadding=PaddingValues(horizontal=4.dp)){
   Text(if(all)"Свернуть" else "Все ${items.size}",fontSize=14.sp,color=Sky)
   Glyph(R.drawable.ic_chevron_down,Sky,16,mod=Modifier.rotate(if(all)180f else 0f))
  }
 }
 Swatches(values,current,name,select,height,102.dp,10.dp,picture)
}

@Composable private fun <T> Swatches(items:List<T>,current:T?,name:(T)->String,select:(T)->Unit,
 height:Dp,minCell:Dp,gap:Dp,picture:@Composable BoxScope.(T)->Unit){
 Grid(items,3,minCell,gap){item->
  val chosen=item==current
  Column(Modifier.fillMaxWidth().clip(tileShape).selectable(chosen,role=Role.RadioButton,onClick=touch{select(item)}),
   horizontalAlignment=Alignment.CenterHorizontally){
   Box(Modifier.fillMaxWidth().height(height).clip(tileShape)){
    picture(item)
    if(chosen)Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(21.dp).background(Ink,CircleShape),contentAlignment=Alignment.Center){
     Glyph(R.drawable.ic_check,Ground,15)
    }
   }
   Text(name(item),Modifier.padding(horizontal=4.dp,vertical=5.dp),color=if(chosen)Sky else Ink,fontWeight=if(chosen)Bold else Medium,
    fontSize=13.sp,lineHeight=17.sp,textAlign=TextAlign.Center)
  }
 }
}

@Composable private fun <T> Grid(items:List<T>,maxColumns:Int,minCell:Dp,gap:Dp,content:@Composable (T)->Unit){
 BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()){
  val scale=LocalDensity.current.fontScale.coerceAtLeast(1f)
  val cols=((maxWidth+gap)/(minCell*scale+gap)).toInt().coerceIn(1,maxColumns)
  Column(verticalArrangement=Arrangement.spacedBy(gap)){
   for(start in items.indices step cols)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)){
    repeat(cols){i->Box(Modifier.weight(1f),contentAlignment=Alignment.Center){if(start+i<items.size)content(items[start+i])}}
   }
  }
 }
}

@Composable private fun Colours(a:Appearance){
 val look=a.look
 val dark=Ground.luminance()<.5f
 Spacer(Modifier.height(14.dp))
 Grid(ThemeMode.entries,5,60.dp,4.dp){mode->
  val chosen=mode==look.theme
  val color=if(chosen)Sky else Muted
  Column(Modifier.fillMaxWidth().clip(tileShape).background(if(chosen)Bubble else Color.Transparent)
   .selectable(chosen,role=Role.RadioButton,onClick=touch{a.update{copy(theme=mode)}}).padding(vertical=9.dp),
   horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
   ModeIcon(mode,color)
   Text(mode.title,fontSize=13.sp,lineHeight=17.sp,color=if(chosen)Ink else Muted,fontWeight=if(chosen)Bold else Medium)
  }
 }
 if(look.theme==ThemeMode.SAVER)Note("Чёрный фон, базовый стиль и никаких анимаций. Остальные настройки сохранятся.")
 Gallery("Палитра",ThemePack.available,look.pack,{it.title},{a.update{copy(pack=it)}},54.dp){pack->
  val swatch=pack.swatch(dark)
  Canvas(Modifier.matchParentSize()){
   val w=size.width;val h=size.height
   drawRect(swatch.ground)
   fun leaf(x:Float,color:Color){
    drawRoundRect(color,Offset(w*x,-h*.34f),Size(w,h*1.68f),CornerRadius(h*.68f))
   }
   rotate(-23f){leaf(.16f,swatch.surface);leaf(.41f,swatch.accent);leaf(.68f,swatch.partner)}
  }
 }
 Label("Акцент"){Text(look.accent.title,fontSize=14.sp,color=Muted)}
 val own=look.pack.swatch(dark).accent
 Grid(Accent.entries,5,48.dp,0.dp){accent->
  val chosen=accent==look.accent
  val c=accent.color(dark,own)
  Box(Modifier.fillMaxWidth().height(48.dp).clip(tileShape).semantics{contentDescription=accent.title}
   .selectable(chosen,role=Role.RadioButton,onClick=touch{a.update{copy(accent=accent)}}),contentAlignment=Alignment.Center){
   Box(Modifier.size(34.dp).clip(CircleShape).background(c),contentAlignment=Alignment.Center){
    if(accent==Accent.AUTO){
     val partner=LocalPartner.current
     Canvas(Modifier.matchParentSize()){drawArc(partner,-45f,180f,true)}
    }
    if(chosen)Glyph(R.drawable.ic_check,if(c.luminance()>.18f)Color.Black else Color.White,21)
    else if(accent==Accent.AUTO)Glyph(R.drawable.ic_sparkles,OnBlue,17)
   }
  }
 }
 Spacer(Modifier.height(10.dp))
 Item(R.drawable.ic_activity,"Цветные статусы",detail="Выделять действия агента в чате",toggle=look.colorSteps){a.update{copy(colorSteps=!colorSteps)}}
}

@Composable private fun ModeIcon(mode:ThemeMode,ink:Color){
 if(mode==ThemeMode.SAVER){Glyph(R.drawable.ic_battery_medium,ink,23);return}
 Canvas(Modifier.size(23.dp)){
  val u=size.width/24f
  when(mode){
   ThemeMode.SYSTEM->{
    drawCircle(ink,u*9f,style=Stroke(u*1.8f))
    drawArc(ink,90f,180f,true,Offset(u*3,u*3),Size(u*18,u*18))
   }
   ThemeMode.LIGHT->{
    drawCircle(ink,u*4.8f,style=Stroke(u*1.8f))
    repeat(8){rotate(45f*it){drawLine(ink,Offset(u*12,u*1.6f),Offset(u*12,u*3.6f),u*1.8f,StrokeCap.Round)}}
   }
   ThemeMode.DARK->{
    val disc=Path().apply{addOval(Rect(center,9.3f*u))}
    val cut=Path().apply{addOval(Rect(center+Offset(4.5f*u,-4.5f*u),8.6f*u))}
    drawPath(Path.combine(PathOperation.Difference,disc,cut),ink)
   }
   ThemeMode.OLED->{
    drawRoundRect(ink,Offset(u*5,u*1.5f),Size(u*14,u*21),CornerRadius(u*3.4f),style=Stroke(1.8f*u))
    drawLine(ink,Offset(10*u,19*u),Offset(14*u,19*u),1.6f*u,StrokeCap.Round)
   }
   else->Unit
  }
 }
}

@Composable private fun Scenes(a:Appearance){
 val look=a.look
 val selected=remember(look){Scene.entries.find{it.applyTo(look)==look}}
 Label("Готовые темы")
 Swatches(Scene.entries,selected,{it.title},{scene->a.update{scene.applyTo(this)}},78.dp,92.dp,8.dp){scene->
  val dark=scene.mode==ThemeMode.DARK
  val pack=scene.pack.swatch(dark)
  val sample=remember(scene){scene.applyTo(DefaultLook)}
  val scheme=remember(pack,sample){palette(pack,dark,sample)}
  MaterialTheme(colorScheme=scheme){
   Box(Modifier.matchParentSize().background(Ground)){
    BackdropArt(scene.art,Blue,pack.partner,dark,1.35f,false,Modifier.matchParentSize())
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(.83f).padding(bottom=9.dp)
     .height(21.dp).clip(RoundedCornerShape(11.dp)).background(Surface2.copy(alpha=if(scene.finish==Finish.GLASS).63f else 1f))
     .materialCoat(scene.finish).padding(horizontal=5.dp)){
     Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(.48f).height(3.dp).background(Muted, CircleShape))
     Box(Modifier.align(Alignment.CenterEnd).size(12.dp).background(Blue,CircleShape))
    }
   }
  }
 }
}

@Composable private fun Materials(a:Appearance){
 val look=a.look
 val dark=Ground.luminance()<.5f
 val pack=look.pack.swatch(dark)
 Scenes(a)
 Label("Материал")
 Swatches(Finish.entries,look.finish,{it.title},{if(it!=look.finish)a.update{styled(it)}},60.dp,92.dp,8.dp){style->
  val scheme=remember(pack,dark,look.accent,style,look.contrast,look.theme){palette(pack,dark,look.styled(style))}
  MaterialTheme(colorScheme=scheme){
   Box(Modifier.matchParentSize().background(Ground),contentAlignment=Alignment.Center){
    val radius=if(style==Finish.SOFT)20 else 13
    if(style==Finish.GLASS){
     Box(Modifier.offset((-15).dp,(-10).dp).size(37.dp).background(Blue,CircleShape))
    }else Box(Modifier.offset((-9).dp,(-4).dp).rotate(-12f).size(55.dp,33.dp)
     .background(Blue,RoundedCornerShape((radius*style.corners.factor).dp)))
    Box(Modifier.offset(6.dp,4.dp).size(62.dp,38.dp).pane(Surface2,radius,sample=style),contentAlignment=Alignment.Center){
     when(style){
      Finish.PAPER->Glyph(R.drawable.ic_file_text,Ink,20)
      Finish.SIGNAL->Glyph(R.drawable.ic_activity,Blue,22)
      else->Glyph(R.drawable.ic_code_xml,Ink,20)
     }
    }
   }
  }
 }
 if(look.finish==Finish.GLASS)Options("Поверхность стекла",Glass.entries,look.glass,{it.title}){a.update{copy(glass=it)}}
 Options("Углы",Corners.entries,look.corners,{it.title}){a.update{copy(corners=it)}}
 Options("Интервалы",Spacing.entries,look.spacing,{it.title}){a.update{copy(spacing=it)}}
 if(look.corners!=look.finish.corners||look.spacing!=look.finish.spacing){
  TextButton(onClick=touch{a.update{styled(finish)}}){Text("Вернуть форму стиля «${look.finish.title}»",color=Sky)}
 }
}

@Composable private fun Backgrounds(a:Appearance){
 val look=a.look
 val dark=Ground.luminance()<.5f
 if(look.backdrop!=Backdrop.NONE)Options("Насыщенность",Strength.entries,look.strength,{it.title}){a.update{copy(strength=it)}}
 Gallery("Рисунок",Backdrop.entries,look.backdrop,{it.title},{a.update{copy(backdrop=it)}},98.dp){item->
  Box(Modifier.matchParentSize().background(Ground),contentAlignment=Alignment.Center){
   if(item==Backdrop.NONE)Glyph(R.drawable.ic_x,Quiet,24)
   else BackdropArt(item,Blue,LocalPartner.current,dark,1.8f,false,Modifier.matchParentSize())
  }
 }
 if(look.backdrop!=Backdrop.NONE&&LocalLook.current.motion!=Motion.FULL)Note("Фон неподвижен. Движение можно включить на вкладке «Текст».")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Reading(a:Appearance,scale:Int,onScale:(Int)->Unit,saveScale:()->Unit){
 val look=a.look
 Label("Размер текста"){Text("$scale %",color=Sky,fontSize=15.sp,fontWeight=Medium)}
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
  IconButton(onClick=touch{a.update{copy(scale=(scale-scaleStep).coerceAtLeast(minScale))}},enabled=scale>minScale){
   Glyph(R.drawable.ic_minus,if(scale>minScale)Ink else Quiet,20,"Уменьшить текст")
  }
  Slider(value=scale.toFloat(),onValueChange={onScale(it.roundToInt())},onValueChangeFinished=saveScale,
   valueRange=minScale.toFloat()..maxScale.toFloat(),steps=(maxScale-minScale)/scaleStep-1,
   modifier=Modifier.weight(1f).semantics{contentDescription="Размер текста";stateDescription="$scale %"},
   thumb={Box(Modifier.size(21.dp).background(Blue,CircleShape))},
   track={
    val color=Blue
    val rest=Surface2
    Canvas(Modifier.fillMaxWidth().height(5.dp)){
     val rtl=layoutDirection==LayoutDirection.Rtl
     val t=(scale-minScale).toFloat()/(maxScale-minScale)
     drawRoundRect(rest,cornerRadius=CornerRadius(size.height))
     drawRoundRect(color,Offset(if(rtl)size.width*(1-t) else 0f,0f),Size(size.width*t,size.height),CornerRadius(size.height))
    }
   })
  IconButton(onClick=touch{a.update{copy(scale=(scale+scaleStep).coerceAtMost(maxScale))}},enabled=scale<maxScale){
   Glyph(R.drawable.ic_plus,if(scale<maxScale)Ink else Quiet,20,"Увеличить текст")
  }
 }
 Label("Шрифт")
 Grid(Lettering.entries,3,100.dp,8.dp){font->
  val chosen=font==look.font
  Column(Modifier.fillMaxWidth().clip(tileShape).background(if(chosen)Bubble else Surface2)
   .selectable(chosen,role=Role.RadioButton,onClick=touch{a.update{copy(font=font)}}).padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
   Text("Аа",fontFamily=font.family,fontSize=25.sp,color=Ink)
   Text(font.title,fontSize=13.sp,color=Ink,fontWeight=if(chosen)Bold else Medium,textAlign=TextAlign.Center)
  }
 }
 if(look.theme==ThemeMode.SAVER)Note("В режиме «Эко» анимация отключена.")
 else{
  Options("Движение",Motion.entries,look.motion,{it.title}){a.update{copy(motion=it)}}
  if(look.motion==Motion.CALM)Note("Короткие переходы без движения фона и инерции.")
  if(look.motion!=Motion.OFF&&!LocalMotion.current)Note("Анимация отключена в настройках Android.")
 }
 Spacer(Modifier.height(14.dp))
 Item(R.drawable.ic_type,"Контрастный текст",toggle=look.contrast){a.update{copy(contrast=!contrast)}}
}

@Composable private fun <T> Options(title:String,entries:List<T>,current:T,name:(T)->String,select:(T)->Unit){
 Label(title)
 Grid(entries,3,104.dp,5.dp){item->
  val checked=current==item
  Box(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(rounded(14)).background(if(checked)Blue else Surface2)
   .selectable(checked,role=Role.RadioButton,onClick=touch{select(item)}).padding(horizontal=5.dp,vertical=9.dp),contentAlignment=Alignment.Center){
   Text(name(item),fontSize=13.sp,lineHeight=18.sp,color=if(checked)OnBlue else Ink,fontWeight=if(checked)Bold else Medium,textAlign=TextAlign.Center)
  }
 }
}
