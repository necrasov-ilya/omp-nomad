package dev.nksv.omp

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.atomic.AtomicBoolean

@Composable internal fun CollabScanner(vm:Pocket,back:()->Unit,result:(String)->Unit){
 BackHandler(onBack=back)
 Column(Modifier.fillMaxSize()){
  Head(bi("Сканировать QR-код","Scan QR code"),onBack=back)
  Box(Modifier.fillMaxWidth().weight(1f).padding(20.dp),contentAlignment=Alignment.Center){
   AndroidView(factory={ctx->QrCamera(ctx,result){
    vm.toast(bi("Камера недоступна. Вставьте ссылку.","Camera unavailable. Paste a link."))
    back()
   }},modifier=Modifier.aspectRatio(1f).clip(rounded(24)))
  }
  Text(bi("Наведите камеру на QR-код из /collab","Point the camera at the /collab QR code"),
   Modifier.align(Alignment.CenterHorizontally).padding(20.dp),color=Muted,fontSize=14.sp)
 }
}

// Keep the capability inside the app. No picture, temporary file, browser
// history or implicit scanner intent containing a bearer link is created.
private class QrCamera(context:Context,val found:(String)->Unit,val failed:()->Unit):
 TextureView(context),TextureView.SurfaceTextureListener {
 private var release:(()->Unit)?=null
 init{surfaceTextureListener=this}
 override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int){}
 override fun onSurfaceTextureUpdated(texture:SurfaceTexture){}
 override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean{release?.invoke();release=null;return true}
 override fun onDetachedFromWindow(){release?.invoke();release=null;super.onDetachedFromWindow()}

 @SuppressLint("MissingPermission")
 @Suppress("DEPRECATION")
 override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int){
  val worker=HandlerThread("collab-qr").apply{start()}
  val handler=Handler(worker.looper)
  val stopped=AtomicBoolean(false)
  val delivered=AtomicBoolean(false)
  var camera:CameraDevice?=null
  var session:CameraCaptureSession?=null
  var reader:ImageReader?=null
  val preview=Surface(texture)
  release={
   if(!stopped.getAndSet(true))handler.post{
    session?.close();camera?.close();reader?.close();preview.release();worker.quitSafely()
   }
  }
  fun finish(text:String?){
   if(!delivered.getAndSet(true))post{
    if(!stopped.get()){if(text==null)failed() else found(text)}
   }
  }
  val manager=context.getSystemService(CameraManager::class.java)
  try{
   val id=manager.cameraIdList.firstOrNull{
    manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK
   }?:manager.cameraIdList.first()
   val features=manager.getCameraCharacteristics(id)
   val streams=requireNotNull(features.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
   val size=streams.getOutputSizes(ImageFormat.YUV_420_888).filter{
    it in streams.getOutputSizes(SurfaceTexture::class.java)
   }.minBy{kotlin.math.abs(it.width-1280)+kotlin.math.abs(it.height-720)}
   texture.setDefaultBufferSize(size.width,size.height)
   val aspect=size.width.toFloat()/size.height
   setTransform(Matrix().apply{
    val vertical=(features.get(CameraCharacteristics.SENSOR_ORIENTATION)?:0)%180!=0
    setScale(if(vertical)1f else aspect,if(vertical)aspect else 1f,w/2f,h/2f)
   })
   val frames=ImageReader.newInstance(size.width,size.height,ImageFormat.YUV_420_888,3)
   reader=frames
   val decoder=QRCodeReader()
   var last=0L
   frames.setOnImageAvailableListener({source->
    if(stopped.get())return@setOnImageAvailableListener
    source.acquireLatestImage()?.use{frame->
     val now=android.os.SystemClock.elapsedRealtime()
     if(delivered.get()||now-last<150)return@use
     last=now
     val plane=frame.planes[0]
     val stride=plane.rowStride
     val width=frame.width
     val height=frame.height
     val data=ByteArray(stride*height)
     plane.buffer.apply{get(data,0,minOf(remaining(),data.size))}
     val y=PlanarYUVLuminanceSource(data,stride,height,0,0,width,height,false)
     val text=runCatching{decoder.decode(BinaryBitmap(HybridBinarizer(y))).text}.getOrNull()
     decoder.reset()
     if(text!=null)finish(text)
    }
   },handler)
   manager.openCamera(id,object:CameraDevice.StateCallback(){
    override fun onDisconnected(c:CameraDevice){c.close();finish(null)}
    override fun onError(c:CameraDevice,error:Int){c.close();finish(null)}
    override fun onOpened(c:CameraDevice){
     if(stopped.get()){c.close();return}
     camera=c
     try{
      val outputs=listOf(preview,frames.surface)
      val request=c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply{
       outputs.forEach{addTarget(it)}
       if(features.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)==true)
        set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
      }.build()
      c.createCaptureSession(outputs,object:CameraCaptureSession.StateCallback(){
       override fun onConfigureFailed(s:CameraCaptureSession){s.close();finish(null)}
       override fun onConfigured(s:CameraCaptureSession){
        if(stopped.get()){s.close();return}
        session=s
        runCatching{s.setRepeatingRequest(request,null,handler)}.onFailure{finish(null)}
       }
      },handler)
     }catch(_:Exception){finish(null)}
    }
   },handler)
  }catch(_:Exception){finish(null)}
 }
}
