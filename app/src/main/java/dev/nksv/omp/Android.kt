package dev.nksv.omp

import android.app.*
import android.content.*
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest

class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  enableEdgeToEdge()
  val vm=(application as PocketApp).vm
  vm.boot()
  receive(intent,vm)
  setContent{ PocketTheme { Root(vm) } }
 }
 override fun onNewIntent(intent:Intent){
  super.onNewIntent(intent);setIntent(intent);receive(intent,(application as PocketApp).vm)
 }
 private fun receive(data:Intent,vm:Pocket){
  if(data.action==Intent.ACTION_SEND&&data.type=="text/plain"){
   data.getStringExtra(Intent.EXTRA_TEXT)?.let{if(vm.draft!=it)vm.updateDraft((vm.draft+"\n"+it).trim())}
   vm.tab=0;data.action=null
  }
 }
}

class RunService:Service(){
 private var wake:PowerManager.WakeLock?=null
 override fun onBind(intent:Intent?):IBinder?=null
 override fun onCreate(){
  super.onCreate()
  getSystemService(NotificationManager::class.java).createNotificationChannel(
   NotificationChannel("tasks","Работа OMP",NotificationManager.IMPORTANCE_LOW))
 }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  val vm=(application as PocketApp).vm
  if(intent?.action=="stop"){vm.stop();stopSelf();return START_NOT_STICKY}
  if(!vm.busy){stopSelf();return START_NOT_STICKY}
  startForeground(29,notification(this,vm.pending!=null))
  if(vm.pending==null){
   val lock=wake?:getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"OMP:task").apply{setReferenceCounted(false)}
   wake=lock
   if(!lock.isHeld)lock.acquire(8*60*1000L)
  }else release()
  return START_NOT_STICKY
 }
 private fun release(){wake?.let{ if(it.isHeld)it.release() }}
 override fun onDestroy(){release();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
 companion object {
  fun update(context:Context,ask:Boolean){
   runCatching{context.startService(Intent(context,RunService::class.java).putExtra("ask",ask))}
  }
  private fun notification(c:Context,ask:Boolean):Notification {
   val f=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
   val open=PendingIntent.getActivity(c,1,Intent(c,MainActivity::class.java),f)
   val stop=PendingIntent.getService(c,2,Intent(c,RunService::class.java).setAction("stop"),f)
   return NotificationCompat.Builder(c,"tasks").setContentTitle(if(ask)"OMP ждёт ответа" else "OMP работает")
    .setContentText(if(ask)"Откройте приложение, чтобы продолжить" else "Задача выполняется на телефоне")
    .setOngoing(true).setOnlyAlertOnce(true).setSmallIcon(R.drawable.ic_square_terminal).setContentIntent(open)
    .addAction(R.drawable.ic_square,"Остановить",stop).build()
  }
 }
}
