package dev.nksv.omp

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

private const val OPEN_TASK="dev.nksv.omp.OPEN_TASK"
private const val STOP_TASK="dev.nksv.omp.STOP_TASK"
private const val TASKS="tasks"
private const val EVENTS="task_events"
private const val ONGOING=29
private const val ATTENTION=30
private const val RESULT=31

class MainActivity:ComponentActivity(){
 private val vm get()=(application as PocketApp).vm
 private val notifications=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(!granted)vm.toast("Задача продолжится без уведомлений. Включить их можно в настройках.")
  else vm.notificationRevision++
 }
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  enableEdgeToEdge()
  vm.boot()
  receive(intent)
  setContent{
   LaunchedEffect(vm.busy){
    if(vm.busy && Build.VERSION.SDK_INT>=33 && !vm.prefs.getBoolean("askedNotifications",false) &&
     checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
     vm.prefs.edit().putBoolean("askedNotifications",true).apply()
     notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
   }
   PocketTheme(vm.appearance) { Root(vm) }
  }
 }
 override fun onStart(){super.onStart();vm.visible=true}
 override fun onStop(){vm.visible=false;super.onStop()}
 override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);receive(intent)}
 private fun receive(data:Intent){
  if(data.action==OPEN_TASK){
   data.data?.schemeSpecificPart?.let(vm::showChat)
   data.action=null
  }else if(data.action==Intent.ACTION_SEND&&data.type=="text/plain"){
   data.getStringExtra(Intent.EXTRA_TEXT)?.let{if(vm.draft!=it)vm.updateDraft((vm.draft+"\n"+it).trim())}
   vm.tab=0;data.action=null
  }
 }
}

private fun Context.taskNotification(channel:String,chatId:String):NotificationCompat.Builder {
 val intent=Intent(this,MainActivity::class.java).setAction(OPEN_TASK).setData(Uri.fromParts("chat",chatId,null))
  .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
 return NotificationCompat.Builder(this,channel)
  .setSmallIcon(R.drawable.ic_square_terminal)
  .setContentIntent(PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE))
  .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
}

private data class Progress(val label:String,val waiting:Boolean,val visible:Boolean,val revision:Int)

class RunService:Service(){
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
 private val manager by lazy{getSystemService(NotificationManager::class.java)}
 private val wake by lazy{getSystemService(PowerManager::class.java)
  .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OMP:task").apply{setReferenceCounted(false)}}
 private var observer:Job?=null
 override fun onBind(intent:Intent?):IBinder?=null
 override fun onCreate(){
  super.onCreate()
  manager.createNotificationChannels(listOf(
   NotificationChannel(TASKS,"Выполнение задач",NotificationManager.IMPORTANCE_LOW),
   NotificationChannel(EVENTS,"Запросы и результаты",NotificationManager.IMPORTANCE_DEFAULT)))
 }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  val vm=(application as PocketApp).vm
  if(!vm.busy){stopSelf(startId);return START_NOT_STICKY}
  if(intent?.action==STOP_TASK){
   if(intent.data?.schemeSpecificPart==vm.runToken)vm.stop()
   return START_NOT_STICKY
  }
  val chat=vm.runningId
  val stop=PendingIntent.getService(this,0,Intent(this,RunService::class.java).setAction(STOP_TASK)
   .setData(Uri.fromParts("turn",vm.runToken,null)),PendingIntent.FLAG_IMMUTABLE)
  manager.cancel(chat,RESULT)
  observer?.cancel()
  observer=scope.launch{
   snapshotFlow{Progress(vm.busyLabel,vm.pending!=null,vm.visible,vm.notificationRevision)}.collectLatest{progress->
    if(!vm.busy||vm.runningId!=chat)return@collectLatest
    val n=taskNotification(TASKS,chat)
     .setContentTitle(if(progress.waiting)"OMP ждёт ответа" else "OMP выполняет задачу")
     .setContentText(if(progress.waiting)"Нажмите, чтобы открыть запрос" else progress.label)
     .setOngoing(true).setOnlyAlertOnce(true).setWhen(vm.startedAt).setUsesChronometer(true)
     .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
     .addAction(R.drawable.ic_square,"Остановить",stop).build()
    startForeground(ONGOING,n)
    if(progress.waiting&&!progress.visible&&manager.areNotificationsEnabled()){
     manager.notify(ATTENTION,taskNotification(EVENTS,chat).setContentTitle("Нужен ваш ответ")
      .setContentText("Откройте чат, чтобы продолжить задачу").setOnlyAlertOnce(true).setAutoCancel(true).build())
    }else manager.cancel(ATTENTION)
    // While awaiting a person the process stays foreground but the phone can sleep.
    if(!progress.waiting)try{
     while(isActive){wake.acquire(10*60_000L);delay(9*60_000L)}
    }finally{if(wake.isHeld)wake.release()}
   }
  }
  return START_NOT_STICKY
 }
 override fun onDestroy(){
  scope.cancel();manager.cancel(ATTENTION);stopForeground(STOP_FOREGROUND_REMOVE)
  super.onDestroy()
 }
 companion object {
  fun finished(ctx:Context,chat:String,visible:Boolean,stopped:Boolean,error:Boolean){
   val manager=ctx.getSystemService(NotificationManager::class.java)
   if(visible||stopped||!manager.areNotificationsEnabled())return
   manager.notify(chat,RESULT,ctx.taskNotification(EVENTS,chat)
    .setContentTitle(if(error)"Задача завершилась с ошибкой" else "Ответ OMP готов")
    .setContentText("Перейти в чат").setAutoCancel(true).build())
  }
 }
}
