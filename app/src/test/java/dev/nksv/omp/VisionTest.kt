package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File
import kotlin.random.Random
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisionTest {
 @get:Rule val folder=TemporaryFolder()

 @Test fun largeImagesShareTheBudgetWithoutDroppingLaterPhotos(){
  val random=Random(42)
  val bitmap=Bitmap.createBitmap(IntArray(512*512){random.nextInt() or 0xff000000.toInt()},512,512,Bitmap.Config.ARGB_8888)
  val files=List(VisionAttachmentLimit+1){Attachment("photo-$it.png",true)}
  val original=File(folder.root,files.first().name)
  original.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
  bitmap.recycle()
  files.drop(1).forEach{original.copyTo(File(folder.root,it.name))}
  val prompt=json("message" to "Сравни фотографии")
  val budget=96*1024
  prompt.addPreviews(folder.root,files,budget)
  check(prompt.toString().toByteArray().size<=budget)
  val images=prompt.getJSONArray("images")
  check(images.length()==VisionAttachmentLimit)
  for(i in 0 until images.length()){
   val bytes=Base64.decode(images.getJSONObject(i).getString("data"),Base64.DEFAULT)
   val preview=checkNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
   check(preview.width in 1 until 512&&preview.width==preview.height)
   preview.recycle()
  }
 }

 @Test fun badImageKeepsTheOriginalFileReference(){
  val text="Файл image.png"
  val prompt=json("message" to text)
  folder.newFile("image.png").writeText("не фотография")
  prompt.addPreviews(folder.root,listOf(Attachment("image.png",true)))
  check(!prompt.has("images")&&prompt.getString("message")==text)
 }
}
