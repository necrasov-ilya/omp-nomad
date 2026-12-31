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
import org.robolectric.shadows.ShadowPowerManager
import java.io.File
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=PocketApp::class)
@LooperMode(LooperMode.Mode.PAUSED)
class RunServiceTest {
 @Test fun oneWakeLeaseCoversAllActiveTasksAndReleasesWhileWaiting(){
  val service=Robolectric.buildService(RunService::class.java).create()
  val vm=(service.get().application as PocketApp).vm
  val first=LiveRun(vm.active,1)
  vm.runs[first.id]=first
  service.startCommand(0,1)
  val wake=checkNotNull(ShadowPowerManager.getLatestWakeLock())
  fun sync(){
   Snapshot.sendApplyNotifications()
   shadowOf(Looper.getMainLooper()).idle()
  }
  check(wake.isHeld)
  first.progress="Читаю проект"
  vm.background()
  sync()
  check(wake.isHeld&&shadowOf(wake).timesHeld==1)
  val second=LiveRun(ThreadData(),2)
  vm.runs[second.id]=second
  first.receive(json("id" to "prompt"))
  sync()
  check(wake.isHeld&&shadowOf(wake).timesHeld==1)
  vm.runs.remove(second.id)
  sync()
  check(!wake.isHeld)
  first.advance()
  sync()
  check(wake.isHeld)
  service.destroy()
  check(!wake.isHeld)
 }

 @Test fun interruptedTurnsKeepTheLatestCheckpointEvenAfterSwitchingChats(){
  val vm=Pocket(org.robolectric.RuntimeEnvironment.getApplication())
  val empty=Line("agent")
  val chat=ThreadData(lines=listOf(Line("user","Собери отчёт"),empty),running=true)
  vm.active=chat
  val task=LiveRun(chat,1)
  vm.runs[chat.id]=task
  vm.replace(chat)
  val file=File(vm.ctx.filesDir,"messages/${chat.id}.json")
  fun expect(body:String):ThreadData{
   repeat(1000){
    shadowOf(Looper.getMainLooper()).idle()
    val restored=if(file.isFile)ThreadData.read(JSONObject(file.readText())) else null
    if(restored!=null&&restored.lines.last().body==body)return restored
    Thread.sleep(5)
   }
   error("Missing checkpoint")
  }
  vm.publish(task,empty.copy(body="Начало"),"Пишу")
  check(expect("Начало").lines.last().interruptedTurn)
  vm.publish(task,empty.copy(body="Первая часть",steps=listOf(Step("id","read","{}"))),"Пишу")
  vm.newChat(null)
  vm.updateDraft("Другой вопрос")
  vm.background()
  val partial=expect("Первая часть")
  check(!partial.running&&partial.lines.last().interruptedTurn)
  check(partial.lines.last().steps.single().phase=="interrupted")
  vm.publish(task,empty.copy(body="Есть ответ"),"Готово",boundary=true)
  check(expect("Есть ответ").lines.first().body=="Собери отчёт")
  check(vm.draft=="Другой вопрос"&&vm.active.lines.isEmpty())
  vm.runs.remove(task.id)
  vm.publish(task,empty.copy(body="Опоздал"),"Пишу",boundary=true)
  check(vm.chats.single().lines.last().body=="Есть ответ")
 }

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
