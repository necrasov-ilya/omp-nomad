package dev.nksv.omp

import android.net.Uri
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=PocketApp::class)
@LooperMode(LooperMode.Mode.PAUSED)
class DraftTest{
 private fun pocket()=Pocket(RuntimeEnvironment.getApplication())
 private fun chat()=ThreadData(lines=listOf(Line("user","Тест")))
 private fun settle(done:()->Boolean){
  val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
  do{
   shadowOf(Looper.getMainLooper()).idle()
   if(done())return
   Thread.sleep(5)
  }while(System.nanoTime()<end)
  error("Pocket did not settle")
 }

 @Test fun oldServerDefaultsMigrateThenPersistUntilDisconnect(){
  check(Model(customVendor.id,"tiny","Tiny",512).detail=="512")
  val vm=pocket()
  val base="http://127.0.0.1:8080/v1"
  vm.prefs.edit().putString("server",base).putString("ids","legacy").apply()
  vm.reloadCustom()
  check(vm.customLimits==ServerLimits()&&vm.models.single().context==65536)
  val limits=ServerLimits(131072,16384)
  val ids=listOf("first","second")
  fun update(target:Pocket,forget:Boolean){
   var done=false
   var error:String?=null
   target.saveProvider(customVendor,"",base,ids,forget,limits){error=it;done=true}
   settle{done}
   check(error==null){error.orEmpty()}
  }
  update(vm,false)
  val restored=pocket()
  restored.reloadCustom()
  check(restored.customLimits==limits&&restored.models.map{it.id}==ids)
  check(restored.models.all{it.context==limits.contextWindow})
  update(restored,true)
  check(restored.customLimits==ServerLimits()&&restored.models.isEmpty()&&restored.server.isEmpty())
 }

 @Test fun delayedSaveNeverWritesIntoAnotherChatAndFilesSurviveRestart(){
  val vm=pocket()
  val a=chat()
  val b=chat()
  vm.open(a)
  val files=listOf(Attachment("чертёж.png",true))
  vm.attachments=files
  vm.updateDraft("Первый")
  vm.updateDraft("Первый черновик")
  vm.open(b)
  vm.updateDraft("Второй")
  vm.flushDraft()
  val restored=pocket()
  restored.open(a)
  check(restored.draft=="Первый черновик"&&restored.attachments==files)
  restored.attachments=emptyList()
  restored.open(b)
  check(restored.draft=="Второй"&&restored.attachments.isEmpty())
  restored.open(a)
  check(restored.attachments.isEmpty())
  restored.updateDraft("Не сохранять после удаления")
  restored.remove(a)
  restored.flushDraft()
  check(!restored.prefs.contains("draft."+a.id)&&!restored.prefs.contains("draftFiles."+a.id))
 }

 @Test fun delayedVoiceGoesToOriginalChatAndKeepsNewTypingAndFiles(){
  val vm=pocket()
  val a=chat()
  val b=chat()
  vm.chats=listOf(a,b)
  vm.open(a)
  vm.updateDraft("Проверь")
  val files=listOf(Attachment("документ.pdf"))
  vm.attachments=files
  vm.open(b)
  vm.updateDraft("Другая задача")
  check(vm.appendDictation(a.id,"  этот документ "))
  check(vm.active==b&&vm.draft=="Другая задача"&&vm.attachments.isEmpty())
  check(vm.prefs.getString("last",null)==b.id)
  vm.open(a)
  check(vm.draft=="Проверь этот документ"&&vm.attachments==files)
  vm.updateDraft("Строка\n")
  check(vm.appendDictation(a.id,"новая")&&vm.draft=="Строка\nновая")
  check(!vm.appendDictation(uuid(),"удалено"))
  check(!vm.appendDictation(a.id,"x".repeat(DraftLimit))&&vm.draft=="Строка\nновая")
  check(!vm.busy)
 }

 @Test fun pickerSurvivesProcessRestartEvenOnAnEmptyChat(){
  val vm=pocket()
  val owner=vm.externalInputOwner()
  val file=File(vm.ctx.cacheDir,"picker.txt").apply{writeText("Привет")}
  val restored=pocket()
  val other=chat()
  restored.runs[other.id]=LiveRun(other,1)
  restored.boot()
  restored.acceptPickedFiles(owner,listOf(Uri.fromFile(file)))
  settle{!restored.importing&&restored.attachments.isNotEmpty()}
  check(restored.active.id==owner&&restored.attachments==listOf(Attachment(file.name)))
  check(File(restored.home,file.name).readText()=="Привет")
 }

