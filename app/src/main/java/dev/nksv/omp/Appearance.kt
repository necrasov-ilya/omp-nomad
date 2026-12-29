package dev.nksv.omp

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

internal enum class ThemeMode(val title:String){
 SYSTEM("Системная"),LIGHT("Светлая"),DARK("Тёмная"),OLED("OLED")
}
internal enum class Accent(val title:String,private val day:Long,private val night:Long){
 BLUE("Синий",0xFF1554CD,0xFF71A7FF),
 IRIS("Ирис",0xFF6732C4,0xFFB098FF),
 BERRY("Малиновый",0xFFB31160,0xFFFF83B8),
 ORANGE("Апельсин",0xFFAD4000,0xFFFF9656),
 GOLD("Золотой",0xFF7C5900,0xFFFFD35A),
 MINT("Мятный",0xFF006958,0xFF52DEBB);
 fun color(dark:Boolean)=Color(if(dark)night else day)
}
internal enum class Finish(val title:String){MATTE("Матовый"),TONAL("Тональный"),PAPER("Бумага")}
internal enum class Corners(val title:String,val factor:Float){SMALL("Малое",.25f),MEDIUM("Среднее",.65f),ROUND("Сильное",1f)}
internal enum class Lettering(val title:String,val description:String,val family:FontFamily){
 SYSTEM("Обычный","Системный",FontFamily.Default),
 SERIF("С засечками","С засечками",FontFamily.Serif),
 MONO("Моно","Моноширинный",FontFamily.Monospace)
}
internal data class Look(
 val theme:ThemeMode=ThemeMode.OLED,val accent:Accent=Accent.BLUE,val finish:Finish=Finish.MATTE,
 val corners:Corners=Corners.ROUND,val font:Lettering=Lettering.SYSTEM,val scale:Int=100,
 val contrast:Boolean=false,val reduceMotion:Boolean=false
)
internal val DefaultLook=Look()
private const val minScale=90
private const val maxScale=130
private const val scaleStep=5
private inline fun <reified T:Enum<T>> SharedPreferences.option(key:String,fallback:T):T{
 val name=getString(key,null)?:return fallback
 return enumValues<T>().find{it.name==name}?:fallback
}

@Stable class Appearance(private val prefs:SharedPreferences){
 internal var look by mutableStateOf(Look(
  theme=prefs.option("appearance.theme",DefaultLook.theme),accent=prefs.option("appearance.accent",DefaultLook.accent),
  finish=prefs.option("appearance.finish",DefaultLook.finish),corners=prefs.option("appearance.corners",DefaultLook.corners),
  font=prefs.option("appearance.font",DefaultLook.font),scale=prefs.getInt("appearance.scale",DefaultLook.scale).coerceIn(minScale,maxScale),
  contrast=prefs.getBoolean("appearance.contrast",DefaultLook.contrast),reduceMotion=prefs.getBoolean("appearance.reduceMotion",DefaultLook.reduceMotion)
 ))
  private set
 internal fun update(change:Look.()->Look){
  val next=look.change()
  if(next==look)return
  look=next
  prefs.edit().putString("appearance.theme",next.theme.name).putString("appearance.accent",next.accent.name)
   .putString("appearance.finish",next.finish.name).putString("appearance.corners",next.corners.name)
   .putString("appearance.font",next.font.name).putInt("appearance.scale",next.scale)
   .putBoolean("appearance.contrast",next.contrast).putBoolean("appearance.reduceMotion",next.reduceMotion).apply()
 }
}

private val themes=ThemeMode.entries.map{it.title}
private val finishes=Finish.entries.map{it.title}
private val fonts=Lettering.entries.map{it.title}
private val corners=Corners.entries.map{it.title}

@Composable private fun LiveChat(look:Look,scale:Int){
 val density=LocalDensity.current
 val preview=remember(density,scale,look.scale){
  if(scale==look.scale)density else Density(density.density,density.fontScale*scale/look.scale)
 }
 CompositionLocalProvider(LocalDensity provides preview){
  Group{
   Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
    Text("Какой шрифт в чате?",Modifier.align(Alignment.End).clip(rounded(22)).background(Bubble)
     .padding(horizontal=15.dp,vertical=10.dp),fontSize=16.sp,lineHeight=23.sp,color=Ink)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
     Wordmark(Modifier.width(64.dp))
     Text("${look.font.description} · $scale %",color=Ink,fontSize=16.sp,lineHeight=23.sp)
    }
   }
  }
 }
}

