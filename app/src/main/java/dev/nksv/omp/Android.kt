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
import kotlinx.coroutines.flow.dropWhile

private const val OPEN_TASK="dev.nksv.omp.OPEN_TASK"
private const val STOP_TASK="dev.nksv.omp.STOP_TASK"
private const val TASKS="tasks"
private const val EVENTS="task_events"
private const val ONGOING=29
private const val ATTENTION=30
private const val RESULT=31
private const val ADDITIONAL=32

class MainActivity:ComponentActivity(){
 private val vm get()=(application as PocketApp).vm
 private val notifications=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(!granted)vm.toast(bi("Задача продолжится без уведомлений. Включить их можно в настройках.","The task will continue without notifications. Enable them in settings."))
  else {vm.notificationRevision++;vm.runtime.visibility()}
 }
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  enableEdgeToEdge()
  // We supply a continuous dock background with the icon contrast set in PocketTheme.
  window.isNavigationBarContrastEnforced=false
  Language.load(this)
  vm.boot()
  if(savedInstanceState?.getBoolean("inSettings")==true||vm.prefs.getBoolean("returnSettings",false)){
   vm.tab=Tabs.Settings
   vm.panel=PocketPanel.None
  }
  receive(intent)
  setContent{
   LaunchedEffect(vm.busy){
    if(vm.busy && Build.VERSION.SDK_INT>=33 && !vm.prefs.getBoolean("askedNotifications",false) &&
     checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
     vm.prefs.edit().putBoolean("askedNotifications",true).apply()
     notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
   }
   BivakApp(vm)
  }
 }
 override fun onSaveInstanceState(outState:Bundle){
  outState.putBoolean("inSettings",vm.tab==Tabs.Settings)
  super.onSaveInstanceState(outState)
 }
 override fun onResume(){
  super.onResume()
  vm.notificationRevision++
  vm.runtime.visibility()
  vm.prefs.edit().remove("returnSettings").apply()
 }
 override fun onStart(){super.onStart();vm.visible=true;vm.runtime.visibility()}
 override fun onStop(){vm.background();super.onStop()}
 override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);receive(intent)}
 private fun receive(data:Intent){
  if(data.action==OpenProjectAction){
   val uri=data.data
   data.action=null
   data.data=null
   if(data.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY==0)vm.openProjectShortcut(uri)
  }else if(data.action==OPEN_TASK){
   data.data?.schemeSpecificPart?.let(vm::showChat)
   data.action=null
  }else if(data.action==Intent.ACTION_SEND&&data.type=="text/plain"){
   data.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let(vm::acceptSharedText)
   data.action=null
  }
 }
}

private fun Context.taskNotification(channel:String,chatId:String):NotificationCompat.Builder {
 val intent=Intent(this,MainActivity::class.java).setAction(OPEN_TASK).setData(Uri.fromParts("chat",chatId,null))
  .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
 return NotificationCompat.Builder(this,channel)
  .setSmallIcon(R.drawable.pocket_logo)
  .setContentIntent(PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE))
  .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
}

private data class Progress(val run:LiveRun,val label:String,val waiting:Boolean)
private data class Report(val tasks:List<Progress>,val visible:Boolean,val revision:Int)

