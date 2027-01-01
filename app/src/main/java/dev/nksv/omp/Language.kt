package dev.nksv.omp

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.*
import java.util.Locale

// The service, notification builder and UI share the same selection, even on Android 10.
internal object Language {
 var choice by mutableStateOf("system")
 var english by mutableStateOf(false)
 fun load(context:Context){
  choice=context.getSharedPreferences("prefs",0).getString("locale","system")?:"system"
  english=if(choice=="system")android.content.res.Resources.getSystem().configuration.locales[0].language!="ru" else choice=="en"
 }
 fun localized(context:Context):Context{
  val cfg=Configuration(context.resources.configuration)
  cfg.setLocale(Locale.forLanguageTag(if(english)"en" else "ru"))
  // Keep the Activity in the base-context chain for activity results, Back and permissions.
  return android.view.ContextThemeWrapper(context,0).apply{applyOverrideConfiguration(cfg)}
 }
 val codes=listOf("system","ru","en")
 val labels get()=listOf(bi("Системный","System"),"Русский","English")
 val index get()=codes.indexOf(choice).coerceAtLeast(0)
 fun select(vm:Pocket,position:Int){
  val next=codes.getOrNull(position)?:return
  if(next==choice)return
  vm.prefs.edit().putString("locale",next).apply()
  load(vm.ctx)
  vm.runtime.visibility()
 }
}
// Keep both variants until composition, including for errors produced before a language change.
data class UiText(val ru:String,val en:String){
 val text get()=bi(ru,en)
}

internal fun bi(ru:String,en:String)=if(Language.english)en else ru

internal fun styleTitle(ru:String)=if(!Language.english)ru else when(ru){
 "Авто"->"Auto"
 "Светлая"->"Light"
 "Тёмная"->"Dark"
 "Эко"->"Eco"
 "Из палитры"->"From palette"
 "Синий"->"Blue"
 "Ирис"->"Iris"
 "Малиновый"->"Berry"
 "Апельсин"->"Orange"
 "Золотой"->"Gold"
 "Свой цвет"->"Custom"
 "Бирюзовый"->"Teal"
 "Серебро"->"Silver"
 "Монохром"->"Mono"
 "Прямые"->"Straight"
 "Мягкие"->"Soft"
 "Круглые"->"Round"
 "Плотно"->"Tight"
 "Обычно"->"Normal"
 "Свободно"->"Spacious"
 "Базовый"->"Solid"
 "Стекло"->"Glass"
 "Мягкий"->"Soft"
 "Линза"->"Lens"
 "Прозрачное"->"Clear"
 "Матовое"->"Frosted"
 "Тихий"->"Subtle"
 "Обычный"->"Regular"
 "Яркий"->"Bold"
 "Медленно"->"Slow"
 "Быстро"->"Fast"
 "Полное"->"Full"
 "Спокойное"->"Calm"
 "Без анимации"->"Off"
 "Системный"->"System"
 "С засечками"->"Serif"
 "Моно"->"Mono"
 "Графит"->"Graphite"
 "Кобальт"->"Cobalt"
 "Полночь"->"Midnight"
 "Бумага"->"Paper"
 "Лес"->"Forest"
 "Океан"->"Ocean"
 "Закат"->"Sunset"
 "Сакура"->"Sakura"
 "Лаванда"->"Lavender"
 "Мята"->"Mint"
 "Кофе"->"Coffee"
 "Сланец"->"Slate"
 "Янтарь"->"Amber"
 "Высокий контраст"->"High contrast"
 "Без фона"->"None"
 "Сияние"->"Aurora"
 "Рельеф"->"Terrain"
 "Шёлк"->"Silk"
 "Созвездия"->"Constellations"
 "Переливы"->"Mesh"
 "Север"->"North"
 "Рябь"->"Ripple"
 "Нити"->"Threads"
 "Зарево"->"Glow"
 "Лучи"->"Rays"
 "Капли"->"Drops"
 "Матрица"->"Matrix"
 "Потоки"->"Streams"
 "Плазма"->"Plasma"
 "Орбиты"->"Orbits"
 "Блики"->"Caustics"
 "Боке"->"Bokeh"
 "Затмение"->"Eclipse"
 "Прибой"->"Surf"
 "Течение"->"Current"
 "Сумерки"->"Dusk"
 else->ru
}
