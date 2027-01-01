package dev.nksv.omp

import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

internal enum class ThemePack(val labelRu:String){
 GRAPHITE("Графит"),NORD("Nord"),CATPPUCCIN("Catppuccin"),DRACULA("Dracula"),TOKYO_NIGHT("Tokyo Night"),GRUVBOX("Gruvbox"),
 SOLARIZED("Solarized"),ONE_DARK("One Dark"),MONOKAI("Monokai"),ROSE_PINE("Rosé Pine"),EVERFOREST("Everforest"),
 KANAGAWA("Kanagawa"),AYU("Ayu"),NIGHT_OWL("Night Owl"),GITHUB("GitHub"),PALENIGHT("Palenight"),SYNTHWAVE("Synthwave"),
 COBALT("Кобальт"),MIDNIGHT("Полночь"),PAPER("Бумага"),FOREST("Лес"),OCEAN("Океан"),SUNSET("Закат"),SAKURA("Сакура"),
 LAVENDER("Лаванда"),MINT("Мята"),COFFEE("Кофе"),SLATE("Сланец"),AMBER("Янтарь"),HIGH_CONTRAST("Высокий контраст"),
 DYNAMIC("Material You");

 companion object{
  val available:List<ThemePack> = if(Build.VERSION.SDK_INT>=31)entries else entries-DYNAMIC
 }
}

internal data class PackColors(
 val ground:Color,val panel:Color,val surface:Color,val ink:Color,val accent:Color,val partner:Color
)

private fun tones(ground:Long,panel:Long,surface:Long,ink:Long,accent:Long,partner:Long)=PackColors(
 Color(ground),Color(panel),Color(surface),Color(ink),Color(accent),Color(partner)
)
private class PackTones(val day:PackColors,val night:PackColors)

internal const val GraphiteAccent=0xFFAC2954L
private val graphite=PackTones(
 tones(0xFFF6F4F6,0xFFFFFFFF,0xFFECE8ED,0xFF1E1920,GraphiteAccent,0xFF006C68),
 tones(0xFF08080B,0xFF19181E,0xFF2C2932,0xFFFAF8FB,GraphiteAccent,0xFF75E8D8)
)

