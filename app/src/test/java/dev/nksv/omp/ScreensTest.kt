package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ScreensTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 private fun save(s:String,dialog:Boolean=false){
  ui.waitForIdle()
  val folder=File("build/screens").also{it.mkdirs()}
  ui.runOnIdle{
   val v=ui.activity.window.decorView
   val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
   val canvas=Canvas(b)
   v.draw(canvas)
   if(dialog){
    val overlay=android.view.inspector.WindowInspector.getGlobalWindowViews().last()
    check(overlay!==v)
    val pos=IntArray(2)
    overlay.getLocationOnScreen(pos)
    canvas.translate(pos[0].toFloat(),pos[1].toFloat())
    overlay.draw(canvas)
   }
   File(folder,"$s.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,95,it)}
  }
 }
 @Test fun removingLoginPreservesOtherBillingRoutes(){
  val vm=Pocket(ui.activity)
  val login=loginRoutes.single{it.providerId=="anthropic"}
  val paid=Model("anthropic","claude","Claude")
  val subscription=paid.copy(source=login.id)
  val old=ThreadData(model=subscription.key)
  vm.models=listOf(paid)
  vm.accounts=setOf(paid.source)
  vm.oauthChanged(login,listOf(subscription))
  vm.select(subscription,"inherit")
  check(vm.current==subscription&&vm.current?.runtimeKey==paid.key)
  check(vm.accounts==setOf("anthropic","oauth-anthropic"))
  val persisted=vm.prefs.getString("models.${login.id}",null)
  check(org.json.JSONArray(persisted).readModels()==listOf(subscription))
  vm.oauthChanged(login,emptyList())
  check(vm.current==null&&vm.models==listOf(paid)&&vm.accounts==setOf(paid.source))
  check(!vm.prefs.contains("models.${login.id}"))
  vm.select(paid,"inherit")
  vm.open(old)
  check(vm.current==null)
 }
 @Test fun slideAcrossTabsAndReleaseOutside(){
  val vm=Pocket(ui.activity)
  ui.setContent { PocketTheme(vm.appearance){Root(vm)} }
  val chat=ui.onNodeWithContentDescription("Чат")
  chat.performTouchInput{swipe(center,center.copy(x=center.x+width*2f),durationMillis=310)}
  ui.onNodeWithContentDescription("Провайдеры").assertIsSelected()
  ui.onNodeWithContentDescription("Провайдеры").performTouchInput{
   swipe(center,center.copy(x=center.x-width,y=-height*2f),durationMillis=310)
  }
  ui.onNodeWithContentDescription("Провайдеры").assertIsSelected()
  chat.performTouchInput{longClick(center)}
  ui.onNodeWithText("Недавние чаты").assertIsDisplayed()
  ui.onNode(hasText("Новый чат") and hasAnySibling(hasText("Недавние чаты"))).performClick()
  chat.assertIsSelected()
 }
 @Test fun appearanceKeepsPersonalChoicesWhenChangingStylesAndSavingPower(){
  val vm=Pocket(ui.activity)
  vm.tab=2
  ui.setContent { PocketTheme(vm.appearance){Root(vm)} }
  fun tap(label:String)=ui.onNodeWithText(label).performClick()
  tap("Оформление")
  tap("Тёмная")
  tap("Все ${ThemePack.available.size}")
  ui.onNodeWithText("Океан").performScrollTo().performClick()
  ui.onNodeWithText("Свернуть").performScrollTo().performClick()
  ui.onNodeWithText("Океан").assertIsSelected()
  ui.onNodeWithContentDescription("Апельсин").performScrollTo().performClick()
  tap("Текст")
  tap("Спокойное")
  tap("С засечками")
  ui.onNodeWithContentDescription("Увеличить текст").performClick()
  save("AppearanceText")
  tap("Фон")
  tap("Сияние")
  tap("Яркий")
  save("AppearanceBackground")
  tap("Стиль")
  for(style in Finish.entries){
   tap(style.title)
   ui.runOnIdle{check(vm.appearance.look.finish==style)}
  }
  tap("Стекло")
  tap("Матовое")
  save("AppearanceStyle")
  ui.onNodeWithText("Плотно").performScrollTo().performClick()
  val saved=ui.runOnIdle{Appearance(vm.prefs).look}
  check(saved.pack==ThemePack.OCEAN&&saved.accent==Accent.ORANGE&&saved.scale==105&&saved.font==Lettering.SERIF)
  check(saved.finish==Finish.GLASS&&saved.glass==Glass.FROSTED&&saved.spacing==Spacing.TIGHT)
  check(saved.backdrop==Backdrop.AURORA&&saved.strength==Strength.BOLD&&saved.motion==Motion.CALM)
  tap("Цвета")
  ui.onNodeWithText("Эко").performScrollTo().performClick()
  tap("Фон")
  ui.onNodeWithText("Выключить «Эко»").assertIsDisplayed()
  ui.runOnIdle{
   val prefs=Appearance(vm.prefs).look
   val effective=prefs.effective(true)
   check(prefs.copy(theme=saved.theme)==saved)
   check(effective.finish==Finish.SOLID&&effective.motion==Motion.OFF&&effective.backdrop==Backdrop.NONE)
  }
  tap("Цвета")
  tap("Тёмная")
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithContentDescription("Ещё").assertIsSelected()
  ui.runOnIdle{check(vm.panel.isEmpty()&&Appearance(vm.prefs).look==saved)}
 }
 @Test fun legacyAppearanceAndReset(){
  val prefs=ui.activity.getSharedPreferences("previousAppearance",0)
  prefs.edit().putString("appearance.accent","ORANGE").putString("appearance.finish","TONAL")
   .putBoolean("appearance.reduceMotion",true).putInt("appearance.scale",130).apply()
  val a=Appearance(prefs)
  check(a.look.motion==Motion.OFF&&a.look.finish==Finish.SOFT&&a.look.accent==Accent.ORANGE&&a.look.scale==130)
  a.update{DefaultLook}
  check(Appearance(prefs).look==DefaultLook)
  check(DefaultLook.effective(false).motion==Motion.OFF)
 }
 @Test fun webSearchFollowsSubscriptionAndKeepsKeylessChoice(){
  val vm=Pocket(ui.activity)
  val account=Model("oauth-openai-codex","gpt-6-luna","GPT")
  val api=account.copy(source="openai")
  vm.models=listOf(account,api)
  vm.accounts=setOf(account.source,api.source)
  vm.chosen=account.key
  vm.panel="settings"
  ui.setContent { PocketTheme(vm.appearance){Root(vm)} }
  fun tap(label:String)=ui.onNodeWithText(label).performClick()
  tap("Поиск в интернете")
  tap("ChatGPT")
  ui.runOnIdle{check(vm.search.resolve(vm.current)?.selector=="web/hosted");vm.chosen=api.key}
  ui.onNodeWithText("На паузе").assertIsDisplayed()
  tap("Поиск в интернете")
  tap("OpenAI API")
  tap("Отмена")
  ui.runOnIdle{check(vm.search.resolve(vm.current)==null)}
  tap("Авто")
  ui.onNodeWithText("Авто · Exa").assertIsDisplayed()
  ui.runOnIdle{vm.panel="";vm.chosen=account.key}
  ui.onNodeWithContentDescription("Поиск в интернете: Авто · ChatGPT").performClick()
  save("Search",true)
  tap("Exa")
  tap("Ключ API")
  ui.onNodeWithText("Использовать Exa").assertIsNotEnabled()
  tap("Сводки")
  save("SearchExa",true)
  ui.onNodeWithText("Введите ключ Exa").performTextInput("draft-only")
  tap("Без ключа")
  tap("Использовать Exa")
  ui.runOnIdle{
   val saved=Pocket(ui.activity).search
   check(saved==SearchChoice(SearchService.Exa)&&saved.resolve(account)?.keyless==true)
   check(!vm.vault.has(SearchService.Exa.vaultId))
  }
  ui.onNodeWithContentDescription("Добавить").performClick()
  tap("Поиск в интернете")
  tap("Выключен")
  ui.runOnIdle{check(vm.search.resolve(account)==null)}
  ui.onNodeWithContentDescription("Поиск в интернете: Exa").assertDoesNotExist()
 }
 @Test fun tour(){
  val vm=Pocket(ui.activity)
  vm.models=catalog(ui.activity)
  check(vm.models.size>700)
  ui.setContent { PocketTheme(vm.appearance){ Root(vm) } }
  ui.onNodeWithText("Мои проекты").assertIsDisplayed()
  save("Home")
  ui.onNodeWithText("Подключить провайдера").performClick()
  ui.onNodeWithText("OpenCode").assertIsDisplayed()
  save("Providers")
  ui.onNodeWithText("OpenAI").performClick()
  ui.onNodeWithText("ChatGPT").performClick()
  ui.onNodeWithText("Войти через OMP").assertIsDisplayed()
  ui.onNodeWithText("Введите ключ API").assertDoesNotExist()
  ui.runOnIdle{check(vm.picked.id=="oauth-openai-codex")}
  save("ChatGPT",true)
  ui.onNodeWithText("Ключ API").performClick()
  ui.onNodeWithText("Введите ключ API").assertExists()
  ui.onNodeWithContentDescription("Закрыть").performClick()
  ui.runOnIdle{vm.accounts=setOf("openai","anthropic")}
  ui.onNodeWithContentDescription("Настроить OpenAI").assertIsDisplayed()
  save("Accounts")
  ui.runOnIdle{vm.accounts=emptySet()}
  ui.onNodeWithText("OpenCode").performClick()
  ui.onNodeWithText("Кредиты").performClick()
  ui.onNodeWithText("OpenCode Zen").assertExists()
  ui.onNodeWithText("Go").performClick()
  ui.waitForIdle()
  save("Connection",true)
  check(vm.picked.name=="OpenCode Go"&&vm.sheet=="connection")
  ui.runOnIdle {vm.sheet="";vm.tab=0}
  ui.onNodeWithText("Мои проекты").performClick()
  ui.onNodeWithText("Новый проект").performClick()
  ui.onNodeWithText("Название проекта").performTextInput("Атлас")
  ui.onNodeWithText("Создать проект").performClick()
  ui.onNodeWithText("Атлас").assertIsDisplayed()
  ui.runOnIdle{
   val first=vm.active
   val folder=vm.home
   val file=File(folder,"one.txt").apply{writeText("one")}
   vm.updateDraft("Первый")
   vm.newChat()
   check(vm.home==folder && vm.active.id!=first.id && vm.draft.isEmpty())
   vm.remove(first)
   check(vm.home==folder && file.readText()=="one")
   vm.newChat(null)
   check(vm.home!=folder)
  }
  ui.runOnIdle{vm.panel="settings"}
  save("Settings")
  ui.onNodeWithText("Доступ к командам").performClick()
  ui.onNodeWithText("Авто").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Automatic)}
  ui.onNodeWithText("Полный").performClick()
  ui.onNodeWithText("Отмена").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Automatic)}
  ui.onNodeWithText("Полный").performClick()
  ui.onNodeWithText("Разрешить").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Full);vm.toggle("editing",false);check(vm.approval==Approval.Manual);vm.sheet=""}
  ui.onNodeWithText("Рассуждения").performClick()
  ui.runOnIdle{check(vm.showThinking)}
  ui.onNodeWithText("Агент OMP").performClick()
  ui.onNodeWithText("Субагенты и JavaScript").performClick()
  ui.onNodeWithText("Память OMP").performClick()
  ui.runOnIdle{
   check(vm.advancedTools&&vm.nativeMemory)
   val readOnly=Access(vm.editing,vm.approval,vm.advancedTools,vm.nativeMemory)
   check(readOnly.tools(listOf("new_context")).none{it in listOf("write","bash","new_context","task","eval","retain")})
   vm.toggle("editing",true)
  }
  ui.onNodeWithText("Слова").performClick()
  ui.onNodeWithText("workflowz",substring=true).assertExists()
  ui.runOnIdle{vm.panel="settings"}
  ui.onNodeWithText("Оформление").performClick()
  ui.onNodeWithText("Светлая").performClick()
  ui.onNodeWithText("Акцент").assertIsDisplayed()
  save("Appearance")
  ui.onNodeWithText("OLED").performClick()
  ui.runOnIdle{vm.panel="";vm.newChat();vm.accounts=setOf(vm.picked.id)
   val candidate=vm.models.first{it.source==vm.picked.id&&"high" in it.thinking}
   vm.chosen=candidate.key;vm.effort="high";vm.pickModels()}
  ui.onNodeWithText("Готово").assertIsDisplayed()
  save("Picker",true)
  ui.onNodeWithText("Готово").performClick()
  ui.waitForIdle()
  check(vm.current?.source==vm.picked.id)
  ui.runOnIdle{vm.pending=json("id" to "test","method" to "select","title" to "Allow tool: write\nPath: hello.txt\nContent:\nHello world","approval" to true,"options" to org.json.JSONArray(listOf("Approve","Approve write for this session","Deny")))}
  ui.onNodeWithText("Отклонить").assertIsDisplayed()
  save("Approval",true)
  ui.runOnIdle{vm.pending=null}
  ui.onNodeWithContentDescription("Меню").performClick()
  save("Drawer")
 }
}
