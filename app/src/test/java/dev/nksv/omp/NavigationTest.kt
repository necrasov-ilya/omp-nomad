package dev.nksv.omp

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

class NavigationLogicTest {
 @Test fun projectChatsStayOutOfHistoryEvenWhenPinnedOrMatchedByMessage()=runBlocking{
  val shared=ThreadData(title="План",projectId="a",pinned=true,lines=listOf(Line("user","Секретная отметка")))
  val notes=ThreadData(title="Дневник",lines=listOf(Line("user","Старая отметка"),
   Line("agent","шум".repeat(3000)+"Новая\nотметка"+"текст".repeat(3000))))
  val chats=listOf(shared,notes)
  check(historyMatches(chats," План ").isEmpty())
  check(historyMatches(chats,"Секретная").isEmpty())
  val hit=historyMatches(chats,"Отметка").single()
  check(hit.chat==notes&&"Новая отметка" in hit.excerpt.orEmpty()&&hit.excerpt.orEmpty().length<150)
  check(historyMatches(chats,"  ").map{it.chat}==listOf(notes))
  check(historyMatches(chats,"офис").isEmpty())
 }

 @Test fun popupsFollowTheirAnchorInsideTheWindow(){
  val bounds=IntSize(320,544)
  val card=IntSize(240,260)
  val pos=ActionPosition(false,8)
  check(ActionPosition(false,8,0).calculatePosition(IntRect(16,445,64,493),bounds,LayoutDirection.Ltr,card)==IntOffset(16,185))
  check(pos.calculatePosition(IntRect(16,445,284,493),bounds,LayoutDirection.Ltr,card)==IntOffset(16,177))
  check(pos.calculatePosition(IntRect(16,10,284,58),bounds,LayoutDirection.Ltr,card)==IntOffset(16,66))
  check(pos.calculatePosition(IntRect(16,10,284,58),bounds,LayoutDirection.Rtl,card)==IntOffset(44,66))
  check(ActionPosition(true,8).calculatePosition(IntRect(280,5,320,53),bounds,LayoutDirection.Ltr,card)==IntOffset(72,61))
 }

