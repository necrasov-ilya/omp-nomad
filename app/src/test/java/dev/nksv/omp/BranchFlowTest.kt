package dev.nksv.omp

import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
class BranchFlowTest{
 private fun waitFor(condition:()->Boolean){
  val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
  do{
   shadowOf(Looper.getMainLooper()).idle()
   if(condition())return
   Thread.sleep(5)
  }while(System.nanoTime()<end)
  error("Не дождались завершения операции")
 }
 private val chat=ThreadData(lines=listOf(Line("user","Привет"),Line("agent","Да")))
 private fun pocket()=Pocket(RuntimeEnvironment.getApplication()).apply{chats=listOf(chat);open(chat)}

 @OptIn(ExperimentalCoroutinesApi::class)
 @Test fun switchingBeforeOrDuringConfirmationCannotSendIntoAnotherChat(){
  // Main.immediate can finish a small fork before newChat runs. Queue
  // the confirmation so this always exercises a switch while it is pending.
  val main=StandardTestDispatcher()
  Dispatchers.setMain(main)
  try{
   val vm=pocket()
   vm.updateDraft("Мой текст")
   vm.forkChat(chat,chat.lines.last(),true)
   val request=vm.pendingFork!!
   check(vm.draft=="Мой текст"&&!vm.busy)
   vm.newChat()
   vm.confirmFork(request)
   check(vm.pendingFork==null&&vm.draft.isEmpty()&&!vm.busy)
   vm.open(chat)
   vm.forkChat(chat,chat.lines.last(),true)
   vm.confirmFork(vm.pendingFork!!)
   check(vm.forking)
   vm.newChat()
   val other=vm.active.id
   vm.updateDraft("Другой текст")
   waitFor{main.scheduler.runCurrent();!vm.forking}
   check(vm.active.id==other&&vm.draft=="Другой текст"&&!vm.busy)
   vm.open(chat)
   check(vm.draft=="Мой текст"&&vm.chats.none{it.parentId==chat.id})
  }finally{Dispatchers.resetMain()}
 }

 @Test fun deletingParentKeepsFilesUntilLastChildIsRemoved(){
  val vm=pocket()
  val file=File(vm.home,"input.txt").apply{writeText("данные")}
  vm.updateDraft("Личный черновик")
  vm.forkChat(chat)
  vm.confirmFork(vm.pendingFork!!)
  waitFor{!vm.forking}
  val child=vm.active
  check(child.parentId==chat.id&&vm.draft.isEmpty()&&vm.home==file.parentFile)
  vm.remove(chat)
  check(vm.chats.single()==child&&file.readText()=="данные")
  vm.remove(child)
  waitFor{!file.exists()}
 }

 @Test fun unavailableProviderLeavesOnlyTheRequestedTurnInNewDraft(){
  val vm=pocket()
  vm.updateDraft("План")
  vm.forkChat(chat,chat.lines.last(),true)
  vm.confirmFork(vm.pendingFork!!)
  waitFor{!vm.forking}
  check(vm.active.parentId==chat.id&&vm.draft=="Привет"&&!vm.busy)
  vm.open(chat)
  check(vm.draft=="План"&&vm.active.lines.last().body=="Да")
 }
}
