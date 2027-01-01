package dev.nksv.omp

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*

internal enum class ThemeMode(val labelRu:String){
 SYSTEM("Авто"),LIGHT("Светлая"),DARK("Тёмная"),OLED("OLED"),SAVER("Эко")
}
internal enum class Accent(val labelRu:String,private val day:Long=0,private val night:Long=0){
 AUTO("Из палитры"),
 BLUE("Синий",0xFF1554CD,0xFF71A7FF),
 IRIS("Ирис",0xFF6732C4,0xFFB098FF),
 BERRY("Малиновый",0xFFB31160,0xFFFF83B8),
 ORANGE("Апельсин",0xFFAD4000,0xFFFF9656),
 GOLD("Золотой",0xFF7C5900,0xFFFFD35A),
 CUSTOM("Свой цвет"),
 TEAL("Бирюзовый",0xFF006571,0xFF54D5EE),
 SILVER("Серебро",0xFF545B6A,0xFFBCC5D8),
 MONO("Монохром",0xFF202127,0xFFF7F7FA);
 fun color(dark:Boolean,own:Color)=if(this==AUTO)own else Color(if(dark)night else day)
}
internal enum class Corners(val labelRu:String,val factor:Float){SMALL("Прямые",.16f),MEDIUM("Мягкие",.60f),ROUND("Круглые",1f)}
internal enum class Spacing(val labelRu:String,val delta:Int){TIGHT("Плотно",-4),NORMAL("Обычно",0),LOOSE("Свободно",4)}
internal enum class Finish(val labelRu:String,val corners:Corners,val spacing:Spacing){
 SOLID("Базовый",Corners.ROUND,Spacing.NORMAL),
 GLASS("Стекло",Corners.ROUND,Spacing.NORMAL),
 SOFT("Мягкий",Corners.ROUND,Spacing.LOOSE)
}
internal enum class Glass(val labelRu:String){GLOSSY("Линза"),CLEAR("Прозрачное"),FROSTED("Матовое")}
internal enum class Strength(val labelRu:String,val factor:Float){FAINT("Тихий",.6f),NORMAL("Обычный",1f),BOLD("Яркий",1.5f)}
internal enum class Speed(val labelRu:String,val factor:Float){SLOW("Медленно",.5f),NORMAL("Обычно",1f),FAST("Быстро",2f)}
internal enum class Motion(val labelRu:String){FULL("Полное"),CALM("Спокойное"),OFF("Без анимации")}
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun cormorant()=FontFamily(listOf(400,500,600,700).flatMap{weight->
 val w=FontWeight(weight)
 val settings=FontVariation.Settings(FontVariation.weight(weight))
 listOf(Font(R.font.cormorant,w,variationSettings=settings),
  Font(R.font.cormorant_italic,w,FontStyle.Italic,variationSettings=settings))
})
internal enum class Lettering(val labelRu:String,val family:FontFamily){
 SYSTEM("Системный",FontFamily.Default),SERIF("С засечками",cormorant()),MONO("Моно",FontFamily.Monospace)
}
internal const val minScale=90
internal const val maxScale=130
internal const val scaleStep=5

internal data class Look(
 val theme:ThemeMode=ThemeMode.DARK,val pack:ThemePack=ThemePack.GRAPHITE,val accent:Accent=Accent.AUTO,
 val custom:Int=0xFFAC2954.toInt(),val recentColors:List<Int> = emptyList(),val speed:Speed=Speed.NORMAL,
 val finish:Finish=Finish.SOLID,val glass:Glass=Glass.GLOSSY,
 val corners:Corners=finish.corners,val spacing:Spacing=finish.spacing,
 val backdrop:Backdrop=Backdrop.NONE,val strength:Strength=Strength.NORMAL,
 val font:Lettering=Lettering.SYSTEM,val scale:Int=100,val contrast:Boolean=false,
 val motion:Motion=Motion.FULL,val colorSteps:Boolean=false,
 val ambient:Boolean=false,val openAiPicker:Boolean=false,val colorIcons:Boolean=true
){
 fun styled(style:Finish)=copy(finish=style,corners=style.corners,spacing=style.spacing)
 val black get()=theme==ThemeMode.OLED||theme==ThemeMode.SAVER
 val highContrast get()=contrast
 val graphiteAccent get()=pack==ThemePack.GRAPHITE&&accent==Accent.AUTO
 val ambientEnabled get()=ambient&&theme!=ThemeMode.SAVER
 // Power saving is a temporary rendering policy, never a rewrite of the user's choices.
 fun effective(systemMotion:Boolean):Look=when{
  theme==ThemeMode.SAVER->styled(Finish.SOLID).copy(backdrop=Backdrop.NONE,motion=Motion.OFF,ambient=false,colorIcons=false)
  !systemMotion->copy(motion=Motion.OFF)
  else->this
 }
}
internal val DefaultLook=Look()