 @Test fun cameraImportReleasesTheOriginalAfterCopyingAndRejectsLateResults(){
  val vm=pocket()
  vm.updateDraft("Посмотри фото")
  val owner=vm.externalInputOwner()
  val tmp=File(vm.ctx.cacheDir,"camera").apply{mkdirs()}
  val file=File.createTempFile("photo-",".jpg",tmp).apply{writeBytes(byteArrayOf(1,2,3))}
  val uri=androidx.core.content.FileProvider.getUriForFile(vm.ctx,vm.ctx.packageName+".exports",file)
  check(uri.pathSegments.first()=="camera")
  vm.acceptPickedFiles(owner,listOf(Uri.fromFile(file))){file.delete()}
  settle{!file.exists()}
  check(vm.attachments.single()==Attachment(file.name,true))
  check(File(vm.home,file.name).readBytes().contentEquals(byteArrayOf(1,2,3)))
  check(vm.draft=="Посмотри фото")
  vm.newChat(null)
  val late=File.createTempFile("photo-",".jpg",tmp).apply{writeBytes(byteArrayOf(4,5))}
  vm.acceptPickedFiles(owner,listOf(Uri.fromFile(late))){late.delete()}
  settle{!late.exists()}
  check(vm.attachments.isEmpty()&&!File(vm.home,late.name).exists())
 }

 @Test fun coldShareWaitsForTheRestoredDraft(){
  val vm=pocket()
  val a=chat()
  vm.open(a)
  vm.updateDraft("Идея")
  vm.attachments=listOf(Attachment("план.md"))
  val restored=pocket()
  // Keep the native runtime out of this history-only startup test.
  restored.runs[a.id]=LiveRun(a,1)
  restored.boot()
  restored.acceptSharedText("Ссылка")
  settle{restored.draft.contains("Ссылка")}
  check(restored.active.id==a.id&&restored.draft=="Идея\nСсылка")
  check(restored.attachments==vm.attachments)
 }

 @Test fun failedRequestRestoresOnlyAnEmptyDraftEvenWhenOffScreen(){
  val vm=pocket()
  val a=chat()
  val b=chat()
  val photo=listOf(Attachment("image.jpg",true))
  vm.open(a)
  vm.updateDraft("Новая задача")
  vm.restoreFailedDraft(a.id,"Старый запрос",photo)
  check(vm.draft=="Новая задача"&&vm.attachments.isEmpty())
  vm.open(b)
  vm.restoreFailedDraft(a.id,"Старый запрос",photo)
  vm.open(a)
  check(vm.draft=="Новая задача"&&vm.attachments.isEmpty())
  vm.restoreFailedDraft(b.id,"Повторить",photo)
  vm.restoreFailedDraft(b.id,"Не перезаписывать",emptyList())
  vm.open(b)
  check(vm.draft=="Повторить"&&vm.attachments==photo)
 }

 @Test fun insertingAnOldRequestMergesDraftAndFilesWithoutSending(){
  val vm=pocket()
  val files=listOf(Attachment("образец.jpg",true))
  val answer=Line("agent","Готово")
  val user=Line("user",requestBody("Сравни",files),attachments=files)
  vm.open(ThreadData(lines=listOf(user,answer)))
  vm.updateDraft("Сначала проверь")
  vm.attachments=listOf(Attachment("a.txt"))
  vm.importing=true
  vm.insertRequest(answer)
  check(vm.attachments.size==1&&vm.draft=="Сначала проверь")
  vm.importing=false
  vm.insertRequest(answer)
  check(vm.draft=="Сначала проверь\nСравни"&&!vm.busy)
  check(vm.attachments==listOf(Attachment("a.txt"))+files)
  vm.attachments=List(AttachmentLimit){Attachment("$it.pdf")}
  vm.updateDraft("Без места")
  vm.insertRequest(answer)
  check(vm.draft=="Без места"&&vm.attachments.size==AttachmentLimit)
  vm.flushDraft()
 }

 @Test fun batchImportKeepsSuccessesAndNeverDropsAnExistingFile(){
  val vm=pocket()
  vm.open(chat())
  val owner=vm.active
  val old=List(AttachmentLimit-2){Attachment("$it.txt")}
  vm.attachments=old
  val existing=File(vm.home,"first.txt").apply{writeText("старый")}
  val first=File(vm.ctx.cacheDir,"first.txt").apply{writeText("новый")}
  val second=File(vm.ctx.cacheDir,"second.txt").apply{writeText("второй")}
  val missing=File(vm.ctx.cacheDir,"missing.txt")
  vm.attach(listOf(first,missing).map(Uri::fromFile))
  vm.newChat()
  check(vm.active.id==owner.id)
  settle{!vm.importing}
  check(existing.readText()=="старый"&&File(vm.home,"1-first.txt").readText()=="новый")
  check(vm.attachments==old+Attachment("1-first.txt"))
  check(!File(vm.home,missing.name).exists())
  vm.attach(listOf(missing,second,second,first).map(Uri::fromFile))
  settle{!vm.importing}
  val all=vm.attachments
  check(all.size==AttachmentLimit&&all.first()==old.first()&&all.last().name==second.name)
  vm.attach(Uri.fromFile(first))
  check(!vm.importing&&vm.attachments==all&&!File(vm.home,"2-first.txt").exists())
 }
}