@Composable private fun Caption(title:String,value:String){
 Row(Modifier.fillMaxWidth().padding(start=5.dp,end=5.dp,top=20.dp,bottom=7.dp),
  horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
  Text(title,Modifier.weight(1f).semantics{heading()},color=Muted,fontSize=14.sp,fontWeight=Medium)
  Text(value,color=Sky,fontSize=14.sp,fontWeight=Medium)
 }
}

@Composable private fun Swatches(appearance:Appearance){
 val dark=Ground.luminance()<.5f
 val selected=appearance.look.accent
 Caption("Акцент",selected.title)
 Row(Modifier.fillMaxWidth().selectableGroup()){
  Accent.entries.forEach{choice->
   val checked=choice==selected
   Box(Modifier.weight(1f).height(50.dp).clip(CircleShape)
    .selectable(checked,role=Role.RadioButton,onClick=touch{appearance.update{copy(accent=choice)}})
    .semantics{contentDescription=choice.title},contentAlignment=Alignment.Center){
    Box(Modifier.size(if(checked)44.dp else 36.dp).background(choice.color(dark),CircleShape),contentAlignment=Alignment.Center){
     if(checked)Glyph(R.drawable.ic_check,OnBlue,25)
    }
   }
  }
 }
}

@Composable fun AppearancePanel(vm:Pocket){
 val appearance=vm.appearance
 val look=appearance.look
 var reset by remember{mutableStateOf(false)}
 // Keep the entire layout stable during a drag. Only the sample scales until the thumb is released.
 var sampleScale by remember(look.scale){mutableIntStateOf(look.scale)}
 val config=LocalConfiguration.current
 val pinPreview=config.screenHeightDp>=650&&config.screenWidthDp>=340&&config.fontScale<=1.35f
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Head("Оформление",onBack={vm.panel="settings"})
  Column(Modifier.weight(1f).widthIn(max=600.dp).fillMaxWidth().padding(horizontal=18.dp)){
   if(pinPreview)LiveChat(look,sampleScale)
   Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom=22.dp)){
    if(!pinPreview)LiveChat(look,sampleScale)
    Section("Тема")
    ChoiceBar(themes,look.theme.ordinal){appearance.update{copy(theme=ThemeMode.entries[it])}}
    Swatches(appearance)
    Section("Материал")
    ChoiceBar(finishes,look.finish.ordinal){appearance.update{copy(finish=Finish.entries[it])}}
    Caption("Размер текста","$sampleScale %")
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
     IconButton(onClick=touch{appearance.update{copy(scale=scale-scaleStep)}},enabled=sampleScale>minScale){
      Glyph(R.drawable.ic_minus,if(sampleScale>minScale)Ink else Quiet,20,"Уменьшить текст")
     }
     Slider(value=sampleScale.toFloat(),onValueChange={sampleScale=it.roundToInt()},onValueChangeFinished={appearance.update{copy(scale=sampleScale)}},
      valueRange=minScale.toFloat()..maxScale.toFloat(),steps=(maxScale-minScale)/scaleStep-1,
      modifier=Modifier.weight(1f).semantics{contentDescription="Размер текста";stateDescription="$sampleScale %"},
      colors=SliderDefaults.colors(activeTrackColor=Blue,inactiveTrackColor=Surface2,thumbColor=Blue))
     IconButton(onClick=touch{appearance.update{copy(scale=scale+scaleStep)}},enabled=sampleScale<maxScale){
      Glyph(R.drawable.ic_plus,if(sampleScale<maxScale)Ink else Quiet,20,"Увеличить текст")
     }
    }
    Section("Шрифт")
    ChoiceBar(fonts,look.font.ordinal){appearance.update{copy(font=Lettering.entries[it])}}
    Section("Скругление")
    ChoiceBar(corners,look.corners.ordinal){appearance.update{copy(corners=Corners.entries[it])}}
    Spacer(Modifier.height(24.dp))
    Group{
     Item(R.drawable.ic_type,"Контрастный текст",toggle=look.contrast){appearance.update{copy(contrast=!contrast)}}
     Item(R.drawable.ic_activity,"Меньше движения",toggle=look.reduceMotion){appearance.update{copy(reduceMotion=!reduceMotion)}}
    }
    Spacer(Modifier.height(12.dp))
    TextButton(onClick=touch{reset=true},enabled=look!=DefaultLook,modifier=Modifier.fillMaxWidth()){
     Glyph(R.drawable.ic_rotate_ccw,LocalContentColor.current,18)
     Spacer(Modifier.width(8.dp))
     Text("Сбросить оформление",fontSize=15.sp)
    }
   }
  }
 }
 if(reset)Confirm("Сбросить оформление?","Тема, цвет, шрифт и другие настройки оформления вернутся к исходным значениям.",
  "Сбросить",{reset=false}){appearance.update{DefaultLook};reset=false}
}
