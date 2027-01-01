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
  return context.createConfigurationContext(cfg)
 }
 fun cycle(vm:Pocket){
  val next=when(choice){"system"->"ru";"ru"->"en";else->"system"}
  vm.prefs.edit().putString("locale",next).apply()
  load(vm.ctx)
 }
}
internal fun bi(ru:String,en:String)=if(Language.english)en else ru
