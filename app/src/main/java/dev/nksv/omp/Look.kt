package dev.nksv.omp

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

internal enum class ThemeMode(val title:String){
 SYSTEM("Авто"),LIGHT("Светлая"),DARK("Тёмная"),OLED("OLED"),SAVER("Эко")
}
internal enum class Accent(val title:String,private val day:Long=0,private val night:Long=0){
 AUTO("Из палитры"),
 BLUE("Синий",0xFF1554CD,0xFF71A7FF),
 IRIS("Ирис",0xFF6732C4,0xFFB098FF),
 BERRY("Малиновый",0xFFB31160,0xFFFF83B8),
 ORANGE("Апельсин",0xFFAD4000,0xFFFF9656),
 GOLD("Золотой",0xFF7C5900,0xFFFFD35A),
 MINT("Мятный",0xFF006958,0xFF52DEBB),
 TEAL("Бирюзовый",0xFF006571,0xFF54D5EE),
 SILVER("Серебро",0xFF545B6A,0xFFBCC5D8),
 MONO("Монохром",0xFF202127,0xFFF7F7FA);
 fun color(dark:Boolean,own:Color)=if(this==AUTO)own else Color(if(dark)night else day)
}
internal enum class Corners(val title:String,val factor:Float){SMALL("Прямые",.16f),MEDIUM("Мягкие",.60f),ROUND("Круглые",1f)}
internal enum class Spacing(val title:String,val delta:Int){TIGHT("Плотно",-4),NORMAL("Обычно",0),LOOSE("Свободно",4)}
internal enum class Finish(val title:String,val corners:Corners,val spacing:Spacing){
 SOLID("Базовый",Corners.ROUND,Spacing.NORMAL),
 GLASS("Стекло",Corners.ROUND,Spacing.NORMAL),
 SOFT("Мягкий",Corners.ROUND,Spacing.LOOSE),
 BRUTAL("Брутализм",Corners.SMALL,Spacing.NORMAL),
 PAPER("Бумага",Corners.MEDIUM,Spacing.LOOSE),
 SIGNAL("Сигнал",Corners.SMALL,Spacing.TIGHT),
 LINEN("Лён",Corners.MEDIUM,Spacing.NORMAL),
 NACRE("Перламутр",Corners.ROUND,Spacing.NORMAL),
 PRISM("Призма",Corners.SMALL,Spacing.NORMAL)
}
internal enum class Glass(val title:String){GLOSSY("Линза"),CLEAR("Прозрачное"),FROSTED("Матовое")}
internal enum class Strength(val title:String,val factor:Float){FAINT("Тихий",.6f),NORMAL("Обычный",1f),BOLD("Яркий",1.5f)}
internal enum class Motion(val title:String){FULL("Полное"),CALM("Спокойное"),OFF("Без анимации")}
internal enum class Lettering(val title:String,val family:FontFamily){
 SYSTEM("Системный",FontFamily.Default),SERIF("С засечками",FontFamily.Serif),MONO("Моно",FontFamily.Monospace)
}
internal const val minScale=90
internal const val maxScale=130
internal const val scaleStep=5

internal data class Look(
 val theme:ThemeMode=ThemeMode.OLED,val pack:ThemePack=ThemePack.GRAPHITE,val accent:Accent=Accent.AUTO,
 val finish:Finish=Finish.SOLID,val glass:Glass=Glass.GLOSSY,
 val corners:Corners=finish.corners,val spacing:Spacing=finish.spacing,
 val backdrop:Backdrop=Backdrop.NONE,val strength:Strength=Strength.NORMAL,
 val font:Lettering=Lettering.SYSTEM,val scale:Int=100,val contrast:Boolean=false,
 val motion:Motion=Motion.FULL,val colorSteps:Boolean=false
){
 fun styled(style:Finish)=copy(finish=style,corners=style.corners,spacing=style.spacing)
 val black get()=theme==ThemeMode.OLED||theme==ThemeMode.SAVER
 val highContrast get()=contrast||pack==ThemePack.HIGH_CONTRAST
 // Power saving is a temporary rendering policy, never a rewrite of the user's choices.
 fun effective(systemMotion:Boolean):Look=when{
  theme==ThemeMode.SAVER->styled(Finish.SOLID).copy(backdrop=Backdrop.NONE,motion=Motion.OFF)
  !systemMotion->copy(motion=Motion.OFF)
  else->this
 }
}
internal val DefaultLook=Look()

internal enum class Scene(val title:String,val mode:ThemeMode,val pack:ThemePack,val finish:Finish,val art:Backdrop){
 LAGOON("Лагуна",ThemeMode.DARK,ThemePack.TOKYO_NIGHT,Finish.GLASS,Backdrop.CURRENT),
 OPAL("Опал",ThemeMode.LIGHT,ThemePack.LAVENDER,Finish.NACRE,Backdrop.MESH),
 KYOTO("Киото",ThemeMode.DARK,ThemePack.SUNSET,Finish.PAPER,Backdrop.DUSK);

 fun applyTo(look:Look)=look.styled(finish).copy(theme=mode,pack=pack,accent=Accent.AUTO,backdrop=art,
  strength=Strength.NORMAL,glass=if(finish==Finish.GLASS)Glass.GLOSSY else look.glass)
}

private inline fun <reified T:Enum<T>> SharedPreferences.option(key:String,fallback:T):T{
 val name=getString("appearance.$key",null)?:return fallback
 return enumValues<T>().find{it.name==name}?:fallback
}
private fun SharedPreferences.readLook():Look{
 val finish=when(getString("appearance.finish",null)){
  "TONAL"->Finish.SOFT
  else->option("finish",Finish.SOLID)
 }
 val motion=if(getBoolean("appearance.reduceMotion",false))Motion.OFF else Motion.FULL
 return Look(
  theme=option("theme",DefaultLook.theme),pack=option("pack",DefaultLook.pack),accent=option("accent",DefaultLook.accent),
  finish=finish,glass=option("glass",DefaultLook.glass),corners=option("corners",finish.corners),spacing=option("spacing",finish.spacing),
  backdrop=option("backdrop",DefaultLook.backdrop),strength=option("strength",DefaultLook.strength),
  font=option("font",DefaultLook.font),scale=getInt("appearance.scale",100).coerceIn(minScale,maxScale),
  contrast=getBoolean("appearance.contrast",false),motion=option("motion",motion),colorSteps=getBoolean("appearance.colorSteps",false)
 )
}

@Stable class Appearance(private val prefs:SharedPreferences){
 internal var look by mutableStateOf(prefs.readLook())
  private set
 internal fun update(change:Look.()->Look){
  val next=look.change()
  if(next==look)return
  look=next
  with(next){
   prefs.edit().putString("appearance.theme",theme.name).putString("appearance.pack",pack.name).putString("appearance.accent",accent.name)
    .putString("appearance.finish",finish.name).putString("appearance.glass",glass.name)
    .putString("appearance.corners",corners.name).putString("appearance.spacing",spacing.name)
    .putString("appearance.backdrop",backdrop.name).putString("appearance.strength",strength.name)
    .putString("appearance.font",font.name).putInt("appearance.scale",scale)
    .putBoolean("appearance.contrast",contrast).putString("appearance.motion",motion.name).remove("appearance.reduceMotion")
    .putBoolean("appearance.colorSteps",colorSteps).apply()
  }
 }
}
