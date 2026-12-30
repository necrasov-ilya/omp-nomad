package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

// Leave headroom for the additional prompt fields inserted by OMP features.
internal const val PreviewBudgetBytes = 940_000
private const val PreviewMaxEdge = 1200
private const val PreviewQuality = 82

internal fun JSONObject.addPreviews(folder:File, files:List<Attachment>, budget:Int=PreviewBudgetBytes) {
 val photos=files.filter{it.image}.take(VisionAttachmentLimit)
 if(photos.isEmpty())return
 val images=JSONArray()
 put("images",images)
 var remaining=budget-toString().toByteArray().size
 for((index,photo) in photos.withIndex()){
  if(remaining<=0)break
  val file=File(folder,photo.name)
  if(!safeProjectEntry(folder,file)||Files.isSymbolicLink(file.toPath()))continue
  // Leave each later photo its share, and carry over unused space from simpler images.
  val comma=if(images.length()>0)1 else 0
  val limit=remaining/(photos.size-index)-comma
  val preview=jpegPreview(file,limit)?:continue
  images.put(preview)
  remaining-=preview.toString().length+comma
 }
 if(images.length()==0)remove("images")
}

private fun jpegPreview(file:File,limit:Int):JSONObject?{
 val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true}
 BitmapFactory.decodeFile(file.path,opt)
 val longest=maxOf(opt.outWidth,opt.outHeight)
 if(longest<=0)return null
 opt.inJustDecodeBounds=false
 opt.inSampleSize=1
 while(longest/opt.inSampleSize>PreviewMaxEdge)opt.inSampleSize*=2
 val stream=ByteArrayOutputStream()
 while(opt.inSampleSize<=longest){
  val bitmap=BitmapFactory.decodeFile(file.path,opt)?:return null
  stream.reset()
  try{
   if(!bitmap.compress(Bitmap.CompressFormat.JPEG,PreviewQuality,stream))return null
  }finally{bitmap.recycle()}
  // Don't allocate a base64 string when the encoded payload alone is too large.
  if((stream.size()+2)/3*4<=limit){
   val data=Base64.encodeToString(stream.toByteArray(),Base64.NO_WRAP)
   val image=json("type" to "image","mimeType" to "image/jpeg","data" to data)
   if(image.toString().length<=limit)return image
  }
  if(opt.inSampleSize>longest/2)break
  opt.inSampleSize*=2
 }
 return null
}
