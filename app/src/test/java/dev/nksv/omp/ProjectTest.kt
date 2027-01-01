package dev.nksv.omp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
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
import org.robolectric.shadows.ShadowContentResolver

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
  check(rows.last()==fresh&&!fresh.pinned)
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
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ProjectTest{
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()

 private fun waitForImport(vm:Pocket){
  // Some tests have no Compose root to drain the main looper after each file.
  ui.waitUntil(10000){
   shadowOf(Looper.getMainLooper()).idle()
   !vm.importing
  }
 }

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
   waitForImport(vm)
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

 @Test fun contentUrisKeepProviderNamesAndFilesWhenMetadataIsIncomplete(){
  val vm=Pocket(ui.activity)
  vm.saveProject("Исследование")
  val project=vm.projects.single()
  val root=vm.engine.folder(project.id)
  val originals=File(vm.ctx.cacheDir,"fixtures").apply{mkdirs()}
  val md=File(originals,"заметки.md").apply{writeText("# Результат\nПроверка")}
  val csv=File(originals,"данные.csv").apply{writeText("Номер,Время\n2,17")}
  val pdf=File(originals,"план.pdf").apply{writeText("%PDF-1.6")}
  val photo=File(originals,"снимок.png")
  photo.outputStream().use{out->Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,out)}
  val video=File(originals,"ролик.mp4").apply{writeBytes(ByteArray(140000){it.toByte()})}
  val files=listOf(md,csv,pdf,photo,video)
  val authority="dev.nksv.fixture"
  val provider=object:ContentProvider(){
   private fun file(uri:Uri)=files[uri.lastPathSegment!!.toInt()]
   override fun onCreate()=true
   override fun openFile(uri:Uri,mode:String)=ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY)
   override fun getType(uri:Uri)=if(file(uri)==md)"text/markdown" else "application/octet-stream"
   override fun query(uri:Uri,projection:Array<out String>?,selection:String?,args:Array<out String>?,sort:String?):MatrixCursor{
    val file=file(uri)
    if(file==md&&projection?.contains(OpenableColumns.SIZE)==true)error("Unknown column")
    return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)).apply{
     addRow(arrayOf<Any?>(if(file==md)file.nameWithoutExtension else file.name,null))
    }
   }
   override fun insert(uri:Uri,values:ContentValues?):Uri?=null
   override fun delete(uri:Uri,selection:String?,args:Array<out String>?)=0
   override fun update(uri:Uri,values:ContentValues?,selection:String?,args:Array<out String>?)=0
  }
  provider.attachInfo(vm.ctx,ProviderInfo().apply{this.authority=authority})
  ShadowContentResolver.registerProviderInternal(authority,provider)
  val uris=files.indices.map{Uri.parse("content://$authority/document/$it")}
  ui.runOnIdle{vm.importSources(project.id,uris)}
  waitForImport(vm)
  val copied=projectSources(root).associate{it.file.name to it.file}
  check(copied.keys==files.map{it.name}.toSet()){copied.keys.toString()}
  files.forEach{check(copied.getValue(it.name).readBytes().contentEquals(it.readBytes()))}
  check(readDocument(root,copied.getValue(md.name))==ProjectDocument.Source(md.readText(),"markdown"))
  check(readDocument(root,copied.getValue(csv.name)) is ProjectDocument.Book)
  check(readDocument(root,copied.getValue(photo.name)) is ProjectDocument.Picture)
  check(readDocument(root,copied.getValue(pdf.name))==ProjectDocument.Pdf)
  check(binarySourceIcon(video.extension)!=null)
  check(!File(vm.ctx.filesDir,".pocket-import.part").exists())
 }

 @Test fun manuallyAddedSourceBelongsToTheProjectAndNeverOverwritesAnExistingFile(){
  val vm=Pocket(ui.activity)
  vm.saveProject("Парк")
  val p=vm.projects.single()
  val root=vm.engine.folder(p.id)
  val text="Дорожки\n\n# Смета"
  ui.setContent{PocketTheme(vm.appearance){Root(vm)}}
  ui.onNodeWithText("Источники").performClick()
  ui.waitUntil(5000){ui.onAllNodesWithText("Добавить").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("Добавить").performClick()
  ui.onNodeWithText("Выбрать файлы").assertIsDisplayed()
  ui.onNodeWithText("Текстовая заметка").performClick()
  ui.onNodeWithText("Сохранить").assertIsNotEnabled()
  ui.onNodeWithText("Название (необязательно)").performTextInput("План")
  ui.onNodeWithText("Текст заметки").performTextInput(text)
  ui.onNodeWithText("Сохранить").performClick()
  ui.waitUntil(10000){ui.onAllNodesWithText("План.md").fetchSemanticsNodes().isNotEmpty()}
  ui.onNodeWithText("Добавить источник").assertIsDisplayed()
  check(readDocument(root,projectSources(root).single().file)==ProjectDocument.Source(text,"markdown"))
  ui.runOnIdle{vm.saveProjectNote(p.id,"План.md","Новая версия"){}}
  waitForImport(vm)
  check(projectSources(root).associate{it.file.name to it.file.readText()}==mapOf("План.md" to text,"1-План.md" to "Новая версия"))
  check(vm.features.optionsFor(p.id,false,root)(vm.ctx.cacheDir).args.any{it.contains("./$SourceFolder/")})
  check(vm.chats.isEmpty()&&vm.draft.isEmpty()&&vm.attachments.isEmpty())
 }

 @Test fun projectChatBackSourcesPinAndSearch(){
  val vm=Pocket(ui.activity)
  vm.saveProject("Дача")
  vm.saveProject("Парк","book","blue")
  vm.toggleProjectPin(vm.projects.first().id)
  vm.toggleProjectPin(vm.projects.last().id)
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