private val packs=ThemePack.entries.map{pack->
 when(pack){
  ThemePack.GRAPHITE,ThemePack.DYNAMIC->graphite
  ThemePack.NORD->PackTones(
   tones(0xFFECF1F6,0xFFFAFCFF,0xFFDCE5EF,0xFF263447,0xFF245D75,0xFF734875),
   tones(0xFF202936,0xFF2A3545,0xFF364356,0xFFEDF4FC,0xFF91D5E4,0xFFDCB2D7))
  ThemePack.CATPPUCCIN->PackTones(
   tones(0xFFF1EFF8,0xFFFFFCFF,0xFFE6E2F2,0xFF36344E,0xFF7628BD,0xFFA52A60),
   tones(0xFF1D1B2C,0xFF29273B,0xFF36334B,0xFFE7E3FF,0xFFD2A6FF,0xFFFFB2C4))
  ThemePack.DRACULA->PackTones(
   tones(0xFFF5F0F7,0xFFFFFCFF,0xFFE9E2EF,0xFF2D263C,0xFFA3186A,0xFF6139AA),
   tones(0xFF232330,0xFF2E2E40,0xFF3B3B50,0xFFFAF8FF,0xFFFF8ACE,0xFFC6AAFF))
  ThemePack.TOKYO_NIGHT->PackTones(
   tones(0xFFEBEEF8,0xFFF9FAFF,0xFFDFE4F4,0xFF1C294A,0xFF304FB9,0xFF006176),
   tones(0xFF15192B,0xFF1F2540,0xFF2C3452,0xFFD9E2FF,0xFF89ACFF,0xFF63D8FF))
  ThemePack.GRUVBOX->PackTones(
   tones(0xFFF8EBCD,0xFFFFF6DF,0xFFEFDFBC,0xFF382A21,0xFF983610,0xFF535A0D),
   tones(0xFF24211E,0xFF322E28,0xFF403A32,0xFFF6E7C3,0xFFFFA35D,0xFFCAD56A))
  ThemePack.SOLARIZED->PackTones(
   tones(0xFFF9F2DB,0xFFFFFAE9,0xFFEEE5CB,0xFF233F45,0xFF095F98,0xFF00655E),
   tones(0xFF002830,0xFF08343C,0xFF16414A,0xFFD9EBE8,0xFF6AC3FA,0xFF5AD6BD))
  ThemePack.ONE_DARK->PackTones(
   tones(0xFFF2F3F5,0xFFFFFFFF,0xFFE3E6EB,0xFF252A33,0xFF145D94,0xFFA12E40),
   tones(0xFF20242B,0xFF2B3039,0xFF373D47,0xFFE1E6EF,0xFF73C4FF,0xFFFF9DA3))
  ThemePack.MONOKAI->PackTones(
   tones(0xFFF4F4EB,0xFFFEFFF9,0xFFE6E8D9,0xFF28291F,0xFF42610B,0xFFAC004B),
   tones(0xFF22231E,0xFF2E3028,0xFF3B3D32,0xFFF8F9EB,0xFFB2E94C,0xFFFF86B6))
  ThemePack.ROSE_PINE->PackTones(
   tones(0xFFFAF0E9,0xFFFFF9F4,0xFFEEE0DC,0xFF3A3147,0xFF92445F,0xFF28576D),
   tones(0xFF1C1829,0xFF282337,0xFF362E48,0xFFF0E8FF,0xFFF3B5AF,0xFF93D1D1))
  ThemePack.EVERFOREST->PackTones(
   tones(0xFFF2F1DF,0xFFFCFCF1,0xFFE4E6D0,0xFF2D3932,0xFF46602D,0xFF864426),
   tones(0xFF202B29,0xFF2C3834,0xFF39453F,0xFFEAEBD6,0xFFB6D793,0xFFF3B283))
  ThemePack.KANAGAWA->PackTones(
   tones(0xFFF1EDDE,0xFFFEF9EB,0xFFE6DFCA,0xFF282639,0xFF80521A,0xFF384E81),
   tones(0xFF1D1E2A,0xFF292B39,0xFF353749,0xFFF1E8CF,0xFFE8C079,0xFF95B6EB))
  ThemePack.AYU->PackTones(
   tones(0xFFF6F7F9,0xFFFFFFFF,0xFFE8ECF0,0xFF29333D,0xFF955000,0xFF006760),
   tones(0xFF10161D,0xFF1C242E,0xFF293440,0xFFE7E9E9,0xFFFFBA54,0xFF7ADFD1))
  ThemePack.NIGHT_OWL->PackTones(
   tones(0xFFEDF5F6,0xFFFBFFFF,0xFFDCEBEE,0xFF102E42,0xFF00645A,0xFF6934AD),
   tones(0xFF071C32,0xFF102A45,0xFF1C3A56,0xFFE1F4FF,0xFF7DE6CE,0xFFD8A5FF))
  ThemePack.GITHUB->PackTones(
   tones(0xFFF5F7F9,0xFFFFFFFF,0xFFE6EBF0,0xFF1C2229,0xFF075BB6,0xFF166331),
   tones(0xFF0D1218,0xFF171E26,0xFF252E38,0xFFE8EFF5,0xFF67B3FF,0xFF67D781))
  ThemePack.PALENIGHT->PackTones(
   tones(0xFFF0F0FA,0xFFFCFCFF,0xFFE2E3F4,0xFF30304B,0xFF6944A0,0xFFA22F43),
   tones(0xFF24263B,0xFF30334B,0xFF3C405C,0xFFEBE9FF,0xFFCEADFF,0xFFFFA694))
  ThemePack.SYNTHWAVE->PackTones(
   tones(0xFFFAEEFF,0xFFFFFAFF,0xFFF0DFFD,0xFF301445,0xFFA000A4,0xFF006075),
   tones(0xFF1F0E32,0xFF301848,0xFF44245F,0xFFFFEEFF,0xFFFF81F2,0xFF54F7FF))
  ThemePack.COBALT->PackTones(
   tones(0xFFECF3FF,0xFFFAFCFF,0xFFDBE7FB,0xFF0A2953,0xFF0C47B9,0xFF894600),
   tones(0xFF05204D,0xFF0D3065,0xFF1B4179,0xFFEDF7FF,0xFFFFDE63,0xFF79D4FF))
  ThemePack.MIDNIGHT->PackTones(
   tones(0xFFEEEFF7,0xFFFCFCFF,0xFFE0E2F0,0xFF181B34,0xFF4146AB,0xFF775083),
   tones(0xFF090B19,0xFF14182B,0xFF21263F,0xFFE9EBFF,0xFFA2A9FF,0xFFE0B6EF))
  ThemePack.PAPER->PackTones(
   tones(0xFFF3EEE3,0xFFFFFBF2,0xFFEAE3D4,0xFF292720,0xFF454039,0xFF913626),
   tones(0xFF1A1916,0xFF282621,0xFF37342D,0xFFFFF6E2,0xFFE2D6B9,0xFFFFA790))
  ThemePack.FOREST->PackTones(
   tones(0xFFECF3EB,0xFFFAFFF9,0xFFDDEADA,0xFF162E20,0xFF145F32,0xFF795119),
   tones(0xFF0D1D15,0xFF182F22,0xFF254232,0xFFE7F7E7,0xFF80D99A,0xFFE7C77C))
  ThemePack.OCEAN->PackTones(
   tones(0xFFEAF6FA,0xFFF9FDFF,0xFFD7EBF3,0xFF102F3D,0xFF005F88,0xFF00645C),
   tones(0xFF061F2C,0xFF0D3041,0xFF1A4053,0xFFE4F8FF,0xFF59D2FF,0xFF68E4BF))
  ThemePack.SUNSET->PackTones(
   tones(0xFFFFF0E8,0xFFFFFAF7,0xFFF7DFD4,0xFF3D2024,0xFFA13819,0xFF972756),
   tones(0xFF26151D,0xFF38212B,0xFF4D3036,0xFFFFEDE1,0xFFFF9968,0xFFFF90B7))
  ThemePack.SAKURA->PackTones(
   tones(0xFFFFEFF4,0xFFFFFAFC,0xFFF7DFE8,0xFF3A212E,0xFFA02355,0xFF75457E),
   tones(0xFF271922,0xFF392530,0xFF4B3340,0xFFFFEBF3,0xFFFFA3C4,0xFFE6B4ED))
  ThemePack.LAVENDER->PackTones(
   tones(0xFFF4F0FC,0xFFFDFCFF,0xFFE9E1F7,0xFF30263E,0xFF633CA7,0xFF32588F),
   tones(0xFF201A2B,0xFF2D253C,0xFF3C324F,0xFFF4EDFF,0xFFC3A7FD,0xFF99C7FF))
  ThemePack.MINT->PackTones(
   tones(0xFFEAF8F2,0xFFF9FFFC,0xFFD5EDE2,0xFF112E26,0xFF00654C,0xFF3D528D),
   tones(0xFF0D201D,0xFF16312B,0xFF234239,0xFFE8FFF7,0xFF62E5B5,0xFFA3BCFF))
  ThemePack.COFFEE->PackTones(
   tones(0xFFF6EEE7,0xFFFFFBF7,0xFFEEDFD3,0xFF35251B,0xFF714026,0xFF804159),
   tones(0xFF211913,0xFF30231C,0xFF443329,0xFFFCEEE0,0xFFE2AD7F,0xFFE6A5BC))
  ThemePack.SLATE->PackTones(
   tones(0xFFEEF2F4,0xFFFCFEFF,0xFFDFE6EB,0xFF1F2B35,0xFF374F64,0xFF425F61),
   tones(0xFF151C22,0xFF202B34,0xFF303E49,0xFFEAF1F6,0xFFABC5DB,0xFF9BCFCB))
  ThemePack.AMBER->PackTones(
   tones(0xFFFFF5DE,0xFFFFFCF2,0xFFF7E7C1,0xFF372709,0xFF855000,0xFF973C18),
   tones(0xFF211A0B,0xFF312613,0xFF44361B,0xFFFFF3D5,0xFFFFCA46,0xFFFFA16D))
  ThemePack.HIGH_CONTRAST->PackTones(
   tones(0xFFF3F3F3,0xFFFFFFFF,0xFFE0E0E0,0xFF000000,0xFF00189A,0xFF720040),
   tones(0xFF000000,0xFF111111,0xFF252525,0xFFFFFFFF,0xFFFFED50,0xFF66F6FF))
 }
}

@Composable internal fun ThemePack.swatch(dark:Boolean):PackColors{
 if(this==ThemePack.DYNAMIC&&Build.VERSION.SDK_INT>=31){
  val context=LocalContext.current
  return remember(context,LocalConfiguration.current,dark){
   val scheme=if(dark)dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
   PackColors(
    ground=if(dark)scheme.surfaceContainerLowest else scheme.surfaceContainerLow,
    panel=if(dark)scheme.surfaceContainer else scheme.surfaceContainerLowest,
    surface=if(dark)scheme.surfaceContainerHigh else scheme.surfaceContainerHighest,
    ink=scheme.onSurface,accent=scheme.primary,partner=scheme.tertiary
   )
  }
 }
 val tones=packs[ordinal]
 return if(dark)tones.night else tones.day
}

internal val ThemePack.title get()=styleTitle(labelRu)
