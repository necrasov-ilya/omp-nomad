package dev.nksv.omp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URISyntaxException
import javax.net.ssl.SSLException

class RuntimeUpdates internal constructor(private val install:(OmpRelease,(Int)->Unit)->Unit){
 var busy by mutableStateOf(false);private set
 internal var version by mutableStateOf<String?>(null);private set
 internal var offer by mutableStateOf<OmpRelease?>(null);private set
 internal var percent by mutableIntStateOf(-1);private set
 internal var message by mutableStateOf("");private set
 internal var error by mutableStateOf("");private set

 internal fun reset(installed:String){
  version=installed
  offer=null
  message=""
  error=""
 }

 internal fun start(vm:Pocket,release:OmpRelease?=null){
  if(busy || vm.busy || vm.oauth.busy || !vm.setup.ready || (release!=null && release!==offer))return
  busy=true
  error=""
  message=""
  if(release==null)offer=null
  percent=if(release==null)-1 else 0
  vm.scope.launch{
   try{
    if(release==null){
     val latest=withContext(Dispatchers.IO){OmpRelease.latest(vm.engine.arch)}
     val current=vm.engine.ompVersion
     if(latest.newerThan(current))offer=latest
     else message="Для OMP $current нет обновлений."
    }else{
     withContext(Dispatchers.IO){install(release){percent=it}}
     reset(release.version)
     message="OMP обновлён до версии $version."
    }
   }catch(e:CancellationException){throw e}
   catch(e:IllegalStateException){error=e.message?:"Не удалось проверить сборку OMP."}
   catch(_:JSONException){error="Не удалось прочитать данные релиза. Повторите проверку позже."}
   catch(_:URISyntaxException){error="GitHub вернул некорректный адрес загрузки."}
   catch(_:SSLException){error="Не удалось установить защищённое соединение с GitHub."}
   catch(_:SocketTimeoutException){error="GitHub не ответил вовремя. Повторите попытку."}
   catch(_:IOException){error=if(release==null)"Не удалось связаться с GitHub. Проверьте подключение." else "Не удалось установить OMP. Проверьте подключение и свободное место."}
   finally{busy=false}
  }
 }
}

@Composable fun UpdateControls(vm:Pocket){
 if(!vm.setup.ready)return
 val updates=vm.engine.updates
 val offer=updates.offer
 val enabled=!vm.busy&&!vm.oauth.busy&&!updates.busy
 var confirm by remember(offer,enabled){mutableStateOf(false)}
 val mb=offer?.let{(it.size+999999)/1000000}
 Section("Обновление OMP")
 val status=when{
  updates.busy->when(updates.percent){
   -1->"Проверяем обновления на GitHub…"
   100->"Проверяем запуск OMP ${offer?.version}…"
   else->"Загрузка OMP ${offer?.version} ($mb МБ): ${updates.percent}%"
  }
  vm.busy->"Обновления доступны после завершения задачи."
  offer!=null->"Доступна версия ${offer.version} ($mb МБ)."
  updates.message.isNotEmpty()->updates.message
  else->"Установлена версия ${vm.engine.ompVersion}."
 }
 Column(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text(status,modifier=if(updates.busy)Modifier else Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Ink,fontSize=15.sp,lineHeight=21.sp)
  if(updates.busy){
   if(updates.percent in 0..99)LinearProgressIndicator(progress={updates.percent/100f},modifier=Modifier.fillMaxWidth(),color=Blue,trackColor=Surface2)
   else if(LocalMotion.current)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Blue,trackColor=Surface2)
  }else{
   if(updates.error.isNotEmpty())Text(updates.error,Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Alarm,fontSize=14.sp,lineHeight=20.sp)
   if(offer==null){
    Primary("Проверить обновления",enabled,background=Blue,fg=OnBlue){updates.start(vm)}
   }else{
    Primary("Установить обновление",enabled,background=Blue,fg=OnBlue){confirm=true}
    TextButton(onClick=touch{updates.start(vm)},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("Проверить ещё раз")}
   }
  }
 }
 if(confirm && offer!=null){
  AlertDialog(onDismissRequest={confirm=false},containerColor=Panel,
   title={Text("Обновить OMP до ${offer.version}?",fontSize=20.sp,color=Ink)},
   text={Text("Pocket скачает $mb МБ из репозитория ${BuildConfig.OMP_REPO} на GitHub, сверит SHA-256 и проверит запуск. Чаты и проекты сохранятся. Переустановка среды вернёт версию $BUNDLED_OMP.",fontSize=15.sp,color=Muted)},
   confirmButton={TextButton(onClick=touch{confirm=false;updates.start(vm,offer)},enabled=enabled){Text("Обновить")}},
   dismissButton={TextButton(onClick={confirm=false}){Text("Отмена")}})
 }
}
