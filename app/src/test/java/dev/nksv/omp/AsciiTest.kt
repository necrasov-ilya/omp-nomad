package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w392dp-h860dp-port-320dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AsciiTest {
 @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
 @Test fun allThreePatternsReachBothEdgesAndFollowStrength(){
  val art=listOf(Backdrop.ASCII,Backdrop.TERRAIN,Backdrop.VORTEX)
  check(Backdrop.entries.take(6).containsAll(art))
  check(Lettering.SERIF.family==FontFamily.Serif)
  val strength=mutableFloatStateOf(1f)
  ui.setContent{
   Column(Modifier.fillMaxSize().background(Color.Black)){
    art.forEach{pattern->
     Box(Modifier.fillMaxWidth().weight(1f)){
      BackdropArt(pattern,Color(0xFFFF80A6),Color.Cyan,true,strength.floatValue,false)
     }
    }
   }
  }
  fun capture()=ui.runOnIdle{
   val v=ui.activity.window.decorView
   Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also{v.draw(Canvas(it))}
  }
  val full=capture()
  val dir=File("build/screens").also{it.mkdirs()}
  File(dir,"Ascii.png").outputStream().use{full.compress(Bitmap.CompressFormat.PNG,95,it)}
  ui.runOnIdle{strength.floatValue=.4f}
  val muted=capture()
  val w=full.width
  val h=full.height/3
  for(i in art.indices){
   fun Bitmap.sum(x0:Int,x1:Int):Long{
    var total=0L
    for(y in i*h+h/4 until i*h+3*h/4 step 2)
     for(x in x0 until x1)total+=android.graphics.Color.red(getPixel(x,y))
    return total
   }
   for(x in listOf(0,w-w/24)){
    val light=full.sum(x,x+w/24)
    val dim=muted.sum(x,x+w/24)
    check(dim>0&&light>dim*1.8){"${art[i]} at $x: $light / $dim"}
   }
  }
 }
}
