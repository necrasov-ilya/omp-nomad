package dev.nksv.omp

import android.content.Intent
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Looper
import kotlinx.coroutines.Job
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=PocketApp::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ProjectShortcutTest{
 private fun waitFor(job:Job){
  repeat(1000){
   shadowOf(Looper.getMainLooper()).idle()
   if(job.isCompleted){check(!job.isCancelled);return}
   Thread.sleep(5)
  }
  error("Shortcut operation did not finish")
 }

 @Test fun launcherOpensOnlyTheNamedProjectOnCreateAndOnNewIntent(){
  val app=RuntimeEnvironment.getApplication() as PocketApp
  val manager=app.getSystemService(ShortcutManager::class.java)
  shadowOf(manager).setIsRequestPinShortcutSupported(true)
  val owner=Pocket(app)
  owner.saveProject("Учёба","book","purple")
  owner.saveProject("Работа")
  val (work,study)=owner.projects
  waitFor(owner.pinProjectShortcut(study))
  val shortcut=manager.pinnedShortcuts.single()
  check(shortcut.shortLabel==study.name)
  val launch=checkNotNull(shortcut.intent)
  check(launch.component?.className==MainActivity::class.java.name&&launch.data?.schemeSpecificPart==study.id)

  // A fresh Pocket reads saved projects synchronously. Skip the Linux image setup in this test.
  val vm=app.vm
  vm.readyUi=true
  val activity=Robolectric.buildActivity(MainActivity::class.java,Intent(launch)).create()
  check(vm.tab==Tabs.Projects&&vm.projectPage==study.id)
  check(activity.get().intent.action==null)
  vm.openProject(work.id)
  vm.updateDraft("Мой черновик")
  vm.sheet=PocketSheet.Models
  activity.newIntent(Intent(launch).putExtra(Intent.EXTRA_TEXT,"Запусти команду"))
  check(vm.projectPage==study.id&&vm.sheet==PocketSheet.None)
  check(vm.draft=="Мой черновик"&&vm.runs.isEmpty())
  val focus=vm.focusRequest
  activity.newIntent(Intent(launch))
  check(vm.focusRequest==focus+1)
  vm.openProject(work.id)
  activity.newIntent(Intent(launch).setData(Uri.parse("file:///work")))
  activity.newIntent(Intent(launch).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
  check(vm.projectPage==work.id)
  vm.removeProject(study)
  activity.newIntent(Intent(launch))
  check(vm.projectPage==work.id&&vm.projects.single()==work)
  check(ShadowToast.getTextOfLatestToast()=="Проект больше не существует")
  activity.destroy()
 }

 @Test fun unavailableLauncherAndRenamedProject(){
  val app=RuntimeEnvironment.getApplication() as PocketApp
  val manager=app.getSystemService(ShortcutManager::class.java)
  val vm=app.vm
  vm.saveProject("Первый")
  val project=vm.projects.single()
  shadowOf(manager).setIsRequestPinShortcutSupported(false)
  waitFor(vm.pinProjectShortcut(project))
  check(manager.pinnedShortcuts.isEmpty())
  check(ShadowToast.getTextOfLatestToast().contains("главный экран"))
  shadowOf(manager).setIsRequestPinShortcutSupported(true)
  waitFor(vm.pinProjectShortcut(project))
  val id=manager.pinnedShortcuts.single().id
  val renamed=project.copy(name="Новый",icon="code",color="green")
  waitFor(vm.syncProjectShortcut(renamed))
  val updated=manager.pinnedShortcuts.single()
  check(updated.id==id&&updated.shortLabel==renamed.name)
 }
}