class RunService:Service(){
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
 private val manager by lazy{getSystemService(NotificationManager::class.java)}
 private val wake by lazy{getSystemService(PowerManager::class.java)
  .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OMP:task").apply{setReferenceCounted(false)}}
 private var observer:Job?=null
 private var lease:Job?=null
 private val displayed=mutableSetOf<String>()
 private val vm get()=(application as PocketApp).vm
 private val host by lazy{RuntimeHost(vm,scope,::settled){refresh()}}
 private var cleanUp:Job?=null
 override fun onBind(intent:Intent?):IBinder=host.binder
 private fun refresh(){
  // No Compose window in :runtime to drive the global snapshot manager.
  androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
  if(vm.busy)cleanUp?.cancel()
 }
 private fun settled(){
  cleanUp?.cancel()
  cleanUp=scope.launch{
   delay(350)
   if(!vm.busy){
    observer?.cancel();observer=null
    update(report(vm))
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
   }
  }
 }
 override fun onTrimMemory(level:Int){
  super.onTrimMemory(level)
  if(level>=TRIM_MEMORY_RUNNING_LOW)host.trim()
 }
 override fun onLowMemory(){super.onLowMemory();host.trim()}
 override fun onCreate(){
  super.onCreate()
  manager.createNotificationChannels(listOf(
   NotificationChannel(TASKS,bi("Выполнение задач","Running tasks"),NotificationManager.IMPORTANCE_LOW),
   NotificationChannel(EVENTS,bi("Запросы и результаты","Requests and results"),NotificationManager.IMPORTANCE_DEFAULT)))
 }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  if(intent?.action==STOP_TASK){
   val token=intent.data?.schemeSpecificPart
   vm.runs.values.firstOrNull{it.token==token}?.stop()
   refresh()
   if(!vm.busy)stopSelf(startId)
   return START_NOT_STICKY
  }
  cleanUp?.cancel()
  if(!vm.busy)cleanUp=scope.launch{delay(15_000);if(!vm.busy)settled()}
  if(observer!=null)return START_NOT_STICKY
  // Fulfil the foreground-service contract before waiting on any coroutines or
  // Compose frames. Even a failed or instantly completed request may arrive here.
  val initial=report(vm)
  val first=initial.tasks.firstOrNull()
  val notification=if(first!=null)ongoing(first) else
   taskNotification(TASKS,intent?.getStringExtra("chat")?:vm.active.id)
    .setContentTitle(bi("Запускаю OMP","Starting OMP")).setOnlyAlertOnce(true).build()
  try{
   startForeground(ONGOING,notification)
  }catch(_:IllegalStateException){
   unavailable(vm,startId)
   return START_NOT_STICKY
  }catch(_:SecurityException){
   unavailable(vm,startId)
   return START_NOT_STICKY
  }
  update(initial,promoted=true)
  observer=scope.launch{
   snapshotFlow{report(vm)}.dropWhile{it==initial}.collect{update(it)}
  }
  return START_NOT_STICKY
 }
 private fun unavailable(vm:Pocket,startId:Int){
  if(vm.busy)vm.toast(bi("Android ограничил фоновую работу. Оставьте приложение открытым.","Android restricted background work. Keep the app open."))
  stopSelf(startId)
 }
 private fun report(vm:Pocket)=Report(
  vm.runs.values.sortedBy{it.startedAt}.map{Progress(it,it.label,it.pending!=null)},
  vm.visible,vm.notificationRevision)
 private fun ongoing(progress:Progress):Notification{
  val run=progress.run
  val stop=PendingIntent.getService(this,0,Intent(this,RunService::class.java).setAction(STOP_TASK)
   .setData(Uri.fromParts("turn",run.token,null)),PendingIntent.FLAG_IMMUTABLE)
  return taskNotification(TASKS,run.id)
   .setContentTitle(if(progress.waiting)bi("OMP ждёт ответа","OMP is waiting for input") else bi("OMP выполняет задачу","OMP is working"))
   .setSubText(bi("Задача ${run.slot}","Task ${run.slot}"))
   .setContentText(if(progress.waiting)bi("Нажмите, чтобы открыть запрос","Tap to view request") else progress.label)
   .setOngoing(true).setOnlyAlertOnce(true).setWhen(run.startedAt).setUsesChronometer(true)
   .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
   .addAction(R.drawable.ic_square,bi("Остановить","Stop"),stop).build()
 }
 private fun update(report:Report,promoted:Boolean=false){
  val tasks=report.tasks
  // A single, time-limited CPU lease survives status changes and activity
  // recreation. It is not needed while every task waits for user input.
  if(tasks.any{!it.waiting&&!it.run.queued}){
   if(lease==null)lease=scope.launch{
    try{
     while(isActive){wake.acquire(10*60_000L);delay(9*60_000L)}
    }finally{if(wake.isHeld)wake.release()}
   }
  }else{
   lease?.cancel()
   lease=null
  }
  displayed.removeAll{id->
   val gone=tasks.none{it.run.id==id}
   if(gone)clearTask(id)
   gone
  }
  for((i,progress) in tasks.withIndex()){
   val run=progress.run
   if(displayed.add(run.id))manager.cancel(run.id,RESULT)
   if(i==0){
    if(!promoted)manager.notify(ONGOING,ongoing(progress))
    manager.cancel(run.id,ADDITIONAL)
   }else if(manager.areNotificationsEnabled())manager.notify(run.id,ADDITIONAL,ongoing(progress))
   if(progress.waiting&&!report.visible&&manager.areNotificationsEnabled()){
    manager.notify(run.id,ATTENTION,taskNotification(EVENTS,run.id).setContentTitle(bi("Нужен ваш ответ","Your response is needed"))
     .setContentText(bi("Задача ${run.slot} · Откройте чат, чтобы продолжить","Task ${run.slot} · Open the chat to continue")).setOnlyAlertOnce(true).setAutoCancel(true).build())
   }else manager.cancel(run.id,ATTENTION)
  }
 }
 private fun clearTask(chat:String){
  manager.cancel(chat,ATTENTION)
  manager.cancel(chat,ADDITIONAL)
 }
 override fun onDestroy(){
  host.close()
  scope.cancel()
  displayed.forEach(::clearTask)
  stopForeground(STOP_FOREGROUND_REMOVE)
  super.onDestroy()
 }
 companion object {
  fun finished(ctx:Context,chat:String,visible:Boolean,stopped:Boolean,error:Boolean){
   val manager=ctx.getSystemService(NotificationManager::class.java)
   if(visible||stopped||!manager.areNotificationsEnabled())return
   manager.notify(chat,RESULT,ctx.taskNotification(EVENTS,chat)
    .setContentTitle(if(error)bi("Задача завершилась с ошибкой","Task failed") else bi("Ответ OMP готов","OMP reply is ready"))
    .setContentText(bi("Перейти в чат","Open chat")).setAutoCancel(true).build())
  }
 }
}
