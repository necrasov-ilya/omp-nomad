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
 private var notice by mutableStateOf<UiText?>(null)
 private var issue by mutableStateOf<UiText?>(null)
 internal val message get()=notice?.text.orEmpty()
 internal val error get()=issue?.text.orEmpty()

 internal fun reset(installed:String){
  version=installed
  offer=null
  notice=null
  issue=null
 }

 internal fun start(vm:Pocket,release:OmpRelease?=null){
  if(busy || vm.busy || vm.engine.packagesBusy || vm.oauth.busy || !vm.setup.ready || (release!=null && release!==offer))return
  busy=true
  issue=null
  notice=null
  if(release==null)offer=null
  percent=if(release==null)-1 else 0
  vm.scope.launch{
   try{
    if(release==null){
     val latest=withContext(Dispatchers.IO){OmpRelease.latest(vm.engine.arch)}
     val current=vm.engine.ompVersion
     if(latest.newerThan(current))offer=latest
     else notice=UiText("Для OMP $current нет обновлений.","OMP $current is up to date.")
    }else{
     vm.runtime.drop()
     withContext(Dispatchers.IO){install(release){percent=it}}
     reset(release.version)
     notice=UiText("OMP обновлён до версии $version.","OMP updated to $version.")
    }
   }catch(e:CancellationException){throw e}
   catch(e:IllegalStateException){issue=installMessage(e,InstallPart.Omp)}
   catch(_:JSONException){issue=UiText("Не удалось прочитать данные релиза. Повторите проверку позже.","Could not read release information. Check again later.")}
   catch(_:URISyntaxException){issue=UiText("GitHub вернул некорректный адрес загрузки.","GitHub returned an invalid URL.")}
   catch(_:SSLException){issue=UiText("Не удалось установить защищённое соединение с GitHub.","Could not establish a secure connection to GitHub.")}
   catch(_:SocketTimeoutException){issue=UiText("GitHub не ответил вовремя. Повторите попытку.","GitHub timed out. Try again.")}
   catch(_:IOException){issue=if(release==null)UiText("Не удалось связаться с GitHub. Проверьте подключение.","Could not reach GitHub. Check your connection.") else UiText("Не удалось установить OMP. Проверьте подключение и свободное место.","Could not install OMP. Check your connection and free space.")}
   finally{busy=false}
  }
 }
}

@Composable fun UpdateControls(vm:Pocket){
 if(!vm.setup.ready)return
 val updates=vm.engine.updates
 val offer=updates.offer
 val enabled=!vm.busy&&!vm.engine.packagesBusy&&!vm.oauth.busy&&!updates.busy
 var confirm by remember(offer,enabled){mutableStateOf(false)}
 val mb=offer?.let{(it.size+999999)/1000000}
 Section(bi("Обновление OMP","OMP update"))
 val status=when{
  updates.busy->when(updates.percent){
   -1->bi("Проверяем обновления на GitHub…","Checking for updates on GitHub…")
   100->bi("Проверяем запуск OMP ${offer?.version}…","Checking startup of OMP ${offer?.version}…")
   else->bi("Загрузка OMP ${offer?.version} ($mb МБ): ${updates.percent}%","Downloading OMP ${offer?.version} ($mb MB) · ${updates.percent}%")
  }
  vm.busy->bi("Обновления доступны после завершения задачи.","Updates are available after the task finishes.")
  offer!=null->bi("Доступна версия ${offer.version} ($mb МБ).","Version ${offer.version} available ($mb MB).")
  updates.message.isNotEmpty()->updates.message
  else->bi("Установлена версия ${vm.engine.ompVersion}.","Installed version ${vm.engine.ompVersion}.")
 }
 Column(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text(status,modifier=if(updates.busy)Modifier else Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Ink,fontSize=15.sp,lineHeight=21.sp)
  if(updates.busy){
   if(updates.percent in 0..99)LinearProgressIndicator(progress={updates.percent/100f},modifier=Modifier.fillMaxWidth(),color=Sky,trackColor=Surface2)
   else if(LocalMotion.current)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Sky,trackColor=Surface2)
  }else{
   if(updates.error.isNotEmpty())Text(updates.error,Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Alarm,fontSize=14.sp,lineHeight=20.sp)
   if(offer==null){
    Primary(bi("Проверить обновления","Check for updates"),enabled,background=Blue,fg=OnBlue){updates.start(vm)}
   }else{
    Primary(bi("Установить обновление","Install update"),enabled,background=Blue,fg=OnBlue){confirm=true}
    TextButton(onClick=touch{updates.start(vm)},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text(bi("Проверить ещё раз","Check again"))}
   }
  }
 }
 if(confirm && offer!=null){
  AlertDialog(onDismissRequest={confirm=false},containerColor=Panel,
   title={Text(bi("Обновить OMP до ${offer.version}?","Update OMP to ${offer.version}?"),fontSize=20.sp,color=Ink)},
   text={Text(bi("Bivak скачает $mb МБ из репозитория ${BuildConfig.OMP_REPO} на GitHub, сверит SHA-256 и проверит запуск. Чаты и проекты сохранятся. Переустановка среды вернёт версию $BUNDLED_OMP.","Bivak will download $mb MB from ${BuildConfig.OMP_REPO} on GitHub, verify SHA-256 and test startup. Chats and projects will be kept. Reinstalling the environment restores version $BUNDLED_OMP."),fontSize=15.sp,color=Muted)},
   confirmButton={TextButton(onClick=touch{confirm=false;updates.start(vm,offer)},enabled=enabled){Text(bi("Обновить","Update"))}},
   dismissButton={TextButton(onClick={confirm=false}){Text(bi("Отмена","Cancel"))}})
 }
}
