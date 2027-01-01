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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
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

@Composable internal fun CollabScanner(vm:Pocket,back:()->Unit,activePage:Boolean=true,result:(String)->Unit){
 val ctx=LocalContext.current
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 fun granted()=ctx.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
 var allowed by remember{mutableStateOf(granted())}
 var active by remember{mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
 var failed by remember{mutableStateOf(false)}
 var picking by remember{mutableStateOf(false)}
 val scope=rememberCoroutineScope()
 val currentPage by rememberUpdatedState(activePage)
 var warning by remember{mutableStateOf("")}
 var focused by remember{mutableIntStateOf(0)}
 var slow by remember{mutableStateOf(false)}
 val deliver by rememberUpdatedState<(String)->Unit>{text->
  if(currentPage){
   val code=text.trim()
   if(BridgeInvite.parse(code)!=null||CollabLink.parse(code)!=null)result(code)
   else if(code.startsWith("bivak://pair/"))warning=bi("Обновите Bridge и создайте новый QR-код на Mac","Update Bridge and create a new QR code on your Mac")
   else warning=bi("Нужен QR-код OMP или Bivak Bridge","Use an OMP or Bivak Bridge QR code")
  }
 }
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){allowed=it}
 val image=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->
  if(uri==null)picking=false
  else scope.launch{
   val value=withContext(Dispatchers.IO){
    try{QrCodeDecoder().image(ImageDecoder.createSource(ctx.contentResolver,uri))}
    catch(_:Exception){null}
   }
   picking=false
   if(value!=null)deliver(value)
   else warning=bi("На изображении не видно QR-кода","No QR code found in this image")
  }
 }
 LaunchedEffect(activePage){if(activePage&&!allowed)permission.launch(Manifest.permission.CAMERA)}
 DisposableEffect(lifecycle){
  val observer=LifecycleEventObserver{_,event->
   if(event==Lifecycle.Event.ON_PAUSE)active=false
   if(event==Lifecycle.Event.ON_RESUME){allowed=granted();active=true}
  }
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer)}
 }
 BackHandler(enabled=activePage,onBack=back)
 val scanning=activePage&&active&&allowed&&!picking&&!failed
 LaunchedEffect(scanning,focused){
  slow=false
  if(scanning){delay(3600);slow=true}
 }
 LaunchedEffect(warning){if(warning.isNotEmpty()){delay(3500);warning=""}}
 Column(Modifier.fillMaxSize().background(Ground),horizontalAlignment=Alignment.CenterHorizontally){
  Head(bi("Сканировать QR-код","Scan QR code"),onBack=back)
  Column(Modifier.widthIn(max=520.dp).fillMaxWidth().weight(1f).padding(horizontal=16.dp,vertical=14.dp),
   horizontalAlignment=Alignment.CenterHorizontally){
   Box(Modifier.weight(1f).fillMaxWidth().clip(rounded(28)).background(Panel),contentAlignment=Alignment.Center){
    when{
     picking->CircularProgressIndicator(color=Sky)
     !allowed||failed->Column(Modifier.padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally){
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
     else->{
      if(scanning)AndroidView(factory={context->QrCamera(context,
       {if(currentPage&&active&&!picking)deliver(it)},{failed=true},{focused++})},
       modifier=Modifier.fillMaxSize(),onRelease={it.stop()})
      FinderOverlay(focused)
     }
    }
   }
   val hint=when{
    warning.isNotEmpty()->warning
    picking->bi("Читаю QR-код…","Reading QR code…")
    !allowed||failed->bi("Выберите снимок экрана или вставьте ссылку.","Choose a screenshot or paste a link.")
    slow->bi("Поместите весь код в рамку. Коснитесь экрана для фокусировки.","Fit the entire code inside the frame. Tap to focus.")
    else->bi("Наведите камеру на QR-код в терминале OMP или Bivak Bridge.","Point your camera at the QR code in OMP or Bivak Bridge.")
   }
   Box(Modifier.fillMaxWidth().heightIn(min=68.dp).padding(horizontal=10.dp,vertical=10.dp),contentAlignment=Alignment.Center){
    Text(hint,textAlign=TextAlign.Center,color=if(warning.isEmpty())Muted else Alarm,fontSize=14.sp,lineHeight=19.sp)
   }
   SettingGroup{
    Item(R.drawable.ic_image,bi("Выбрать изображение","Choose image")){
     if(!picking&&currentPage){
      picking=true
      try{image.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}
      catch(_:Exception){
       picking=false
       vm.toast(bi("Не удалось открыть галерею","Could not open the gallery"))
      }
     }
    }
    Rule()
    Item(R.drawable.ic_copy,bi("Вставить ссылку или код","Paste link or code")){
     if(!picking&&currentPage){
      val clip=ctx.getSystemService(android.content.ClipboardManager::class.java).primaryClip
      val text=clip?.takeIf{it.itemCount>0}?.getItemAt(0)?.text
      if(text.isNullOrBlank()||text.length>4096)warning=bi("Скопируйте ссылку или код подключения","Copy a link or pairing code first")
      else deliver(text.toString())
     }
    }
   }
  }
 }
}

