package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchLightTest {
 @Test fun launchLightRendersOnAndroidAndLeavesNoOverlay(){
  val light=LaunchShader()
  val bitmap=Bitmap.createBitmap(393,852,Bitmap.Config.ARGB_8888)
  val pixels=IntArray(bitmap.width*bitmap.height)
  for(ms in listOf(0,200,380,500,650,733,1200,1600,1850,2030,2175,2266,2350,2450,2560,2700,2840,3000)){
   bitmap.eraseColor(Color.BLACK)
   val canvas=Canvas(bitmap)
   Canvas::class.java.getMethod("setHwFeaturesInSwModeEnabled",Boolean::class.javaPrimitiveType).invoke(canvas,true)
   light.draw(canvas,393f,852f,ms/1000f,if(ms==200)1f else 0f,.086f)
   bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
   if(ms in listOf(2175,2266,3000))assertTrue("residual light at $ms",pixels.all{it==Color.BLACK})
   else assertTrue("missing light at $ms",pixels.any{it!=Color.BLACK})
   if(ms==650||ms==1850)assertTrue(pixels.count{it==Color.WHITE}>100)
   File("build/screens/launch-$ms.png").apply{parentFile?.mkdirs()}.outputStream().use{
    bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
   }
  }
  bitmap.recycle()
 }
}
