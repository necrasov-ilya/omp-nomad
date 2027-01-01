package dev.nksv.omp

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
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
  var received=""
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
    PocketTheme(vm.appearance){CollabScanner(vm,{error("Unexpected back")}){received=it}}
   }
  }
  ui.onNodeWithText("Открыть настройки").assertIsDisplayed()
  val photo=ui.onNodeWithText("Выбрать изображение")
  photo.assertIsDisplayed().assertIsEnabled().performClick()
  photo.assertIsEnabled()
  ui.runOnIdle{check(permissions==1&&photos==1)}
  val paste=ui.onNodeWithText("Вставить ссылку или код")
  ui.runOnIdle{copy(ui.activity,"https://example.test/")}
  paste.performClick()
  ui.runOnIdle{check(received.isEmpty())}
  val code="abcdefghij."+"A".repeat(43)
  ui.runOnIdle{copy(ui.activity,code)}
  paste.performClick()
  ui.runOnIdle{check(received==code)}
 }
 @Test fun galleryLoadsARealPngAndPassesTheFullTextToTheCaller(){
  val text="https://example.test/pair#device_45.aBC-123"
  val bitmap=Bitmap.createBitmap(1200,2400,Bitmap.Config.ARGB_8888)
  bitmap.eraseColor(Color.BLACK)
  val qr=QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,680,680)
  for(y in 0 until qr.height)for(x in 0 until qr.width)
   if(qr[x,y])bitmap.setPixel(164+x,220+y,Color.WHITE)
  val encoded=ByteArrayOutputStream()
  check(bitmap.compress(Bitmap.CompressFormat.PNG,100,encoded))
  bitmap.recycle()
  val source=ImageDecoder.createSource(ByteBuffer.wrap(encoded.toByteArray()))
  check(QrCodeDecoder().image(source)==text)
 }
}
