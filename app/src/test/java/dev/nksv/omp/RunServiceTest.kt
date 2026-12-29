package dev.nksv.omp

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.runtime.snapshots.Snapshot
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=PocketApp::class)
@LooperMode(LooperMode.Mode.PAUSED)
class RunServiceTest {
 @Test fun progressPromptAndResultOpenTheSameChatWithoutLeakingMessages(){
  val service=Robolectric.buildService(RunService::class.java).create()
  val app=service.get().application as PocketApp
  val manager=app.getSystemService(NotificationManager::class.java)
  val vm=app.vm
  val chat=vm.active.id
  val first=LiveRun(vm.active,1)
  vm.runs[chat]=first
  first.progress="Пишу ответ"
  vm.visible=true
  service.startCommand(0,1)
  fun notifications():List<Notification>{
   // A service-only test has no Compose window to advance the global snapshot.
   Snapshot.sendApplyNotifications()
   shadowOf(Looper.getMainLooper()).idle()
   return manager.activeNotifications.map{it.notification}
  }
  fun title(n:Notification)=n.extras.getString(Notification.EXTRA_TITLE)
  val progress=notifications().single()
  check(title(progress)=="OMP выполняет задачу")
  check(progress.flags and Notification.FLAG_ONGOING_EVENT!=0)
  check(progress.actions.single().title=="Остановить")
  check(shadowOf(progress.contentIntent).savedIntent.data?.schemeSpecificPart==chat)
  first.receive(json("id" to "test","title" to "private text"))
  vm.visible=false
  val waiting=notifications()
  check(waiting.map(::title).toSet()==setOf("OMP ждёт ответа","Нужен ваш ответ")){waiting.map(::title)}
  check(waiting.none{"private text" in it.extras.toString()})
  vm.visible=true
  check(title(notifications().single())=="OMP ждёт ответа")
  val again=LiveRun(vm.active,1)
  vm.runs[chat]=again
  val second=LiveRun(ThreadData(),2)
  val third=LiveRun(ThreadData(),3)
  vm.runs[second.id]=second
  vm.runs[third.id]=third
  val three=notifications().associateBy{shadowOf(it.contentIntent).savedIntent.data?.schemeSpecificPart}
  check(three.keys==setOf(chat,second.id,third.id))
  service.get().onStartCommand(shadowOf(progress.actions.single().actionIntent).savedIntent,0,2)
  check(!again.stopping)
  val stop=three.getValue(second.id).actions.single().actionIntent
  service.get().onStartCommand(shadowOf(stop).savedIntent,0,3)
  check(second.stopping&&!again.stopping&&!third.stopping)
  vm.runs.remove(chat)
  vm.runs.remove(second.id)
  check(shadowOf(notifications().single().contentIntent).savedIntent.data?.schemeSpecificPart==third.id)
  service.destroy()
  RunService.finished(app,chat,visible=true,stopped=false,error=false)
  RunService.finished(app,chat,visible=false,stopped=true,error=false)
  check(notifications().isEmpty())
  RunService.finished(app,chat,visible=false,stopped=false,error=false)
  val result=notifications().single()
  check(title(result)=="Ответ OMP готов")
  check(shadowOf(result.contentIntent).savedIntent.data?.schemeSpecificPart==chat)
 }
}
