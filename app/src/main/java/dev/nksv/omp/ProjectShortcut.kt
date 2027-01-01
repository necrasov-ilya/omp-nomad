package dev.nksv.omp

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val OpenProjectAction="dev.nksv.omp.OPEN_PROJECT"
private val MissingProject get()=bi("Проект больше не существует","This project no longer exists")
private val PinUnavailable get()=bi("На этом устройстве нельзя добавить ярлык на главный экран","This device cannot add a home screen shortcut")
private val shortcutWorker=Dispatchers.IO.limitedParallelism(1)
private val Project.shortcutId get()="project:$id"

private fun Project.shortcut(ctx:Context):ShortcutInfo{
 // Keep the glyph inside the adaptive icon safe area regardless of launcher mask.
 val ink=badgeTint.takeIf{it.isSpecified}?:Color.White
 val background=ink.copy(.15f).compositeOver(Color(0xFF15161C))
 val bitmap=Bitmap.createBitmap(216,216,Bitmap.Config.ARGB_8888)
 bitmap.eraseColor(background.toArgb())
 checkNotNull(ctx.getDrawable(badgeIcon)).mutate().apply{
  setTint(ink.toArgb())
  setBounds(56,56,160,160)
  draw(Canvas(bitmap))
 }
 val intent=Intent(ctx,MainActivity::class.java).setAction(OpenProjectAction)
  .setData(Uri.fromParts("project",id,null))
  .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
 return ShortcutInfo.Builder(ctx,shortcutId).setShortLabel(name)
  .setIcon(Icon.createWithAdaptiveBitmap(bitmap)).setIntent(intent).build()
}

internal fun Pocket.pinProjectShortcut(project:Project)=scope.launch{
 val current=projects.find{it.id==project.id}
 if(current==null){toast(MissingProject);return@launch}
 val error=withContext(shortcutWorker){
  try{
   val manager=ctx.getSystemService(ShortcutManager::class.java)
   // A successful request still needs the user's confirmation in the launcher.
   if(manager?.isRequestPinShortcutSupported==true&&manager.requestPinShortcut(current.shortcut(ctx),null))null
   else PinUnavailable
  }catch(_:RuntimeException){bi("Не удалось добавить ярлык проекта. Попробуйте ещё раз.","Could not add project shortcut. Try again.")}
 }
 if(error!=null)toast(error)
}

internal fun Pocket.syncProjectShortcut(project:Project,removed:Boolean=false)=scope.launch(shortcutWorker){
 try{
  val manager=ctx.getSystemService(ShortcutManager::class.java)?:return@launch
  if(manager.pinnedShortcuts.none{it.id==project.shortcutId})return@launch
  if(removed)manager.disableShortcuts(listOf(project.shortcutId),MissingProject)
  else manager.updateShortcuts(listOf(project.shortcut(ctx)))
 }catch(_:RuntimeException){
  // The launcher can be unavailable or locked. Opening a stale shortcut is checked below.
 }
}

internal fun Pocket.openProjectShortcut(uri:Uri?){
 // MainActivity is exported. Only look up an existing local ID, never use a path, draft or command.
 if(uri?.scheme!="project"||!uri.isOpaque||uri.fragment!=null)return
 val id=uri.schemeSpecificPart
 if(projects.none{it.id==id}){toast(MissingProject);return}
 // Re-entering the project already on screen should also return to its composer.
 if(tab==Tabs.Projects&&projectPage==id&&!importing)focusRequest++
 openProject(id)
}
