package dev.nksv.omp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ProjectInstructionsTest{
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun globalSettingsUseOnlySharedNotesAndChatKeepsItsOwnScope(){
  val vm=Pocket(ui.activity)
  vm.features.saveBook(GlobalBook,AgentBook(notes=listOf("Общая заметка")))
  vm.features.saveBook(vm.active.workspaceId,AgentBook(notes=listOf("Личная заметка")))
  var chat by mutableStateOf(false)
  ui.setContent{PocketTheme(vm.appearance){if(chat)AgentShortcuts(vm) else AgentSettings(vm)}}
  ui.onNodeWithText("Заметки и правила").performClick()
  ui.onNodeWithText("Этот чат").assertDoesNotExist()
  ui.onNodeWithText("Личная заметка").assertDoesNotExist()
  ui.onNodeWithText("Общая заметка").assertIsDisplayed()
  ui.runOnIdle{chat=true}
  ui.onNodeWithText("Заметки").performClick()
  ui.onNodeWithText("Этот чат").assertIsSelected()
  ui.onNodeWithText("Личная заметка").assertIsDisplayed()
  ui.onNodeWithText("Везде").performClick()
  ui.onNodeWithText("Общая заметка").assertIsDisplayed()
 }

 @Test fun instructionsFollowTheSelectedProjectAndReachOnlyItsAgentSessions(){
  val vm=Pocket(ui.activity)
  val active=vm.active
  vm.saveProject("Атлас")
  val p=vm.projects.single()
  val local=AgentBook(notes=listOf("Локальная заметка"),useNotes=false)
  vm.features.saveBook(p.id,local)
  vm.features.saveBook(GlobalBook,AgentBook(rules="Общие правила"))
  var open by mutableStateOf(true)
  ui.setContent{PocketTheme(vm.appearance){if(open)ProjectInstructions(vm,p){open=false}}}
  val rule="Отвечай с примерами \"кода\".\n--auto-approve\n@/work/import.md\n\$(echo hello)"
  ui.onNode(hasSetTextAction()).performTextReplacement(rule)
  ui.onNodeWithText("Сохранить").performClick()
  ui.runOnIdle{check(!open&&vm.active.id==active.id)}
  val saved=AgentFeatures(ui.activity)
  check(saved.book(p.id)==local.copy(rules=rule))
  val chat=ThreadData(projectId=p.id)
  val branch=chat.copy(id=uuid(),parentId=chat.id)
  for(t in listOf(chat,branch,active,ThreadData(projectId=uuid()))){
   val options=saved.optionsFor(t.workspaceId,false,t.projectId?.let{vm.engine.folder(it)})(vm.ctx.cacheDir)
   check(options.args.dropLast(1)==listOf("--config","/home/pocket/pocket-features.yml","--append-system-prompt"))
   val prompt=options.args.last()
   check("Общие правила" in prompt&&"Локальная заметка" !in prompt)
   check((rule in prompt)==(t.projectId==p.id))
  }
  ui.runOnIdle{open=true}
  ui.onNode(hasSetTextAction()).performTextReplacement("Второй вариант")
  ui.onNodeWithText("Применять инструкции").performClick()
  ui.onNodeWithText("Сохранить").performClick()
  ui.runOnIdle{
   check(!open&&saved.book(p.id)==local.copy(rules="Второй вариант",useRules=false))
   check(saved.optionsFor(p.id,true)(vm.ctx.cacheDir).args.none{"Второй вариант" in it})
   open=true
  }
  ui.onNodeWithContentDescription("Очистить").performClick()
  ui.onNodeWithText("Удалить инструкции").performClick()
  ui.onNodeWithText("Удалить").performClick()
  ui.runOnIdle{check(!open&&saved.book(p.id)==local)}
  vm.removeProject(p)
  check(saved.book(p.id)==AgentBook()&&saved.book(GlobalBook).rules=="Общие правила")
 }
}
