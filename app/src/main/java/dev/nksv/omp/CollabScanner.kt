package dev.nksv.omp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

@Composable internal fun CollabScanner(vm:Pocket,back:()->Unit,result:(String)->Unit){
 val ctx=LocalContext.current
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 fun granted()=ctx.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
 var allowed by remember{mutableStateOf(granted())}
 var active by remember{mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
 var failed by remember{mutableStateOf(false)}
 var picking by remember{mutableStateOf(false)}
 val scope=rememberCoroutineScope()
 val deliver by rememberUpdatedState(result)
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){allowed=it}
 val image=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->
  if(uri==null)picking=false
  else scope.launch{
   val value=withContext(Dispatchers.IO){
    try{QrCodeDecoder().image(ImageDecoder.createSource(ctx.contentResolver,uri))}
    catch(_:Exception){null}
   }
   if(value!=null)deliver(value)
   else{
    picking=false
    vm.toast(bi("Не нашёл QR-код на изображении","No QR code found in the image"))
   }
  }
 }
 LaunchedEffect(Unit){if(!allowed)permission.launch(Manifest.permission.CAMERA)}
 DisposableEffect(lifecycle){
  val observer=LifecycleEventObserver{_,event->
   if(event==Lifecycle.Event.ON_PAUSE)active=false
   if(event==Lifecycle.Event.ON_RESUME){allowed=granted();active=true}
  }
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer)}
 }
 BackHandler(onBack=back)
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Head(bi("Сканировать QR-код","Scan QR code"),onBack=back)
  Column(Modifier.widthIn(max=480.dp).fillMaxWidth().weight(1f).padding(horizontal=20.dp,vertical=16.dp),
   verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
   Box(Modifier.weight(1f,fill=false).aspectRatio(1f).clip(rounded(24)).background(Panel),contentAlignment=Alignment.Center){
    when{
     picking->CircularProgressIndicator(color=Sky)
     !allowed||failed->Column(horizontalAlignment=Alignment.CenterHorizontally){
      Glyph(R.drawable.ic_camera,Muted,30)
      Spacer(Modifier.height(12.dp))
      Text(if(!allowed)bi("Нет доступа к камере","Camera access is off") else bi("Камера недоступна","Camera unavailable"),
       color=Ink,textAlign=TextAlign.Center,fontSize=16.sp)
      TextButton(onClick={
       if(!allowed){
        try{ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",ctx.packageName,null)))}
        catch(_:Exception){permission.launch(Manifest.permission.CAMERA)}
       }else failed=false
      }){
       Text(if(!allowed)bi("Открыть настройки","Open settings") else bi("Повторить","Retry"),color=Sky)
      }
     }
     active->{
      AndroidView(factory={context->QrCamera(context,{if(active&&!picking)deliver(it)},{failed=true})},
       modifier=Modifier.fillMaxSize(),onRelease={it.stop()})
      Canvas(Modifier.fillMaxSize().padding(24.dp)){
       for(x in listOf(1f,-1f))for(y in listOf(1f,-1f)){
        val start=Offset(if(x>0)0f else size.width,if(y>0)0f else size.height)
        val length=minOf(24.dp.toPx(),size.minDimension*.15f)
        for(v in listOf(Offset(x,0f),Offset(0f,y)))drawLine(Color.White,start,start+v*length,3.dp.toPx(),StrokeCap.Round)
       }
      }
     }
    }
   }
   Text(if(!allowed||failed)bi("Можно выбрать снимок экрана с QR-кодом.","You can choose a screenshot with a QR code.")
    else bi("Наведите камеру на QR-код. Коснитесь экрана для фокусировки.","Point at the QR code. Tap the preview to focus."),
    Modifier.padding(vertical=16.dp),textAlign=TextAlign.Center,color=Muted,fontSize=14.sp,lineHeight=20.sp)
   Primary(bi("Выбрать изображение","Choose image"),enabled=!picking,background=Panel,fg=Ink,icon=R.drawable.ic_image){
    picking=true
    try{image.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}
    catch(_:Exception){
     picking=false
     vm.toast(bi("Не удалось открыть галерею","Could not open the gallery"))
    }
   }
  }
 }
}

