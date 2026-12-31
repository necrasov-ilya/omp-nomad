package dev.nksv.omp

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

class ProjectDataTest{
 @Test fun sourceImportChecksSpaceBeforeCopyAndAgainForUnknownOrIncorrectSizes(){
  val mib=1024*1024
  val free=65L*mib
  check(runCatching{SourceSpace(2L*mib){free}}.exceptionOrNull() is IllegalStateException)
  for(expected in listOf(null,1L)){
   var checks=0
   val space=SourceSpace(expected){if(checks++==0)100L*mib else 64L*mib}
   repeat(64){space.reserve(64*1024)}
   check(checks==1)
   check(runCatching{space.reserve(1)}.exceptionOrNull() is IllegalStateException)
   check(checks==2)
  }
 }

 @Test fun legacyMetadataKeepsTheFolderAndNewProjectsRoundTrip(){
  val id=uuid()
  val legacy=json("name" to "Первый","id" to id)
  val fresh=Project("Второй",icon="book",color="purple")
  val rows=savedProjects(JSONArray().put(legacy).put(fresh.asJson()).toString())
  check(rows.first()==Project("Первый",id,pinned=false,created=0))
  check(rows.last()==fresh&&fresh.pinned)
 }
 @Test fun sourceScanningNeverEscapesTheSelectedWorkspace(){
  val temp=Files.createTempDirectory("sources").toFile()
  try{
   val root=File(temp,"project").apply{mkdir()}
   val outside=File(temp,"elsewhere").apply{mkdir()}
   val file=File(outside,"keep.txt").apply{writeText("Keep")}
   val target=File(root,SourceFolder)
   Files.createSymbolicLink(target.toPath(),outside.toPath())
   check(sourceDirectory(root,true)==null&&projectSources(root).isEmpty())
   target.delete()
   val dir=checkNotNull(sourceDirectory(root,true))
   val local=File(dir,"first.txt").apply{writeText("original")}
   val row=projectSources(root).single()
   local.delete()
   Files.createSymbolicLink(local.toPath(),file.toPath())
   check(!removeSource(root,row)&&projectSources(root).isEmpty())
   check(file.readText()=="Keep")
  }finally{erase(temp)}
 }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ProjectTest{
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun sourcesStayInTheirOwnProjectAcrossChatsAndNeverBecomeDraftFiles(){
  val vm=Pocket(ui.activity)
  val draft=vm.active
  vm.updateDraft("Личное")
  vm.attachments=listOf(Attachment("local.jpg",true))
  vm.saveProject("Атлас")
  val project=vm.projects.single()
  val root=vm.engine.folder(project.id)
  val video=File(vm.ctx.cacheDir,"video.mp4").apply{writeBytes(byteArrayOf(1,2))}
  val doc=File(vm.ctx.cacheDir,"note.txt").apply{writeText("Справка")}
  val missing=File(vm.ctx.cacheDir,"missing.txt")
  fun load(vararg files:File){
   ui.runOnIdle{vm.importSources(project.id,files.map(Uri::fromFile))}
   // There is no Compose root in this test to drain the main looper
   // when the copy resumes on Main after each file.
   ui.waitUntil(10000){
    shadowOf(Looper.getMainLooper()).idle()
    !vm.importing
   }
  }
  load(video,missing,doc,video)
  doc.writeText("Другая")
  load(doc)
  val sources=projectSources(root)
  check(sources.map{it.file.name}.toSet()==setOf("video.mp4","note.txt","1-note.txt"))
  check(sources.single{it.file.name=="note.txt"}.file.readText()=="Справка")
  check(vm.active==draft&&vm.draft=="Личное"&&vm.attachments.single().name=="local.jpg")
  check(vm.chats.isEmpty()&&projectSources(vm.home).isEmpty())
  val options=vm.features.optionsFor(project.id,false,root)(vm.ctx.cacheDir)
  check(options.args.any{it.contains("./$SourceFolder/")})
  ui.runOnIdle{
   check(vm.openProjectChat(project.id))
   check(vm.home==root&&vm.attachments.isEmpty())
   val first=vm.active
   vm.newChat()
   check(vm.home==root&&first.id!=vm.active.id&&projectSources(vm.home)==sources)
   vm.runs[first.id]=LiveRun(first,1)
   vm.importSources(project.id,listOf(Uri.fromFile(video)))
   vm.removeProject(project)
   check(!vm.importing&&vm.projects.single()==project)
   vm.runs.remove(first.id)
   vm.removeProject(project)
   check(vm.projects.isEmpty()&&vm.active.projectId==null)
   vm.importSources(project.id,listOf(Uri.fromFile(video)))
   check(!vm.importing)
  }
  ui.waitUntil(10000){!root.exists()}
  check(video.exists()&&doc.exists())
 }

 @Test fun projectChatBackSourcesPinAndSearch(){
  val vm=Pocket(ui.activity)
  vm.saveProject("Дача")
  vm.saveProject("Парк","book","blue")
  val project=vm.projects.first()
  val chat=ThreadData(title="Дорожки",projectId=project.id,lines=listOf(Line("user","Сколько плитки?")))
  vm.chats=listOf(chat)
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Сколько плитки?").assertIsDisplayed().performClick()
  ui.runOnIdle{check(vm.active.id==chat.id);ui.activity.onBackPressedDispatcher.onBackPressed()}
  ui.onNodeWithText("Источники").performClick()
  ui.waitUntil(5000){ui.onAllNodesWithText("Добавить").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithContentDescription("Назад").performClick()
  ui.onNodeWithText("Поиск проектов").performTextInput("парК")
  ui.onNodeWithText("Дача").assertDoesNotExist()
  ui.onNodeWithText("Парк").performTouchInput{longClick()}
  ui.onNodeWithText("Открепить проект").performClick()
  ui.runOnIdle{
   val restored=Pocket(ui.activity).projects.first()
   check(restored==project.copy(pinned=false))
   vm.editingProject=restored
   vm.saveProject("Сквер","code","green")
   check(vm.projects.first()==restored.copy(name="Сквер",icon="code",color="green"))
  }
  ui.onNodeWithContentDescription("Меню").performClick()
  ui.onNodeWithText("Дача").assertIsDisplayed().performClick()
  ui.runOnIdle{check(vm.projectPage==vm.projects.last().id)}
 }
}
