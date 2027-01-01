package dev.nksv.omp

import android.Manifest
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w320dp-h568dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class CollabScannerUiTest {
 @get:Rule(order=0) internal val snapshotUpdates=PausedSnapshotRule()
 @get:Rule(order=1) val ui=createAndroidComposeRule<ComponentActivity>()

 @Test fun cameraDenialStillAllowsPickingAnImageAndCancelling(){
  val vm=Pocket(ui.activity)
  shadowOf(ui.activity.application).denyPermissions(Manifest.permission.CAMERA)
  vm.prefs.edit().putString("locale","ru").apply()
  Language.load(ui.activity)
  vm.appearance.update{copy(motion=Motion.OFF)}
  var permissions=0
  var photos=0
  val registry=object:ActivityResultRegistryOwner{
   override val activityResultRegistry=object:ActivityResultRegistry(){
    override fun <I,O> onLaunch(requestCode:Int,contract:ActivityResultContract<I,O>,input:I,options:ActivityOptionsCompat?){
     when(contract){
      is ActivityResultContracts.RequestPermission->{
       check(input==Manifest.permission.CAMERA)
       permissions++
       dispatchResult(requestCode,false)
      }
      is ActivityResultContracts.PickVisualMedia->{
       photos++
       dispatchResult(requestCode,null as Uri?)
      }
      else->error("Unexpected launcher")
     }
    }
   }
  }
  ui.setContent{
   CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry){
    PocketTheme(vm.appearance){CollabScanner(vm,{error("Unexpected back")}){error("Unexpected result")}}
   }
  }
  ui.onNodeWithText("Открыть настройки").assertIsDisplayed()
  val photo=ui.onNodeWithText("Выбрать изображение")
  photo.assertIsDisplayed().assertIsEnabled().performClick()
  photo.assertIsEnabled()
  ui.runOnIdle{check(permissions==1&&photos==1)}
 }
}