// Only the private Y plane goes to the decoder worker. Camera callbacks stay on
// the main looper so a late onOpened can still close the device after leaving.
private class QrCamera(context:Context,val found:(String)->Unit,val failed:()->Unit):
 TextureView(context),TextureView.SurfaceTextureListener {
 private var release:(()->Unit)?=null
 private var sensor=0
 private var aspect=1f
 private var rotationSeen=-1
 init{
  surfaceTextureListener=this
  keepScreenOn=true
  contentDescription=bi("Фокусировка","Focus camera")
 }
 fun stop(){release?.invoke();release=null}
 override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int)=transform()
 override fun onSurfaceTextureUpdated(texture:SurfaceTexture){
  if(display?.rotation!=rotationSeen)transform()
 }
 override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean{stop();return true}
 override fun onDetachedFromWindow(){stop();super.onDetachedFromWindow()}

 private fun transform(){
  rotationSeen=display?.rotation?:Surface.ROTATION_0
  // TextureView already compensates the sensor mount, not the display rotation.
  val cx=width/2f
  val cy=height/2f
  setTransform(Matrix().apply{
   val vertical=sensor%180!=0
   setScale(if(vertical)1f else aspect,if(vertical)aspect else 1f,cx,cy)
   postRotate(-90f*rotationSeen,cx,cy)
  })
 }

 @SuppressLint("MissingPermission")
 @Suppress("DEPRECATION")
 override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int){
  stop()
  val worker=HandlerThread("collab-qr").apply{start()}
  val scan=Handler(worker.looper)
  val main=Handler(Looper.getMainLooper())
  // Keep the system callbacks alive when cancelling our focus and timeout runnables.
  val callbacks=Handler(Looper.getMainLooper())
  val stopped=AtomicBoolean(false)
  var camera:CameraDevice?=null
  var session:CameraCaptureSession?=null
  var reader:ImageReader?=null
  val preview=Surface(texture)
  release={
   if(!stopped.getAndSet(true)){
    main.removeCallbacksAndMessages(null)
    setOnClickListener(null)
    runCatching{session?.close()}
    runCatching{camera?.close()}
    preview.release()
    scan.post{reader?.close();worker.quitSafely()}
   }
  }
  fun finish(text:String?){
   if(stopped.get())return
   stop()
   if(text==null)failed() else found(text)
  }
  val manager=context.getSystemService(CameraManager::class.java)
  try{
   val id=manager.cameraIdList.firstOrNull{
    manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK
   }?:manager.cameraIdList.first()
   val features=manager.getCameraCharacteristics(id)
   val streams=requireNotNull(features.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
   // PRIVATE preview and YUV analysis sizes need not intersect on every HAL.
   fun best(sizes:Array<android.util.Size>)=sizes.filter{it.width<=1920&&it.height<=1080}
    .minBy{abs(it.width-1280)+abs(it.height-720)}
   val size=best(streams.getOutputSizes(SurfaceTexture::class.java))
   val analysis=best(streams.getOutputSizes(ImageFormat.YUV_420_888))
   texture.setDefaultBufferSize(size.width,size.height)
   sensor=features.get(CameraCharacteristics.SENSOR_ORIENTATION)?:0
   aspect=size.width.toFloat()/size.height
   transform()
   val frames=ImageReader.newInstance(analysis.width,analysis.height,ImageFormat.YUV_420_888,3)
   reader=frames
   val decoder=QrCodeDecoder()
   var last=0L
   var lastTerminal=-420L
   val timeout=Runnable{finish(null)}
   main.postDelayed(timeout,8000)
   frames.setOnImageAvailableListener({source->
    if(stopped.get())return@setOnImageAvailableListener
    try{
     source.acquireLatestImage()?.use{frame->
      val now=android.os.SystemClock.elapsedRealtime()
      if(now-last<140)return@use
      last=now
      main.removeCallbacks(timeout)
      main.postDelayed(timeout,6000)
      val plane=frame.planes[0]
      // Keep autofocus and the ordinary QR path responsive on slower devices.
      val tryTerminal=now-lastTerminal>=420
      if(tryTerminal)lastTerminal=now
      val text=decoder.camera(plane.buffer,frame.width,frame.height,plane.rowStride,plane.pixelStride,tryTerminal)
      if(text!=null)main.post{finish(text)}
     }
    }catch(_:Exception){main.post{finish(null)}}
   },scan)
   manager.openCamera(id,object:CameraDevice.StateCallback(){
    override fun onDisconnected(c:CameraDevice){c.close();finish(null)}
    override fun onError(c:CameraDevice,error:Int){c.close();finish(null)}
    override fun onOpened(c:CameraDevice){
     if(stopped.get()){c.close();return}
     camera=c
     try{
      val outputs=listOf(preview,frames.surface)
      val af=features.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?:intArrayOf()
      val mode=listOf(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO,
       CaptureRequest.CONTROL_AF_MODE_AUTO).firstOrNull{it in af}
      val request=c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply{
       outputs.forEach{addTarget(it)}
       if(mode!=null)set(CaptureRequest.CONTROL_AF_MODE,mode)
      }
      c.createCaptureSession(outputs,object:CameraCaptureSession.StateCallback(){
       override fun onConfigureFailed(s:CameraCaptureSession){s.close();finish(null)}
       override fun onConfigured(s:CameraCaptureSession){
        if(stopped.get()){s.close();return}
        session=s
        try{
         s.setRepeatingRequest(request.build(),null,main)
         if(mode==null)return
         fun trigger(action:Int){
          if(stopped.get())return
          runCatching{
           request.set(CaptureRequest.CONTROL_AF_TRIGGER,action)
           s.capture(request.build(),null,main)
          }
         }
         val reset=Runnable{trigger(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)}
         fun focus(){
          main.removeCallbacks(reset)
          trigger(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
          trigger(CaptureRequest.CONTROL_AF_TRIGGER_START)
          if(mode!=CaptureRequest.CONTROL_AF_MODE_AUTO)main.postDelayed(reset,1800)
         }
         setOnClickListener{focus()}
         if(mode==CaptureRequest.CONTROL_AF_MODE_AUTO)focus()
        }catch(_:Exception){finish(null)}
       }
      },callbacks)
     }catch(_:Exception){finish(null)}
    }
   },callbacks)
  }catch(_:Exception){finish(null)}
 }
}