@Composable private fun FinderOverlay(focused:Int){
 val flash=remember{Animatable(0f)}
 val motion=LocalMotion.current
 LaunchedEffect(focused){
  if(focused>0){
   flash.snapTo(1f)
   if(motion)flash.animateTo(0f,tween(580)) else{delay(280);flash.snapTo(0f)}
  }
 }
 val tint=Sky
 Canvas(Modifier.fillMaxSize()){
  val side=size.minDimension*.86f
  val x=(size.width-side)/2
  val y=(size.height-side)/2
  val radius=minOf(19.dp.toPx(),side*.075f)
  val mask=Path().apply{
   fillType=PathFillType.EvenOdd
   addRect(Rect(Offset.Zero,size))
   addRoundRect(RoundRect(Rect(Offset(x,y),Size(side,side)),CornerRadius(radius)))
  }
  drawPath(mask,Color.Black.copy(alpha=.46f))
  val corner=Path().apply{
   moveTo(x,y+radius*1.95f)
   lineTo(x,y+radius)
   quadraticTo(x,y,x+radius,y)
   lineTo(x+radius*1.95f,y)
  }
  val stroke=Stroke(width=3.dp.toPx(),cap=StrokeCap.Round)
  repeat(4){i->rotate(i*90f){
   drawPath(corner,Color.White,style=stroke)
   if(flash.value>0f)drawPath(corner,tint,alpha=flash.value,style=stroke)
  }}
 }
}

// Only the private Y plane goes to the decoder worker. Camera callbacks stay on
// the main looper so a late onOpened can still close the device after leaving.
private class QrCamera(context:Context,val found:(String)->Unit,val failed:()->Unit,val onFocus:()->Unit):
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
   val srcW=if(vertical)1f else aspect
   val srcH=if(vertical)aspect else 1f
   val swapped=rotationSeen%2!=0
   val scale=if(swapped)maxOf(height/srcW,width/srcH) else maxOf(width/srcW,height/srcH)
   setScale(scale*srcW/width,scale*srcH/height,cx,cy)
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
  fun fail(){
   if(stopped.get())return
   stop()
   failed()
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
   var pass=0
   val timeout=Runnable{fail()}
   main.postDelayed(timeout,8000)
   frames.setOnImageAvailableListener({source->
    if(stopped.get())return@setOnImageAvailableListener
    try{
     source.acquireLatestImage()?.use{frame->
      val now=android.os.SystemClock.elapsedRealtime()
      if(now-last<110)return@use
      last=now
      main.removeCallbacks(timeout)
      main.postDelayed(timeout,6000)
      val plane=frame.planes[0]
      // Never block the UI while trying terminal-specific contrast variants.
      val text=decoder.camera(plane.buffer,frame.width,frame.height,plane.rowStride,plane.pixelStride,pass=pass)
      pass=(pass+1)%8
      if(text!=null)main.post{if(!stopped.get())found(text)}
     }
    }catch(_:Exception){main.post{fail()}}
   },scan)
   manager.openCamera(id,object:CameraDevice.StateCallback(){
    override fun onDisconnected(c:CameraDevice){c.close();fail()}
    override fun onError(c:CameraDevice,error:Int){c.close();fail()}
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
       override fun onConfigureFailed(s:CameraCaptureSession){s.close();fail()}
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
         setOnClickListener{onFocus();focus()}
         if(mode==CaptureRequest.CONTROL_AF_MODE_AUTO)focus()
        }catch(_:Exception){fail()}
       }
      },callbacks)
     }catch(_:Exception){fail()}
    }
   },callbacks)
  }catch(_:Exception){fail()}
 }
}