 @Test fun settingsSearchIgnoresOrderSpacingAndYo(){
  check(settingMatches("Оформление фон акцент тёмная"," Темная   ФОН "))
  check(!settingMatches("Оформление фон акцент тёмная","темная речь"))
 }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w320dp-h568dp-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NavigationTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun fastTabReversalsKeepTheDraftAndTheProviderFilter(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.FULL)}
  vm.updateDraft("Мой черновик")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Мой черновик").assertIsDisplayed()
  ui.runOnIdle{vm.tab=Tabs.Providers}
  ui.onNode(hasSetTextAction()).performTextInput("Nano")
  ui.mainClock.autoAdvance=false
  try{
   for(tab in listOf(Tabs.Projects,Tabs.Settings,Tabs.Chat,Tabs.Providers,Tabs.Chat)){
    ui.runOnIdle{vm.tab=tab}
    ui.mainClock.advanceTimeBy(64)
   }
   ui.mainClock.advanceTimeBy(440)
  }finally{ui.mainClock.autoAdvance=true}
  ui.onNodeWithText("Мой черновик").assertIsDisplayed()
  ui.onNodeWithContentDescription("Чат").assertIsSelected()
  ui.runOnIdle{vm.tab=Tabs.Providers}
  ui.onNode(hasSetTextAction()).assertTextContains("Nano")
 }

 @Test fun closeButtonLetsTheSheetFinishItsExit(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.FULL)}
  vm.sheet=PocketSheet.Language
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val close=ui.onNodeWithContentDescription("Закрыть")
  close.assertIsDisplayed()
  ui.mainClock.autoAdvance=false
  try{
   close.performClick()
   ui.mainClock.advanceTimeByFrame()
   ui.runOnIdle{check(vm.sheet==PocketSheet.Language)}
   ui.mainClock.advanceTimeBy(1000)
  }finally{ui.mainClock.autoAdvance=true}
  ui.runOnIdle{check(vm.sheet==PocketSheet.None)}
 }

 @Test fun iconOnlyDockKeepsAccessibleTargetsAndChatSwitchesOnTap(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(scale=maxScale,font=Lettering.MONO,motion=Motion.OFF)}
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  destinations.forEach{dest->
   val title=ui.activity.getString(dest.title)
   val tab=ui.onNodeWithContentDescription(title).assertIsDisplayed().assertHasClickAction()
   val box=tab.getUnclippedBoundsInRoot()
   check(box.bottom-box.top>=48.dp&&box.right-box.left>=48.dp)
   ui.onNode(hasText(title) and hasAnyAncestor(hasContentDescription(title)),useUnmergedTree=true)
    .assertDoesNotExist()
  }
  val chat=ui.onNodeWithContentDescription("Чат")
  chat.performClick()
  ui.onNodeWithText("Недавние чаты").assertIsDisplayed()
  chat.performClick()
  ui.onNodeWithText("Недавние чаты").assertDoesNotExist()
  ui.onNodeWithContentDescription("Настройки").performClick().assertIsSelected()
  ui.onNodeWithContentDescription("Поиск в настройках").performClick()
  ui.onNode(hasSetTextAction()).performTextInput("микрофон tinyasr")
  ui.onNodeWithText("Голосовой ввод").assertIsDisplayed()
 }

 @Config(qualifiers="ru-rRU-w600dp-h800dp-320dpi")
 @Test fun drawerSectionsStayInOneColumnOnWideScreens(){
  val vm=Pocket(ui.activity)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Меню").performClick()
  val rows=destinations.map{dest->
   val row=ui.onNodeWithText(ui.activity.getString(dest.title)).assertIsDisplayed().assertHasClickAction()
   if(dest.tab==vm.tab)row.assertIsSelected()
   row.getUnclippedBoundsInRoot()
  }
  check(rows.size==4)
  for((above,below) in rows.zipWithNext()){
   check(above.left==below.left&&above.right==below.right&&above.bottom<=below.top)
  }
  ui.onNodeWithText("Проекты").performClick()
  ui.onNodeWithContentDescription("Проекты").assertIsSelected()
 }

 @Config(qualifiers="ru-rRU-w640dp-h320dp-land-320dpi")
 @Test fun lastDrawerSectionIsReachableAboveNewChatInLandscape(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(scale=maxScale,motion=Motion.OFF)}
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Меню").performClick()
  val settings=ui.onNodeWithText("Настройки").performScrollTo().assertIsDisplayed()
  val newChat=ui.onNodeWithText("Новый чат").assertIsDisplayed()
  check(settings.getUnclippedBoundsInRoot().bottom<=newChat.getUnclippedBoundsInRoot().top)
  settings.performClick()
  ui.onNodeWithContentDescription("Настройки").assertIsSelected()
 }

 @Test fun drawerCreatesAnIndependentChatOutsideTheActiveProject(){
  val vm=Pocket(ui.activity)
  vm.active=ThreadData(projectId=uuid())
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Новый чат").performClick()
  ui.runOnIdle{check(vm.active.projectId!=null)}
  ui.onNodeWithContentDescription("Меню").performClick()
  ui.onNodeWithText("Новый чат").performClick()
  ui.runOnIdle{check(vm.active.projectId==null)}
 }

 @Test @Config(qualifiers="ru-rRU-w392dp-h860dp-port-320dpi")
 fun projectChatsAreReachableOnlyInsideTheirProject(){
  val vm=Pocket(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  vm.saveProject("работа")
  vm.toggleProjectPin(vm.projects.single().id)
  val project=vm.projects.single()
  vm.projectPage=null
  vm.tab=Tabs.Chat
  vm.chats=List(4){ThreadData(title="Внутри $it",projectId=project.id,pinned=it==0)}+
   ThreadData(title="Общий чат")
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  val dock=ui.onNodeWithContentDescription("Чат")
  dock.performClick()
  ui.onNodeWithText("Недавние чаты").assertIsDisplayed()
  ui.onNodeWithText("Общий чат").assertIsDisplayed()
  ui.onNodeWithText("Внутри 0").assertDoesNotExist()
  dock.performClick()
  ui.onNodeWithContentDescription("Меню").performClick()
  ui.onNodeWithText("Общий чат").assertIsDisplayed()
  ui.onNodeWithText("Внутри 0").assertDoesNotExist()
  ui.onNodeWithText(project.name).assertIsDisplayed().performClick()
  ui.onNodeWithText("Внутри 0").assertIsDisplayed()
  ui.onNodeWithText("Внутри 3").assertIsDisplayed()
  ui.onNodeWithText("Общий чат").assertDoesNotExist()
 }

 @Test fun historyShowsMatchAndOpensItsActions(){
  val vm=Pocket(ui.activity)
  val target=ThreadData(title="Образцы",lines=listOf(Line("user","Проверить слюду")))
  vm.chats=listOf(ThreadData(title="Другой чат"),target)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithContentDescription("Меню").performClick()
  ui.onNodeWithText("Найти чат").assertIsDisplayed().performClick()
  ui.onNodeWithText("Чат или сообщение").performTextInput("СЛЮДУ")
  ui.waitUntil(5000){ui.onAllNodesWithText("Образцы").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("Другой чат").assertDoesNotExist()
  ui.onNodeWithText("Проверить слюду").assertIsDisplayed()
  ui.onNodeWithText("Образцы").performTouchInput{longClick()}
  ui.runOnIdle{check(vm.active.id!=target.id)}
  ui.onNodeWithText("Переименовать").assertIsDisplayed().performClick()
  ui.onNodeWithText("Название чата").assertIsDisplayed()
 }

 @Config(qualifiers="ru-rRU-w640dp-h320dp-land-320dpi")
 @Test fun landscapeSearchKeepsResultsAndDraftAccessible(){
  val vm=Pocket(ui.activity)
  vm.active=ThreadData(lines=listOf(Line("user","План на завтра")))
  vm.updateDraft("Уточни")
  vm.attachments=listOf(Attachment("text.md"))
  vm.filtering=true
  vm.filter="План"
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("План на завтра").assertIsDisplayed()
  ui.onNodeWithText("Готово").performClick()
  ui.onNodeWithText("Уточни").assertIsDisplayed()
  ui.onNodeWithContentDescription("Отправить").assertIsDisplayed()
  ui.runOnIdle{check(vm.attachments.single().name=="text.md")}
 }

 @Config(qualifiers="ru-rRU-w640dp-h320dp-land-320dpi")
 @Test fun firstProjectIsReachableInLandscapeAndDuplicateIsExplained(){
  val vm=Pocket(ui.activity)
  vm.tab=Tabs.Projects
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Новый проект").performScrollTo().assertIsDisplayed().performClick()
  ui.onNodeWithText("Название проекта").performTextInput("Карта")
  ui.onNodeWithText("Создать проект").performScrollTo().performClick()
  ui.onNodeWithContentDescription("Проекты").performClick()
  ui.onNodeWithContentDescription("Новый проект").performClick()
  ui.onNodeWithText("Название проекта").performTextInput(" карта ")
  ui.onNodeWithText("Проект с таким названием уже есть").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Создать проект").assertIsNotEnabled()
 }
}