private inline fun <reified T:Enum<T>> SharedPreferences.option(key:String,fallback:T):T{
 val name=getString("appearance.$key",null)?:return fallback
 return enumValues<T>().find{it.name==name}?:fallback
}
private fun SharedPreferences.readLook():Look{
 val finish=option("finish",Finish.SOLID)
 val motion=Motion.FULL
 return Look(
  custom=getInt("appearance.custom",DefaultLook.custom),speed=option("speed",Speed.NORMAL),
  recentColors=getString("appearance.colors","").orEmpty().split(",").mapNotNull{it.toIntOrNull()}.take(6),
  theme=option("theme",DefaultLook.theme),pack=option("pack",DefaultLook.pack),accent=option("accent",DefaultLook.accent),
  finish=finish,glass=option("glass",DefaultLook.glass),corners=option("corners",finish.corners),spacing=option("spacing",finish.spacing),
  backdrop=option("backdrop",DefaultLook.backdrop),strength=option("strength",DefaultLook.strength),
  font=option("font",DefaultLook.font),scale=getInt("appearance.scale",100).coerceIn(minScale,maxScale),
  contrast=getBoolean("appearance.contrast",false),motion=option("motion",motion),colorSteps=getBoolean("appearance.colorSteps",false),
  ambient=getBoolean("appearance.ambient",DefaultLook.ambient),
  colorIcons=getBoolean("appearance.colorIcons",DefaultLook.colorIcons),
  openAiPicker=getBoolean("appearance.openAiPicker",false)
 )
}

@Stable class Appearance(private val prefs:SharedPreferences){
 internal var look by mutableStateOf(prefs.readLook())
  private set
 internal fun preview(value:Look){look=value}
 internal fun update(change:Look.()->Look){
  val next=look.change()
  if(next==look)return
  look=next
  with(next){
   prefs.edit().putString("appearance.theme",theme.name).putString("appearance.pack",pack.name).putString("appearance.accent",accent.name)
    .putInt("appearance.custom",custom).putString("appearance.speed",speed.name).putString("appearance.colors",recentColors.joinToString(","))
    .putString("appearance.finish",finish.name).putString("appearance.glass",glass.name)
    .putString("appearance.corners",corners.name).putString("appearance.spacing",spacing.name)
    .putString("appearance.backdrop",backdrop.name).putString("appearance.strength",strength.name)
    .putString("appearance.font",font.name).putInt("appearance.scale",scale)
    .putBoolean("appearance.contrast",contrast).putString("appearance.motion",motion.name)
    .putBoolean("appearance.colorSteps",colorSteps).putBoolean("appearance.openAiPicker",openAiPicker)
    .apply{
     if(ambient==DefaultLook.ambient)remove("appearance.ambient") else putBoolean("appearance.ambient",ambient)
     if(colorIcons==DefaultLook.colorIcons)remove("appearance.colorIcons") else putBoolean("appearance.colorIcons",colorIcons)
    }.apply()
  }
 }
}

internal val ThemeMode.title get()=styleTitle(labelRu)
internal val Accent.title get()=styleTitle(labelRu)
internal val Corners.title get()=styleTitle(labelRu)
internal val Spacing.title get()=styleTitle(labelRu)
internal val Finish.title get()=styleTitle(labelRu)
internal val Glass.title get()=styleTitle(labelRu)
internal val Strength.title get()=styleTitle(labelRu)
internal val Speed.title get()=styleTitle(labelRu)
internal val Motion.title get()=styleTitle(labelRu)
internal val Lettering.title get()=styleTitle(labelRu)
