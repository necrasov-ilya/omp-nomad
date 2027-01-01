package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="ru-rRU-w392dp-h860dp-420dpi")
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
  vm.tab=Tabs.Settings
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
   ui.onNodeWithText(style.title).performScrollTo().performClick()
   ui.runOnIdle{check(vm.appearance.look.finish==style)}
  }
  ui.onNodeWithText("Стекло").performScrollTo().performClick()
  ui.onNodeWithText("Матовое").performScrollTo().performClick()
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
  ui.onNodeWithContentDescription("Настройки").assertIsSelected()
  ui.runOnIdle{check(vm.panel==PocketPanel.None&&Appearance(vm.prefs).look==saved)}
 }
 @Test fun manualStylingPreservesSavedChoicesWithoutPresets(){
  val vm=Pocket(ui.activity)
  vm.tab=Tabs.Settings;vm.panel=PocketPanel.Appearance
  vm.appearance.update{styled(Finish.GLASS).copy(scale=110,motion=Motion.OFF,font=Lettering.SERIF,backdrop=Backdrop.CURRENT)}
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Стиль").performClick()
  listOf("Готовые темы","Опал","Киото","Лагуна").forEach{ui.onNodeWithText(it).assertDoesNotExist()}
  ui.onNodeWithText("Прозрачное").performScrollTo().performClick()
  ui.runOnIdle{
   val saved=Appearance(vm.prefs).look
   check(saved.glass==Glass.CLEAR&&saved.finish==Finish.GLASS&&saved.backdrop==Backdrop.CURRENT)
   check(saved.scale==110&&saved.font==Lettering.SERIF&&saved.motion==Motion.OFF)
  }
  ui.onNodeWithText("Линза").performScrollTo().performClick().assertIsSelected()
 }

 @Test fun removedOptionsUseDefaultsAndReset(){
  val prefs=ui.activity.getSharedPreferences("previousAppearance",0)
  prefs.edit().putString("appearance.accent","ORANGE").putString("appearance.finish","TONAL")
   .putBoolean("appearance.reduceMotion",true).putInt("appearance.scale",130).apply()
  val a=Appearance(prefs)
  check(a.look.motion==Motion.FULL&&a.look.finish==Finish.SOLID&&a.look.accent==Accent.ORANGE&&a.look.scale==130)
  prefs.edit().putString("appearance.pack","PAPER").putString("appearance.corners","MEDIUM")
   .putString("appearance.spacing","TIGHT").apply()
  for(retired in listOf("LINEN","PRISM","BRUTAL","PAPER","SIGNAL","NACRE")){
   prefs.edit().putString("appearance.finish",retired).apply()
   val updated=Appearance(prefs)
   check(updated.look==a.look.copy(finish=Finish.SOLID,pack=ThemePack.PAPER,corners=Corners.MEDIUM,spacing=Spacing.TIGHT))
   check(prefs.getString("appearance.finish",null)==retired)
  }
  a.update{DefaultLook}
  check(Appearance(prefs).look==DefaultLook)
  check(DefaultLook.effective(false).motion==Motion.OFF)
 }
 @Test fun chatActionsAreLocalAndSettingsRemainSearchable(){
  val vm=Pocket(ui.activity)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Действия чата").performClick()
  for(title in listOf("Настройки","Провайдеры","Рассуждения","Доступ к командам","Поиск в интернете")){
   ui.onNode(hasText(title) and hasAnyAncestor(isPopup())).assertDoesNotExist()
  }
  ui.onNode(hasText("Файлы проекта") and hasAnyAncestor(isPopup())).assertIsDisplayed().performClick()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithContentDescription("Настройки").performClick()
  ui.onNodeWithContentDescription("Настройки").assertIsSelected()
  ui.onNodeWithText("Среда OMP",substring=true).assertIsDisplayed()
  ui.onNodeWithContentDescription("Поиск в настройках").performClick()
  ui.onNode(hasSetTextAction()).performTextInput("лицензии")
  ui.onNodeWithText("О приложении").assertIsDisplayed()
  ui.onNodeWithText("Оформление").assertDoesNotExist()
  ui.onNode(hasSetTextAction()).performTextReplacement("нет такого")
  ui.onNodeWithText("Ничего не найдено").assertIsDisplayed()
  ui.onNodeWithContentDescription("Закрыть поиск").performClick()
  ui.onNodeWithContentDescription("Чат").performClick()
  ui.onNodeWithContentDescription("Меню").performClick()
  ui.onNodeWithText("Настройки").performClick()
  ui.onNodeWithText("Доступ к командам").assertIsDisplayed()
  ui.onNodeWithText("Файлы проекта").assertDoesNotExist()
  ui.onNodeWithContentDescription("Настройки").assertIsSelected()
 }
 @Test fun webSearchKeepsChatGptOnOpenCodeAndPreservesKeylessChoice(){
  val vm=Pocket(ui.activity)
  val account=Model("oauth-openai-codex","gpt-6-luna","GPT")
  val api=account.copy(source="openai")
  val code=Model("opencode-go","glm-5.3","GLM-5.3")
  vm.models=listOf(code,account,api)
  vm.accounts=setOf(code.source,account.source,api.source)
  vm.chosen=code.key
  vm.tab=Tabs.Settings
  ui.setContent { PocketTheme(vm.appearance){Root(vm)} }
  fun tap(label:String)=ui.onNodeWithText(label).performClick()
  tap("Поиск в интернете")
  tap("ChatGPT")
  ui.runOnIdle{
   check(vm.current==code&&vm.tab==Tabs.Settings&&vm.sheet==PocketSheet.None)
   check(vm.searchRoute()?.selector==account.runtimeKey&&Pocket(ui.activity).search==vm.search)
  }
  ui.onNodeWithText("ChatGPT").assertIsDisplayed()
  tap("Поиск в интернете")
  ui.onNode(hasText("ChatGPT") and isSelected()).assertIsDisplayed()
  ui.onNodeWithText("на паузе",substring=true).assertDoesNotExist()
  save("Search",true)
  tap("OpenAI API")
  tap("Отмена")
  ui.runOnIdle{
   check(vm.current==code&&vm.search.source==account.source)
   vm.chosen=account.key
   check(vm.searchRoute()?.selector=="web/hosted")
   vm.chosen=api.key
   check(vm.searchRoute()?.selector==account.runtimeKey)
  }
  tap("Авто")
  ui.onNodeWithText("Авто · Exa").assertIsDisplayed()
  ui.runOnIdle{vm.tab=Tabs.Chat;vm.chosen=account.key}
  ui.onNodeWithContentDescription("Поиск в интернете: Авто · ChatGPT").assertDoesNotExist()
  ui.onNodeWithContentDescription("Настройки").performClick()
  ui.onNodeWithText("Авто · ChatGPT").assertIsDisplayed()
  tap("Поиск в интернете")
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
   check(saved==SearchChoice(SearchService.Exa)&&vm.searchRoute(saved)?.keyless==true)
   check(!vm.vault.has(SearchService.Exa.vaultId))
  }
  tap("Поиск в интернете")
  tap("Выключен")
  ui.runOnIdle{
   check(vm.searchRoute()==null)
   vm.chosen=code.key
   vm.oauthChanged(loginBySource.getValue(account.source),emptyList())
  }
  ui.onNodeWithContentDescription("Поиск в интернете: Exa").assertDoesNotExist()
  tap("Поиск в интернете")
  tap("Подключить")
  ui.runOnIdle{
   check(vm.sheet==PocketSheet.Connection&&vm.picked.id==account.source&&vm.current==code)
   vm.oauthChanged(loginBySource.getValue(account.source),listOf(account))
   check(vm.sheet==PocketSheet.Search&&vm.current==code)
  }
  tap("ChatGPT")
  ui.runOnIdle{
   vm.oauthChanged(loginBySource.getValue(account.source),emptyList())
   check(vm.current==code&&vm.searchRoute()==null&&Pocket(ui.activity).search==SearchChoice())
  }
 }
 @Test fun listPickerKeepsSuggestionRowsUntilReopened(){
  val vm=Pocket(ui.activity)
  val (a,pin,c,d,other)=listOf("A","B","C","D","E").map{
   Model(if(it=="E")"openrouter" else "openai",it,"Model $it",thinking=listOf("high"))
  }
  vm.models=listOf(a,pin,c,d,other)
  vm.accounts=setOf(a.source,other.source)
  vm.favorite(pin)
  vm.select(d,"inherit")
  vm.pickModels()
  ui.setContent{PocketTheme(vm.appearance){if(vm.sheet==PocketSheet.Models)Models(vm)}}
  fun row(m:Model)=ui.onNodeWithText(m.name)
  fun order(vararg models:Model)=models.map{row(it).assertIsDisplayed().fetchSemanticsNode().boundsInWindow.top}
   .also{tops->check(tops.zipWithNext().all{(x,y)->x<y}){"Unexpected picker order: $tops"}}
  val positions=order(pin,d,a,c)
  row(c).performClick().assertIsSelected()
  check(order(pin,d,a,c)==positions)
  ui.onNodeWithText("Уровень усилий").performClick()
  ui.onNodeWithText("Высокий").performClick()
  check(order(pin,d,a,c)==positions)
  ui.runOnIdle{check(vm.current==d)}
  ui.onNodeWithText("Готово").performClick()
  ui.runOnIdle{check(vm.current==c&&vm.effort=="high");vm.pickModels()}
  order(pin,c,d,a)
  ui.onNodeWithText("Другие модели").performClick()
  row(other).performClick()
  row(other).assertIsSelected()
  val extended=order(pin,c,d,a,other)
  row(d).performClick().assertIsSelected()
  check(order(pin,c,d,a,other)==extended)
  ui.runOnIdle{vm.accounts=setOf(a.source)}
  row(other).assertDoesNotExist()
  order(pin,c,d,a)
 }

 @Test fun listPickerFiltersPinsAndCommitsOnlyOnDone(){
  val vm=Pocket(ui.activity)
  val direct=Model("openai","gpt-6.3-astra","GPT 6.3 Astra",272000,listOf("medium","high"))
  val code=Model("opencode-go","glm-5.3","GLM-5.3",128000,listOf("low","high"))
  val ds=code.copy(id="deepseek-v4",name="DeepSeek V4 Flash")
  val alt=code.copy(source="openrouter",name="GLM-5.3 Router")
  vm.accounts=setOf(direct.source,code.source,alt.source)
  vm.models=listOf(direct,code,ds,alt)
  vm.select(direct,"medium")
  vm.updateDraft("Мой черновик")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  fun tap(value:String)=ui.onNodeWithText(value).performClick()
  fun action(value:String)=ui.onNodeWithContentDescription(value).performClick()
  action("Выбрать модель")
  save("Models",true)
  tap("Другие модели")
  tap("OpenCode Go")
  ui.onNodeWithText("Поиск среди моделей").performTextInput("glm")
  ui.onNodeWithText(alt.name).assertDoesNotExist()
  ui.onNodeWithText(ds.name).assertDoesNotExist()
  ui.onNodeWithText("Готово").assertIsNotEnabled()
  action("Закрепить "+code.name)
  action("Очистить")
  action("Закрепить "+ds.name)
  action("Настроить закреплённые")
  action("Поднять "+ds.name)
  tap("Скрыть остальные")
  ui.runOnIdle{
   val loaded=Pocket(ui.activity)
   check(loaded.pinnedOnly&&loaded.favourites==listOf(ds.key,code.key))
  }
  save("PinnedModels",true)
  tap("Готово")
  action("Назад")
  ui.onNodeWithText(alt.name).assertDoesNotExist()
  tap(code.name)
  tap("Уровень усилий")
  ui.onNodeWithText("Fast").assertDoesNotExist()
  tap("Высокий")
  ui.runOnIdle{check(vm.current==direct&&vm.effort=="medium")}
  tap("Готово")
  ui.runOnIdle{check(vm.current==code&&vm.effort=="high"&&vm.draft=="Мой черновик"){"${vm.current} ${vm.effort} ${vm.draft}"}}
  action("Выбрать модель")
  ui.onNodeWithText(direct.name).assertDoesNotExist()
  tap("Другие модели")
  ui.onNodeWithText(direct.name).assertIsDisplayed()
  tap(alt.name)
  ui.onNodeWithText(alt.name).assertIsSelected()
  action("Закрыть")
  ui.runOnIdle{check(vm.current==code&&vm.effort=="high")}
 }

 @Test fun oldStarsKeepBothAccountsAndOrderAcrossReconnect(){
  val a=Model("anthropic","sonnet","Sonnet")
  val b=a.copy(source="oauth-anthropic")
  val extra=Model("openai","astra","Astra")
  val vm=Pocket(ui.activity)
  vm.prefs.edit().putString("modelPins",org.json.JSONArray(listOf(a.key,b.key)).toString()).apply()
  val next=Pocket(ui.activity)
  check(next.favourites==listOf(a.key,b.key))
  next.swapPins(a,b)
  val all=listOf(extra,a,b)
  val accounts=all.map{it.source}.toSet()
  fun results(sources:Set<String>,query:String="")=modelShelf(all,sources,Pocket(ui.activity).favourites,listOf(extra.key),query=query)
  check(results(accounts-b.source)==listOf(a,extra))
  check(results(accounts)==listOf(b,a,extra))
  check(results(accounts,"OAuth sonnet")==listOf(b))
  next.showPinnedOnly(true)
  next.favorite(a);next.favorite(b)
  check(!next.pinnedOnly&&Pocket(ui.activity).favourites.isEmpty())
 }

 @Test fun effortIsAdjustedBelowTheDraftWithoutChangingModel(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(openAiPicker=true)}
  val m=Model("openai","gpt-6.3-astra","GPT 6.3 Astra",thinking=listOf("low","medium","high","xhigh"))
  val plain=Model("openai","text","Текстовая модель")
  vm.accounts=setOf(m.source);vm.models=listOf(m,plain)
  vm.select(m,"medium");vm.updateDraft("Сверь размеры и сохрани результат")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val control=ui.onNodeWithContentDescription("Изменить уровень рассуждения")
  val editor=ui.onNode(hasSetTextAction())
  check(control.fetchSemanticsNode().boundsInRoot.top>=editor.fetchSemanticsNode().boundsInRoot.bottom)
  ui.runOnIdle{vm.setAccess(Approval.Full)}
  ui.onNodeWithContentDescription("Добавить · полный доступ").assertIsDisplayed()
  save("Composer")
  val send=ui.onNodeWithContentDescription("Отправить")
  send.performTouchInput{down(center)}
  ui.mainClock.advanceTimeBy(400)
  ui.onNodeWithText("Интеллект").assertIsDisplayed()
  val high=ui.onNodeWithText("Высокий").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
  val centerY=send.fetchSemanticsNode().boundsInRoot.center.y
  send.performTouchInput{moveBy(androidx.compose.ui.geometry.Offset(0f,high.center.y-centerY))}
  save("Intelligence")
  send.performTouchInput{moveTo(center);up()}
  ui.onNodeWithText("Интеллект").assertDoesNotExist()
  ui.runOnIdle{check(vm.effort=="medium"&&vm.draft=="Сверь размеры и сохрани результат"&&!vm.busy)}
  control.performClick()
  val track=ui.onNodeWithContentDescription("Уровень рассуждения")
  track.performTouchInput{swipeLeft()}
  ui.runOnIdle{check(vm.effort=="inherit")}
  track.performTouchInput{click(androidx.compose.ui.geometry.Offset(width*.8f,center.y))}
  ui.runOnIdle{check(vm.effort=="xhigh"&&vm.current==m)}
  save("Effort")
  ui.runOnIdle{vm.toggle("advanced",true)}
  track.performTouchInput{click(centerRight)}
  ui.runOnIdle{check(vm.orchestration)}
  save("Orchestration")
  track.performTouchInput{click(centerLeft)}
  ui.runOnIdle{check(vm.effort=="inherit")}
  ui.onNodeWithContentDescription("Выбрать модель").performClick()
  ui.onNodeWithText(plain.name).performClick()
  ui.onNodeWithText("Готово").performClick()
  ui.runOnIdle{check(vm.current==plain&&vm.draft=="Сверь размеры и сохрани результат")}
  ui.onNodeWithContentDescription("Выбрать модель").performClick()
  ui.onNodeWithText("Готово").assertIsDisplayed()
 }
 @Test fun switchThreeChatsPreservesDraftRequestAndSupportsAnotherTask(){
  val vm=Pocket(ui.activity)
  val tasks=(1..3).map{n->ThreadData(title="Проект $n",lines=listOf(Line("user","Проверить папку"),Line("agent")),running=true)}
  vm.chats=tasks
  for((i,chat) in tasks.withIndex())vm.runs[chat.id]=LiveRun(chat,i+1)
  val approval=json("id" to "same","method" to "confirm","title" to "Разрешить?")
  val other=org.json.JSONObject(approval.toString())
  vm.runs.getValue(tasks[0].id).receive(approval)
  vm.runs.getValue(tasks[1].id).receive(other)
  vm.updateDraft("Следующее задание")
  vm.attachments=listOf(Attachment("text.md"))
  val draft=vm.active
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  fun openTasks(){
   ui.onNodeWithContentDescription("Активные задачи").assertDoesNotExist()
   ui.onNodeWithContentDescription("Действия чата").performClick()
   ui.onNodeWithText("Активные задачи").performClick()
  }
  openTasks()
  ui.onNodeWithText("Лимит активных задач",substring=true).assertDoesNotExist()
  ui.onNodeWithText("Без ограничений").performClick()
  ui.runOnIdle{check(vm.unlimitedRuns&&nextSlot(vm.runs.values)==4)}
  save("Tasks",true)
  ui.onNode(hasText("Проект 2") and hasText("Нужен ответ")).performClick()
  ui.onNodeWithText("Ответить позже").performClick()
  ui.runOnIdle{
   vm.answer(json("confirmed" to true),approval)
   check(vm.pending===other)
   vm.remove(tasks[0]);check(tasks[0] in vm.chats)
  }
  openTasks()
  ui.onNodeWithContentDescription("Остановить задачу 3").performClick()
  ui.runOnIdle{
   check(vm.runs.getValue(tasks[2].id).stopping&&vm.runs.values.count{it.stopping}==1)
   vm.open(draft)
   check(vm.draft=="Следующее задание"&&vm.attachments.single().name=="text.md"&&!vm.activeBusy)
  }
 }
 @Test fun streamingFollowsTheTailUnlessReadingHistory(){
  val vm=Pocket(ui.activity)
  val initial=Line("agent",body="Строка текста\n".repeat(48))
  vm.active=ThreadData(lines=listOf(Line("user","Запрос"),initial),running=true)
  vm.chats=listOf(vm.active)
  val run=LiveRun(vm.active,1)
  vm.runs[run.id]=run
  vm.toggle("thinking",true)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val feed=ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Строка текста",substring=true)))
  val meter=ui.onNodeWithContentDescription("Заполнение контекста")
  val header=meter.assertIsDisplayed().getUnclippedBoundsInRoot()
  fun checkHeader(){
   ui.onNodeWithContentDescription("Активные задачи").assertDoesNotExist()
   check(header==meter.assertIsDisplayed().getUnclippedBoundsInRoot())
  }
  checkHeader()
  ui.runOnIdle{
   run.progress="Пишу ответ"
   vm.active=vm.active.withReply(initial.copy(body=initial.body+"Поступил текст\n".repeat(8),thoughts=listOf(Thought("Открываю файлы",0))))
  }
  checkHeader()
  val text=ui.onNodeWithText("Поступил текст",substring=true)
  check(text.getUnclippedBoundsInRoot().bottom<feed.getUnclippedBoundsInRoot().bottom)
  ui.runOnIdle{
   vm.updateDraft("Следующий вопрос\nс продолжением")
   run.progress="Рассуждаю"
  }
  checkHeader()
  ui.runOnIdle{vm.updateDraft("")}
  feed.performTouchInput{swipeDown()}
  val end=ui.onNodeWithContentDescription("В конец")
  end.assertIsDisplayed()
  ui.runOnIdle{vm.active=vm.active.withReply(initial.copy(body=initial.body+"Новая строка\n".repeat(20)))}
  end.assertIsDisplayed()
  save("Reading")
  val tail=ui.onNodeWithText("Новая строка",substring=true)
  val before=tail.getUnclippedBoundsInRoot().top
  ui.mainClock.autoAdvance=false
  end.performClick()
  ui.mainClock.advanceTimeBy(80)
  val moving=tail.getUnclippedBoundsInRoot().top
  ui.mainClock.autoAdvance=true
  val after=tail.getUnclippedBoundsInRoot().top
  check(before>moving&&moving>after){"Смещения: $before, $moving, $after"}
  end.assertDoesNotExist()
  check(tail.getUnclippedBoundsInRoot().bottom<feed.getUnclippedBoundsInRoot().bottom)
  val plan=listOf(PlanPhase("Подготовка",listOf(PlanTask("Проверить папку","completed"),PlanTask("Прочитать конфигурацию","in_progress"))))
  val steps=listOf(Step("a","todo","{\"op\":\"init\"}","План","done",plan=plan),Step("b","read","{\"path\":\"app/build.gradle\"}","versionName \"0.1.3\"","done"))
  val line=Line("agent","Сверил версию в конфигурации.",steps=steps,thoughts=listOf(Thought("Проверю версию и файлы проекта.",0),Thought("В папке приложения есть файл сборки.",1),Thought("Сверяю номер версии.",2)))
  ui.runOnIdle{vm.active=vm.active.withReply(line)}
  checkHeader()
  ui.onNodeWithText("Прочитать конфигурацию").assertDoesNotExist()
  ui.onNodeWithContentDescription("Ход решения").performClick()
  ui.onNodeWithText("Прочитать конфигурацию").assertIsDisplayed()
  save("Progress")
  ui.runOnIdle{vm.pickedLine=line;vm.sheet=PocketSheet.Steps}
  val journal=hasScrollToIndexAction() and hasAnyDescendant(hasText("Рассуждения"))
  val thought=ui.onNode(hasText("В папке приложения есть файл сборки.") and hasAnyAncestor(journal))
  thought.assertIsDisplayed()
  check(ui.onNodeWithText("1  План").fetchSemanticsNode().boundsInRoot.bottom<=thought.fetchSemanticsNode().boundsInRoot.top)
  ui.onNode(journal).performScrollToNode(hasText("Результат"))
  ui.onNodeWithText("Результат").assertIsDisplayed()
  save("Journal",true)
 }
 @Test fun headerMeterTracksOnlyTheSelectedChatAndNeverShowsAnInFlightFailure(){
  val vm=Pocket(ui.activity)
  val row=Line("agent","Ответ",tokens=95000,note="ECONNRESET",usage=ContextUsage(12480,65536))
  val first=ThreadData(lines=listOf(row),running=true)
  val other=ThreadData(lines=listOf(Line("agent","Ещё один чат",usage=ContextUsage(700,32768))))
  vm.active=first;vm.chats=listOf(first,other)
  vm.runs[first.id]=LiveRun(first,1)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val meter=ui.onNodeWithContentDescription("Заполнение контекста")
  ui.onNodeWithText("ECONNRESET").assertDoesNotExist()
  meter.performClick()
  ui.onNodeWithText("12 480 из 65 536 токенов").assertIsDisplayed()
  ui.runOnIdle{vm.open(other)}
  ui.onNodeWithText("12 480 из 65 536 токенов").assertDoesNotExist()
  meter.performClick()
  ui.onNodeWithText("700 из 32 768 токенов").assertIsDisplayed()
  ui.runOnIdle{vm.runs.clear();vm.open(first)}
  ui.onNodeWithText("ECONNRESET").assertIsDisplayed()
  ui.onNodeWithText("Контекст 19%").assertDoesNotExist()
  meter.assertIsDisplayed()
  // Tap the outer inset that used to sit outside the clickable node.
  meter.performTouchInput{click(center.copy(x=2f))}
  ui.onNodeWithText("12 480 из 65 536 токенов").assertIsDisplayed()
 }
 @Test fun eventsShareOneCollapsibleChainAndOpenTheirOwnDetails(){
  val vm=Pocket(ui.activity)
  val row=Line("agent","Сверено.",took=24400,steps=listOf(
   Step("a","read","{\"path\":\"one.kt\"}","первый раздел\n".repeat(90),"done"),
   Step("b","write","{\"path\":\"two.kt\"}","Файл сохранён","done")),
   thoughts=listOf(Thought("Ищу исходник",0),Thought("Сейчас добавлю пример.",1,true),Thought("Обновляю пример",1),Thought("Проверяю итог",2)))
  vm.active=ThreadData(lines=listOf(row))
  vm.toggle("thinking",true)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val header=ui.onNodeWithContentDescription("Ход решения")
  header.assertTextContains("Работал 24 с")
  ui.onNodeWithText("Ищу исходник").assertDoesNotExist()
  save("ThoughtPill")
  header.performClick()
  ui.onNodeWithContentDescription("Открыть полный журнал").assertIsDisplayed()
  ui.onNodeWithText("Ищу исходник").assertDoesNotExist()
  ui.onAllNodesWithText("Thinking").assertCountEquals(3)
  ui.onAllNodesWithText("Thinking")[0].performClick()
  ui.onNodeWithText("Ищу исходник").assertIsDisplayed()
  ui.onNodeWithText("Обновляю пример").assertDoesNotExist()
  ui.onAllNodesWithText("Thinking")[1].performClick()
  ui.onAllNodesWithText("Thinking")[2].performClick()
  save("ThoughtCanvas")
  val order=listOf("Ищу исходник","Прочитал one.kt","Сейчас добавлю пример.","Обновляю пример","Создал two.kt","Проверяю итог")
  val positions=order.map{ui.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top}
  check(positions.zipWithNext().all{(a,b)->a<b})
  header.performClick()
  order.forEach{ui.onNodeWithText(it).assertDoesNotExist()}
  header.performClick()
  ui.onNodeWithText("Создал two.kt").performClick()
  ui.onNodeWithText("Файл сохранён").assertIsDisplayed()
  ui.onNodeWithContentDescription("Закрыть").performClick()
  ui.runOnIdle{vm.toggle("thinking",false)}
  ui.onNodeWithText("Ищу исходник").assertDoesNotExist()
  ui.onNodeWithText("Сейчас добавлю пример.").assertIsDisplayed()
  ui.onNodeWithText("Создал two.kt").assertIsDisplayed()
  header.performClick()
  ui.runOnIdle{
   vm.toggle("steps",true)
   vm.active=vm.active.copy(lines=listOf(row.copy(took=0)))
  }
  header.assertTextEquals("Журнал работы")
  ui.onNodeWithContentDescription("Открыть полный журнал").performClick()
  ui.runOnIdle{check(vm.sheet==PocketSheet.Steps&&vm.journalStep==-1)}
 }
 @Test fun chartAndSourceLinksSurviveTheFinalMessage(){
  val vm=Pocket(ui.activity)
  val source="```chart\n{\"type\":\"line\",\"title\":\"Минуты\",\"unit\":\"м\",\"labels\":[\"Пн\",\"Вт\"],\"values\":[3,7]}"
  val initial=Line("agent",source)
  vm.active=ThreadData(lines=listOf(initial),running=true)
  vm.runs[vm.active.id]=LiveRun(vm.active,1)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Строю график").assertIsDisplayed()
  ui.runOnIdle{
   vm.runs.clear()
   vm.active=vm.active.withReply(initial.copy(body="$source\n```\n[MIT Media Lab](https://media.mit.edu/about)"))
  }
  ui.onNodeWithText("7 м").assertIsDisplayed()
  ui.onNodeWithContentDescription("Развернуть график").performClick()
  ui.onNodeWithText("3 м").performClick()
  ui.onNode(hasContentDescription("Пн: 3 м") and hasAnyAncestor(isDialog())).assertIsDisplayed()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithContentDescription("Пн: 3 м").assertIsDisplayed()
  ui.onNodeWithText("MIT Media Lab").performTouchInput{click()}
  ui.onNodeWithText("https://media.mit.edu/about").assertIsDisplayed()
  ui.onNodeWithText("Скопировать адрес").performClick()
  val clipboard=ui.activity.getSystemService(android.content.ClipboardManager::class.java)
  check(clipboard.primaryClip?.getItemAt(0)?.text.toString()=="https://media.mit.edu/about")
 }
 @Test fun openingAttachmentIsDifferentFromRemovingItAndDoesNotLoseTheDraft(){
  val vm=Pocket(ui.activity)
  val csv=File(vm.home,"Замеры.csv").apply{writeText("Номер,Время\n2,17")}
  vm.updateDraft("Сверь время")
  vm.attachments=listOf(Attachment(csv.name))
  vm.setAccess(Approval.Full)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Полный доступ").assertDoesNotExist()
  ui.onNodeWithText(csv.name).performClick()
  ui.waitUntil(5000){ui.onAllNodesWithText("17",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()||
   ui.onAllNodesWithText("Не удалось открыть файл").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("17",useUnmergedTree=true).assertIsDisplayed()
  ui.onNodeWithText("К сообщению").performClick()
  ui.runOnIdle{check(vm.draft=="Сверь время"&&vm.attachments.single().name==csv.name)}
  ui.onNodeWithContentDescription("Убрать Замеры.csv").performClick()
  ui.runOnIdle{check(vm.attachments.isEmpty()&&csv.isFile)}
  ui.onNodeWithContentDescription("Добавить · полный доступ").performClick()
  ui.onNodeWithText("Доступ к командам").performClick()
  ui.onNodeWithText("Вручную").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Manual)}
 }

 @Test fun drawerMenuStaysOnItsRowAndLeavesDraftAlone(){
  val vm=Pocket(ui.activity)
  val target=ThreadData(title="Диктовка в Pocket",lines=listOf(Line("user","Проверь распознавание")))
  val other=ThreadData(title="Сравнение моделей",lines=listOf(Line("user","Сравни метрики")))
  vm.chats=listOf(other,target,ThreadData(title="Наброски интерфейса"),ThreadData(title="Новый проект",pinned=true))
  vm.active=other
  vm.updateDraft("Вернуться к графику")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Действия чата").performClick()
  ui.onNodeWithText("Найти в чате").assertIsDisplayed()
  ui.onNodeWithText("Новая ветка").assertIsDisplayed()
  save("ChatActions",true)
  ui.runOnIdle{vm.sheet=PocketSheet.None}
  ui.onNodeWithContentDescription("Меню").performClick()
  save("Drawer")
  ui.onNodeWithText(target.pretty).performTouchInput{longClick()}
  ui.onNodeWithText("Закрепить").assertIsDisplayed()
  ui.onNodeWithText("Рассуждения").assertDoesNotExist()
  save("HistoryActions",true)
  ui.onNodeWithText("Закрепить").performClick()
  ui.runOnIdle{
   check(vm.active==other&&vm.draft=="Вернуться к графику")
   check(vm.chats.single{it.id==target.id}.pinned)
  }
 }

 @Test fun regenerationAsksBeforeUsingDraftOrOpeningANewBranch(){
  val vm=Pocket(ui.activity)
  val model=Model("openai","test","GPT",thinking=listOf("low","medium","high"))
  vm.models=listOf(model)
  vm.accounts=setOf(model.source)
  vm.select(model,"medium")
  val ask=Line("user","Сравни три сборки по времени запуска. Покажи, что изменилось после оптимизации.")
  val reply=Line("agent","""На холодном старте третья сборка открывается за 1,2 секунды. Это вдвое быстрее первой.

```chart
{"type":"bar","title":"Время запуска","unit":"с","labels":["Первая","Вторая","Третья"],"series":[{"name":"Холодный","values":[2.4,1.8,1.2]},{"name":"Повторный","values":[1.1,0.8,0.6]}]}
```""",usage=ContextUsage(9630,65536))
  vm.active=ThreadData(title="Время запуска",lines=listOf(ask,reply),model=model.key)
  vm.chats=listOf(vm.active)
  vm.updateDraft("А сколько занимает загрузка модели?")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Развернуть график").assertIsDisplayed()
  save("ChartCard")
  ui.onNodeWithContentDescription("Развернуть график").performClick()
  ui.onNodeWithText("Повторный").performClick()
  save("Chart",true)
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithContentDescription("Создать ответ заново").performClick()
  ui.onNodeWithText("Повторить").assertIsDisplayed()
  ui.onNodeWithText("Вставить в черновик").assertIsDisplayed()
  save("Regenerate",true)
  ui.onNodeWithText("Отмена").performClick()
  ui.onNodeWithContentDescription("Создать ветку отсюда").performClick()
  ui.onNodeWithText("Начать новую ветку?").assertIsDisplayed()
  ui.onNodeWithText("Отмена").performClick()
  ui.runOnIdle{
   check(vm.draft=="А сколько занимает загрузка модели?"&&vm.chats.single()==vm.active)
   check(vm.pendingFork==null&&vm.runs.isEmpty())
  }
 }

 @Test fun pinnedProjectsOpenWithSharedSourcesAndSeparateChats(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  vm.saveProject("Лабораторные работы","book","purple")
  vm.saveProject("Клиент для Android","code","blue")
  vm.saveProject("Путеводитель по Уралу","globe","green")
  val atlas=vm.projects.first()
  vm.toggleProjectPin(atlas.id)
  vm.toggleProjectPin(vm.projects.last().id)
  vm.chats=listOf(
   "Маршрут на выходные" to "Успеем вернуться до заката?",
   "Верхняя Пышма" to "Добавь в маршрут музей техники",
   "Озёра к северу от города" to "Где лучше остановиться на ночлег?",
   "Список снаряжения" to "Составь короткий список для похода с ночёвкой"
  ).mapIndexed{i,(title,preview)->ThreadData(title=title,lines=listOf(Line("user",preview)),projectId=atlas.id,time=atlas.created-i)}
  vm.projectPage=null
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  save("Projects")
  ui.onNodeWithContentDescription("Меню").performClick()
  val pinned=ui.onNode(hasTextExactly(atlas.name) and hasClickAction())
  pinned.assertIsDisplayed()
  save("ProjectDrawer")
  pinned.performClick()
  ui.onNodeWithText("Маршрут на выходные").assertIsDisplayed()
  save("Project")
  ui.onNodeWithContentDescription("Действия проекта").performClick()
  save("ProjectMenu",true)
  ui.onNodeWithText("Редактировать инструкции").performClick()
  ui.onNodeWithText("Что учитывать в этом проекте?").performTextInput("Для каждого маршрута укажи время в пути и последнюю электричку обратно.")
  save("ProjectInstructions",true)
  ui.onNodeWithText("Сохранить").performClick()
  ui.onNodeWithText("Источники").performClick()
  ui.waitUntil(10000){ui.onAllNodesWithText("Добавить").fetchSemanticsNodes().isNotEmpty()}
  save("Sources")
  ui.onNodeWithText("Чаты").performClick()
  ui.onNodeWithText("Верхняя Пышма").assertIsDisplayed()
 }
 @Test fun nanoGptFilterIsSeparateFromOtherProviders(){
  val vm=Pocket(ui.activity)
  vm.models=catalog(ui.activity)
  vm.tab=Tabs.Providers
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Поиск по названию или модели").performTextInput("Nano-GPT")
  ui.onNodeWithText("NanoGPT").performClick()
  ui.onNodeWithText("Получить ключ").assertExists()
  ui.onNodeWithText("Только Pro").performClick()
  ui.onNodeWithText("Только Pro").assertIsSelected()
  ui.onNodeWithText("Сохранить и выбрать модель").assertIsNotEnabled()
  save("NanoGPT",true)
  ui.onNodeWithText("Введите ключ API").performTextInput("sample")
  ui.runOnIdle{vm.prefsFor(vendor("chutes"))}
  ui.onNodeWithText("Только Pro").assertDoesNotExist()
  ui.onNodeWithText("Введите ключ API").assertExists()
  ui.onNodeWithText("Сохранить и выбрать модель").assertIsNotEnabled()
  ui.runOnIdle{
   vm.accounts=setOf("nanogpt","chutes")
   vm.pickModels("nanogpt")
  }
  ui.onNodeWithText("GLM 5.3").assertIsDisplayed().performClick()
  ui.onNodeWithText("Готово").performClick()
  ui.runOnIdle{check(vm.current?.runtimeKey=="nanogpt/z-ai/glm-5.3")}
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
  ui.runOnIdle{vm.appearance.update{copy(theme=ThemeMode.LIGHT)}}
  save("ProvidersLight")
  ui.runOnIdle{vm.appearance.update{copy(theme=ThemeMode.OLED)}}
  ui.runOnIdle{vm.accounts=emptySet()}
  ui.onNodeWithText("OpenCode").performClick()
  ui.onNodeWithText("Кредиты").performClick()
  ui.onNodeWithText("OpenCode Zen").assertExists()
  ui.onNodeWithText("Go").performClick()
  ui.waitForIdle()
  save("Connection",true)
  check(vm.picked.name=="OpenCode Go"&&vm.sheet==PocketSheet.Connection)
  ui.runOnIdle {vm.sheet=PocketSheet.None;vm.tab=Tabs.Chat}
  ui.onNodeWithText("Мои проекты").performClick()
  ui.onNodeWithText("Новый проект").performClick()
  ui.onNodeWithText("Название проекта").performTextInput("Атлас")
  ui.onNodeWithText("Создать проект").performClick()
  ui.onNodeWithText("Атлас").assertIsDisplayed()
  ui.onNodeWithText("Новый чат").performClick()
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
  ui.onNodeWithContentDescription("Настройки").performClick().assertIsSelected()
  ui.onNodeWithText("Оформление").assertIsDisplayed()
  save("Settings")
  ui.onNodeWithText("Доступ к командам").performClick()
  ui.onNodeWithText("Авто").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Automatic)}
  ui.onNodeWithText("Полный").performClick()
  ui.onNodeWithText("Отмена").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Automatic)}
  ui.onNodeWithText("Полный").performClick()
  ui.onNodeWithText("Разрешить").performClick()
  ui.runOnIdle{check(vm.approval==Approval.Full);vm.toggle("editing",false);check(vm.approval==Approval.Manual);vm.sheet=PocketSheet.None}
  ui.onNodeWithText("Рассуждения").performScrollTo().performClick()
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
  save("Agent")
  ui.onNodeWithText("Магические слова").performClick()
  ui.onNodeWithText("workflowz",substring=true).assertExists()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithContentDescription("Настройки").assertIsSelected()
  ui.onNodeWithText("Оформление").performClick()
  ui.onNodeWithText("Светлая").performClick()
  ui.onNodeWithText("Акцент").assertIsDisplayed()
  save("Appearance")
  ui.onNodeWithText("OLED").performClick()
  ui.runOnIdle{vm.panel=PocketPanel.None;vm.newChat();vm.accounts=setOf(vm.picked.id)
   val candidate=vm.models.first{it.source==vm.picked.id&&"high" in it.thinking}
   vm.chosen=candidate.key;vm.effort="high";vm.pickModels()}
  ui.onNodeWithText("Готово").assertIsDisplayed()
  save("Picker",true)
  ui.onNodeWithText("Готово").performClick()
  ui.waitForIdle()
  check(vm.current?.source==vm.picked.id)
  val run=LiveRun(vm.active,1)
  val request=json("id" to "test","method" to "select","title" to "Allow tool: write\nPath: hello.txt\nContent:\nHello world","approval" to true,"options" to org.json.JSONArray(listOf("Approve","Approve write for this session","Deny")))
  ui.runOnIdle{run.receive(request);vm.runs[run.id]=run}
  ui.onNodeWithText("Отклонить").assertIsDisplayed()
  ui.onNodeWithText("Показать полностью").assertDoesNotExist()
  save("Approval",true)
  val command="Allow tool: bash\n"+"echo проверка\n".repeat(75)+"echo конец"
  ui.runOnIdle{
   run.advance()
   run.receive(org.json.JSONObject(request.toString()).put("id","long").put("title",command))
  }
  ui.onNodeWithText("Отклонить").assertIsDisplayed()
  ui.onNodeWithText("Показать полностью").assertIsDisplayed().performClick()
  ui.onNodeWithText("Свернуть").assertIsDisplayed().performClick()
  ui.onNodeWithText("Отклонить").assertIsDisplayed()
  ui.runOnIdle{vm.runs.clear()}
  ui.onNodeWithContentDescription("Меню").performClick()
  ui.onNode(hasTextExactly("Атлас") and hasClickAction()).assertDoesNotExist()
  ui.onNodeWithText("Здесь появятся ваши чаты").assertIsDisplayed()
 }
 @Test fun dictationAndFilesStayAvailableWithAnUnsentMessage(){
  val vm=Pocket(ui.activity)
  vm.updateDraft("Уточни")
  val photo=Attachment("фото.jpg",true)
  vm.attachments=listOf(photo)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val mic=ui.onNodeWithContentDescription("Диктовать")
  val send=ui.onNodeWithContentDescription("Отправить")
  check(mic.getUnclippedBoundsInRoot().right<=send.getUnclippedBoundsInRoot().left)
  mic.assertIsDisplayed().performClick()
  val download=ui.activity.getString(R.string.voice_size,TinyAsr.downloadMb)
  ui.waitUntil(10000){ui.onAllNodesWithText(download).fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("TinyASR RU-IT").assertIsDisplayed()
  ui.onNodeWithText("Диктовать через Android").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Русский").performClick().assertIsSelected()
  ui.onNodeWithText(download).assertIsDisplayed()
  save("Voice",true)
  ui.onNodeWithContentDescription("Закрыть").performClick()
  ui.runOnIdle{
   check(!TinyAsr(vm.ctx).installed())
   check(vm.draft=="Уточни"&&vm.attachments==listOf(photo)&&!vm.busy)
  }
  ui.onNodeWithContentDescription("Добавить").performClick()
  val first=ui.onNodeWithText("Фото").assertIsDisplayed().getUnclippedBoundsInRoot()
  val second=ui.onNodeWithText("Файлы").assertIsDisplayed().getUnclippedBoundsInRoot()
  check(first.bottom<=second.top)
  ui.onNodeWithText("Провайдеры").assertDoesNotExist()
  ui.onNodeWithText("Поиск в интернете").assertDoesNotExist()
  save("Attachments")
  ui.onNodeWithText("Из проекта").assertDoesNotExist()
  ui.onNodeWithText("Камера").assertIsDisplayed()
  ui.onNodeWithText("Быстрые действия").assertIsDisplayed()
  ui.onNodeWithText("Доступ к командам").performClick()
  ui.onNodeWithText("Изменения и команды").assertIsDisplayed()
  save("Permissions",true)
  ui.onNodeWithContentDescription("Закрыть").performClick()
  mic.assertIsDisplayed()
  send.assertIsDisplayed()
 }

 @Test @Config(qualifiers="ru-rRU-w320dp-h568dp-320dpi")
 fun compactComposerKeepsSeparateModelAndReasoningControls(){
  val vm=Pocket(ui.activity)
  val m=Model("openai","test","Тестовая модель с очень длинным названием",thinking=listOf("low","high"))
  vm.accounts=setOf(m.source)
  vm.models=listOf(m)
  vm.select(m,"high")
  vm.appearance.update{copy(scale=maxScale,motion=Motion.OFF)}
  vm.updateDraft("Текст черновика")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val actions=listOf("Добавить","Выбрать модель","Изменить уровень рассуждения","Диктовать","Отправить")
  val bounds=actions.map{ui.onNodeWithContentDescription(it).assertIsDisplayed().getUnclippedBoundsInRoot()}
  for((a,b) in bounds.zipWithNext())check(a.right<=b.left){"Кнопки пересекаются $a $b"}
  ui.onNodeWithContentDescription("Выбрать модель").performClick()
  ui.onNodeWithText("Готово").performScrollTo().assertIsDisplayed().performClick()
  check(vm.effort=="high"&&vm.draft=="Текст черновика")
  ui.onNodeWithContentDescription("Изменить уровень рассуждения").performClick()
  ui.onNodeWithContentDescription("Уровень рассуждения").assertIsDisplayed()
 }
 private fun setupComposer():Pocket{
  val vm=Pocket(ui.activity)
  val model=Model("openai","test","6.3 Astra",thinking=listOf("medium","high","max"))
  vm.accounts=setOf(model.source)
  vm.models=listOf(model)
  vm.select(model,"high")
  vm.appearance.update{copy(theme=ThemeMode.OLED,motion=Motion.OFF)}
  return vm
 }

 @Test fun longPromptExpandsWithoutMovingFilesOrLosingText(){
  val vm=setupComposer()
  val file=File(vm.home,"Проект.png")
  val bitmap=Bitmap.createBitmap(900,600,Bitmap.Config.ARGB_8888)
  val canvas=Canvas(bitmap)
  val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
  canvas.drawColor(0xff162643.toInt())
  paint.color=0xff80aeff.toInt()
  canvas.drawCircle(250f,275f,150f,paint)
  paint.color=0xffbfdbff.toInt()
  canvas.drawRect(420f,130f,714f,424f,paint)
  file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
  val files=listOf(Attachment(file.name,true),Attachment("План.md"))
  vm.attachments=files
  val text="Собери мобильный интерфейс для проекта.\n\n"+
   "Сохрани цвета и пропорции из макета. На маленьких экранах оставь больше места для текста.\n\n"+
   "Добавь лёгкую анимацию и проверь, что клавиатура ничего не перекрывает."
  vm.updateDraft(text)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.waitUntil(10000){ui.onAllNodesWithContentDescription(file.name).fetchSemanticsNodes().isNotEmpty()}
  val editor=ui.onNode(hasSetTextAction())
  val before=editor.fetchSemanticsNode().boundsInRoot
  val expand=ui.onNodeWithContentDescription("Развернуть поле ввода")
  val send=ui.onNodeWithContentDescription("Отправить")
  val y=send.getUnclippedBoundsInRoot().top
  save("LongDraft")
  expand.assertIsDisplayed().performClick()
  check(editor.fetchSemanticsNode().boundsInRoot.height>before.height)
  check(send.getUnclippedBoundsInRoot().top>=y)
  ui.runOnIdle{check(vm.draftExpanded)}
  ui.onNodeWithContentDescription("Действия чата").assertDoesNotExist()
  ui.onNodeWithContentDescription("Настройки").assertDoesNotExist()
  save("Expanded")
  ui.onNodeWithContentDescription("Свернуть поле ввода").performClick()
  ui.runOnIdle{check(vm.draft==text&&vm.attachments==files)}
  editor.performTextReplacement("Короткий текст")
  expand.assertDoesNotExist()
  ui.onNodeWithContentDescription("Убрать "+file.name).performClick()
  ui.runOnIdle{check(vm.draft=="Короткий текст"&&vm.attachments==files.drop(1))}
 }

 @Test @Config(qualifiers="ru-rRU-w320dp-h568dp-320dpi")
 fun meterShowsQuietAndLoudSamplesEvenWithEffectsOff(){
  val vm=setupComposer()
  vm.appearance.update{copy(theme=ThemeMode.SAVER)}
  val wave=VoiceWave()
  ui.setContent{
   PocketTheme(vm.appearance){
    androidx.compose.material3.Surface(color=Ground){
     Waveform(wave,Modifier.size(120.dp,36.dp).semantics{contentDescription="Громкость"})
    }
   }
  }
  ui.runOnIdle{listOf(0f,.3f,1f).forEach(wave::append)}
  val bounds=ui.onNodeWithContentDescription("Громкость").fetchSemanticsNode().boundsInWindow
  ui.runOnIdle{
   val view=ui.activity.window.decorView
   val frame=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
   view.draw(Canvas(frame))
   // At 320 dpi the 6 dp grid is 12 px. The newest sample is on the right.
   fun litPixels(age:Int):Int{
    val x=bounds.right.toInt()-6-12*age
    return (bounds.top.toInt() until bounds.bottom.toInt()).count{y->
     android.graphics.Color.red(frame.getPixel(x,y))>60
    }
   }
   check(litPixels(2) in 3..7)
   check(litPixels(1) in 18..30)
   check(litPixels(0)>=65)
   frame.recycle()
  }
 }

 private class TestMic(private val seconds:Int=1):AudioInput{
  val end=kotlinx.coroutines.CompletableDeferred<Unit>()
  lateinit var pcm:ShortArray
  override fun finish(){end.complete(Unit)}
  override suspend fun record(feed:SpeechFeed,onLevel:(VoiceMeter)->Unit):Int{
   pcm=feed.samples
   shortArrayOf(21,37,-12).copyInto(pcm)
   feed.preview("ещё один")
   listOf(.1f,.2f,.37f,.8f,.55f,.26f,.18f,.33f,.23f,.69f,.57f,.4f,.12f,.1f,.33f,.55f,.18f).forEach{
    onLevel(VoiceMeter(seconds,it))
   }
   end.await()
   return 3
  }
 }
 @Test @Config(qualifiers="ru-rRU-w320dp-h568dp-320dpi")
 fun compactVoiceKeepsCancelLeftAndStopAndSendRightThroughFinalDecode(){
  val vm=setupComposer()
  vm.appearance.update{copy(scale=maxScale,theme=ThemeMode.SAVER)}
  val result=kotlinx.coroutines.CompletableDeferred<String>()
  val voice=Dictation(vm,vm.scope,{TestMic(83)}){result.await()}
  ui.setContent{
   PocketTheme(vm.appearance){
    ChatLayout(vm){ComposerBody(vm,voice,voice::start,compact=true,project=true)}
   }
  }
  ui.onNodeWithContentDescription("Диктовать").performClick()
  val cancel=ui.onNodeWithContentDescription("Отменить запись")
  val stop=ui.onNodeWithContentDescription("Вставить в черновик")
  val send=ui.onNodeWithContentDescription("Отправить")
  for(button in listOf(cancel,stop,send))button.assertIsDisplayed().assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
  val wave=ui.onNodeWithContentDescription("Идёт запись",substring=true)
  val timer=ui.onNodeWithText("1:23")
  val row=listOf(cancel,wave,timer,stop,send).map{it.assertIsDisplayed().getUnclippedBoundsInRoot()}
  for((a,b) in row.zipWithNext())check(a.right<=b.left)
  check(row[1].right-row[1].left>=72.dp)
  ui.onNodeWithText("ещё один").assertIsDisplayed()
  stop.performClick()
  ui.onNodeWithText(ui.activity.getString(R.string.voice_processing)).assertIsDisplayed()
  stop.assertDoesNotExist()
  send.assertDoesNotExist()
  check(cancel.getUnclippedBoundsInRoot()==row.first())
  cancel.performClick()
  ui.runOnIdle{
   result.complete("не вставлять")
   check(vm.draft.isEmpty()&&!voice.active)
  }
 }

 @Test fun voiceButtonsAppendCancelAndSendWithoutReplacingAttachments(){
  val vm=setupComposer()
  val file=Attachment("Текст.txt")
  vm.attachments=listOf(file)
  vm.updateDraft("Уточни")
  val recordings=mutableListOf<TestMic>()
  val voice=Dictation(vm,vm.scope,{TestMic().also{recordings.add(it)}}){" ещё один момент "}
  ui.setContent{
   PocketTheme(vm.appearance){
    androidx.compose.material3.Surface(color=Ground){
     ChatLayout(vm){
      androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.weight(1f))
      ComposerBody(vm,voice,voice::start)
     }
    }
   }
  }
  val mic=ui.onNodeWithContentDescription("Диктовать")
  mic.performClick()
  ui.onNodeWithText("Начать запись").assertDoesNotExist()
  ui.onNodeWithContentDescription("Отменить запись").assertIsDisplayed()
  ui.onNodeWithText("Уточни ещё один",substring=true).assertIsDisplayed()
  ui.runOnIdle{check(vm.draft=="Уточни"&&voice.partial=="ещё один")}
  save("Recording")
  ui.onNodeWithContentDescription("Отменить запись").performClick()
  ui.runOnIdle{check(vm.draft=="Уточни"&&recordings.single().end.isCompleted)}
  mic.performClick()
  ui.onNodeWithContentDescription("Вставить в черновик").performClick()
  ui.runOnIdle{
   check(vm.draft=="Уточни ещё один момент"&&!voice.active&&!vm.busy)
   check(vm.attachments==listOf(file)&&recordings.last().pcm.all{it.toInt()==0})
   vm.accounts=emptySet()
  }
  mic.performClick()
  ui.onNodeWithContentDescription("Отправить").performTouchInput{click()}
  ui.runOnIdle{
   // Normal send path opens provider setup when disconnected and preserves the exact request.
   check(vm.tab==Tabs.Providers&&vm.draft=="Уточни ещё один момент ещё один момент")
   check(vm.attachments==listOf(file))
  }
 }

 @Test fun cancelDuringDecodeAndLateAcknowledgementCannotClobberDraft(){
  val vm=setupComposer()
  val gate=kotlinx.coroutines.CompletableDeferred<String>()
  val voice=Dictation(vm,vm.scope,{TestMic()}){gate.await()}
  ui.runOnIdle{
   vm.updateDraft("Сохрани")
   voice.start();voice.finish(Delivery.Steer)
   check(voice.phase==VoicePhase.Decoding)
   voice.cancel()
   gate.complete("не отправлять")
   check(!voice.active&&vm.draft=="Сохрани")
   val run=LiveRun(vm.active,1,vm.current)
   vm.runs[run.id]=run
   val input=Input(vm.draft,emptyList(),Delivery.Queue)
   run.submitting=input
   vm.updateDraft("Новый черновик")
   vm.accepted(run,input)
   check(vm.draft=="Новый черновик"&&run.waiting.size==1)
   vm.recoverWaiting(run)
   check(vm.draft=="Сохрани\n\nНовый черновик")
  }
 }

 @Test fun pressDragAndReleaseUsesActualGestureAndCancelsAtOrigin(){
  val vm=setupComposer()
  val run=LiveRun(vm.active,1,vm.current)
  val sent=mutableListOf<Delivery>()
  ui.setContent{
   PocketTheme(vm.appearance){
    androidx.compose.material3.Surface(color=Ground){
     ChatLayout(vm){
      androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.weight(1f))
      androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.End)){
       SendButton(run){sent+=it}
      }
     }
    }
   }
  }
  val send=ui.onNodeWithContentDescription("Отправить")
  send.performTouchInput{click()}
  check(sent==listOf(Delivery.Steer))
  fun hold(){
   send.performTouchInput{down(center)}
   ui.mainClock.advanceTimeBy(400)
   ui.onNodeWithText("В очередь").assertIsDisplayed()
  }
  hold()
  send.performTouchInput{up()}
  ui.onNodeWithText("В очередь").assertDoesNotExist()
  check(sent.size==1)
  hold()
  send.performTouchInput{moveBy(androidx.compose.ui.geometry.Offset(0f,-height*2.33f))}
  save("Steering")
  send.performTouchInput{up()}
  ui.onNodeWithText("В очередь").assertDoesNotExist()
  check(sent==listOf(Delivery.Steer,Delivery.Queue))
 }
}
