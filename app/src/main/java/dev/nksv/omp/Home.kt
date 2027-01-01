@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import androidx.compose.ui.res.stringResource

import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.math.*

@Composable internal fun Message(title:String,body:String="",hero:Boolean=false,actions:(@Composable ()->Unit)?=null){
 Column(Modifier.fillMaxWidth().padding(16.dp,20.dp),horizontalAlignment=Alignment.CenterHorizontally){
  Text(title,color=if(hero||actions!=null)Ink else Muted,fontSize=if(!LocalCompactUi.current)16.sp else if(hero)20.sp else 15.sp,
   lineHeight=if(hero)30.sp else 22.sp,fontWeight=if(hero||actions!=null)Medium else null,
   letterSpacing=if(hero)(-.5).sp else 0.sp,textAlign=TextAlign.Center)
  if(body.isNotBlank())Text(body,Modifier.widthIn(max=300.dp).padding(top=5.dp),color=Muted,
   fontSize=14.sp,lineHeight=20.sp,textAlign=TextAlign.Center)
  if(actions!=null){
   Spacer(Modifier.height(6.dp))
   actions()
  }
 }
}
@Composable internal fun EmptyAction(label:String,action:()->Unit){
 TextButton(onClick=touch(action)){
  Text(label,color=Sky,fontSize=14.sp,fontWeight=Medium,textAlign=TextAlign.Center)
 }
}
@Composable fun Confirm(title:String,text:String,action:String,cancel:()->Unit,ok:()->Unit){
 val pulse=rememberPulse()
 AlertDialog(onDismissRequest=cancel,title={Text(title,fontSize=18.sp)},text={Text(text,fontSize=15.sp,color=Muted)},
  confirmButton={TextButton({pulse(Pulse.Confirm);ok()}){Text(action,color=Alarm)}},dismissButton={TextButton({pulse(Pulse.Cancel);cancel()}){Text("Отмена")}},containerColor=Panel)
}
@Composable fun Root(vm:Pocket){
 val pick=rememberImport(vm)
 CompositionLocalProvider(LocalTouch provides vm.tactile,LocalAttachmentPicker provides pick){
 val addSources=rememberSourcePicker(vm)
 val drawer=rememberDrawerState(DrawerValue.Closed)
 LaunchedEffect(vm.tab,vm.projectPage){
  if(vm.tab==Tabs.Projects&&vm.projectPage!=null&&drawer.isOpen)drawer.close()
 }
 val scope=rememberCoroutineScope()
 val keyboard=LocalSoftwareKeyboardController.current
 val focus=LocalFocusManager.current
 val open:()->Unit={keyboard?.hide();focus.clearFocus();scope.launch{drawer.open()};Unit}
 val close:()->Unit={keyboard?.hide();focus.clearFocus();scope.launch{drawer.close()};Unit}
 val systemVoice=rememberSystemVoice(vm)
 val dictate:()->Unit={keyboard?.hide();focus.clearFocus();vm.sheet=PocketSheet.Dictate}
 val importer:()->Unit={pick("*/*")}
 val expanded=(vm.tab==Tabs.Chat||vm.composingInProject)&&vm.draftExpanded
 BackHandler(vm.panel!=PocketPanel.None||vm.tab!=Tabs.Chat||vm.fromProject){
  when{
   vm.panel!=PocketPanel.None->vm.panel=PocketPanel.None
   vm.tab==Tabs.Projects&&vm.projectPage!=null->if(vm.leaveProject())vm.projectPage=null
   vm.tab==Tabs.Chat&&vm.fromProject->vm.active.projectId?.let{vm.openProject(it,focusInput=false)}
   else->vm.tab=Tabs.Chat
  }
 }
 Surface(Modifier.fillMaxSize(),color=Ground){
 ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=!expanded&&vm.sheet==PocketSheet.None,scrimColor=Color.Black.copy(.48f),drawerContent={HistoryDrawer(vm,drawer.isOpen||drawer.targetValue==DrawerValue.Open,close)}){
  PageBackground{
   // Paint each page all the way through the gesture bar. Only interactive
   // content and dock icons are inset from the bottom in PocketScaffold.
   val bounds=WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top)
   val pageSemantics=if(drawer.isOpen)Modifier.clearAndSetSemantics{} else Modifier
   CompositionLocalProvider(LocalHistoryOpen provides (drawer.isOpen||drawer.targetValue==DrawerValue.Open)){
   EffortHost(vm,Modifier.fillMaxSize().windowInsetsPadding(bounds).then(pageSemantics)){
    PocketScaffold(vm,!expanded&&vm.panel==PocketPanel.None,open){panel,tab,project,settled->
    when{
     panel==PocketPanel.Appearance->AppearancePanel(vm)
     panel==PocketPanel.Agent->AgentSettings(vm)
     panel==PocketPanel.Files->FilesPage(vm,importer)
     tab==Tabs.Providers->CompositionLocalProvider(LocalCompactUi provides false){Providers(vm,open)}
     tab==Tabs.Settings->Settings(vm,open)
     tab==Tabs.Projects->Projects(vm,open,addSources,project,dictate,settled)
     else->{
      // Don't start Chromium on the first frame of a page transition. Keep
      // already-running widgets alive throughout the reverse transition.
      var entered by remember{mutableStateOf(settled)}
      if(settled&&!entered)SideEffect{entered=true}
      CompositionLocalProvider(LocalWebContentReady provides (entered||settled)){Chat(vm,open,dictate)}
     }
    }
    }
   }
   }
  }
 }
 }
 // Dispatch Back to the visible drawer before any search UI underneath it.
 BackHandler(drawer.isOpen){close()}
 key(vm.sheet){
 when(vm.sheet){
  PocketSheet.None->Unit
  PocketSheet.Models->Models(vm)
  PocketSheet.Runs->RunSheet(vm)
  PocketSheet.Project->ProjectEditor(vm)
  PocketSheet.Access->AccessSheet(vm)
  PocketSheet.Search->SearchSheet(vm)
  PocketSheet.Shortcuts->AgentShortcuts(vm)
  PocketSheet.ForgetMemory->Confirm("Очистить память OMP?","Сохранённые в Mnemopi записи этой папки будут удалены. Сообщения и контекст в существующих чатах останутся.","Очистить",{vm.sheet=PocketSheet.None}){vm.clearMemory()}
  PocketSheet.Connection->CompositionLocalProvider(LocalCompactUi provides false){ConnectionSheet(vm)}
  PocketSheet.Runtime->RuntimeSheet(vm)
  PocketSheet.Add,PocketSheet.Menu->Unit // Positioned at the initiating button.
  PocketSheet.Voice,PocketSheet.Dictate->VoiceSheet(vm,systemVoice)
  PocketSheet.Rename->Rename(vm)
  PocketSheet.Steps->Steps(vm)
  PocketSheet.File->FilePreview(vm)
  PocketSheet.About->About(vm)
  PocketSheet.Catalog->Catalog(vm)
 }
 }
 ForkDialog(vm)
 vm.pendingDelete?.let{d->
  val details=when{
   d.projectId!=null->"Общие файлы проекта сохранятся."
   vm.chats.any{it.id!=d.id&&it.workspaceId==d.workspaceId}->"Другие ветки и общие файлы сохранятся."
   else->"История и локальные файлы будут удалены."
  }
  Confirm("Удалить чат?","«${d.pretty}». $details","Удалить",{vm.pendingDelete=null}){vm.pendingDelete=null;vm.remove(d)}
 }
 if(vm.tab==Tabs.Chat&&vm.panel==PocketPanel.None&&vm.sheet==PocketSheet.None&&!drawer.isOpen&&vm.activeRun?.deferred==false){
  vm.pending?.let{j->key(vm.active.id,j){RequestSheet(vm,j)}}
 }
 }
}
@Composable private fun RuntimeStatus(vm:Pocket){
 val s=vm.setup
 val status=when{
  s.error.isNotBlank()->Alarm
  !s.ready||vm.busy||vm.engine.updates.busy->Sky
  else->Mint
 }
 val label=when{
  vm.engine.updates.busy->"Обновление"
  vm.busy->vm.busyLabel
  !s.ready&&s.percent>0->"${s.label} · ${s.percent}%"
  else->s.label
 }
 Row(Modifier.fillMaxWidth().settingTile().clickable(role=Role.Button,onClick=touch{vm.sheet=PocketSheet.Runtime})
  .padding(horizontal=14.dp,vertical=10.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  SettingSymbol(R.drawable.ic_terminal,Ink,18)
  Dot(status,8)
  Column(Modifier.weight(1f)){
   Text("Среда OMP",fontSize=14.5.sp,lineHeight=20.sp,fontWeight=Medium,color=Ink)
   Text(label,fontSize=13.sp,lineHeight=18.sp,color=if(s.error.isNotBlank())Alarm else Muted,maxLines=2,overflow=TextOverflow.Ellipsis)
  }
  Glyph(R.drawable.ic_chevron_right,Muted,17)
 }
}

private class Setting(val keywords:String,val draw:@Composable ()->Unit)

@Composable private fun NotificationSetting(vm:Pocket){
 val manager=remember(vm){vm.ctx.getSystemService(android.app.NotificationManager::class.java)}
 val enabled=remember(manager,vm.notificationRevision){manager.areNotificationsEnabled()}
 val launch=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){vm.notificationRevision++}
 Item(R.drawable.ic_clock,"Уведомления",extra=if(enabled)"Включены" else "Выключены"){
  runCatching{
   launch.launch(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,vm.ctx.packageName))
  }.recoverCatching{
   launch.launch(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",vm.ctx.packageName,null)))
  }.onFailure{vm.toast(vm.ctx.getString(R.string.nav_notifications_hint))}
 }
}

private val whitespace=Regex("\\s+")
private fun String.searchable()=lowercase().replace('ё','е')
internal fun settingMatches(keywords:String,query:String):Boolean{
 val haystack=keywords.searchable()
 return query.trim().searchable().split(whitespace).all{it in haystack}
}

@Composable private fun Settings(vm:Pocket,drawer:()->Unit){
 var query by remember{mutableStateOf("")}
 var searching by remember{mutableStateOf(false)}
 val close={searching=false;query=""}
 BackHandler(searching){close()}
 val sections=remember(vm,vm.busy){
  listOf(
   listOfNotNull(
    Setting("Среда OMP на телефоне обновление"){RuntimeStatus(vm)},
    if(vm.busy)Setting("Активные задачи"){Item(R.drawable.ic_activity,"Активные задачи",extra="${vm.runs.size}/$RunLimit"){vm.sheet=PocketSheet.Runs}} else null
   ),
   listOf(
    Setting("Оформление тема палитра акцент цвет шрифт стиль материал стекло фон анимации размер текста светлая тёмная OLED контраст движение Ambient эмбиент пиксели подсветка навигация цветные значки иконки статусы эффекты выбор модели список OpenAI"){
     Item(R.drawable.ic_sliders_horizontal,"Оформление"){vm.panel=PocketPanel.Appearance}
    },
    Setting("Уведомления оповещения разрешения Android"){NotificationSetting(vm)},
    Setting("Виброотклик вибрация тактильный"){Item(R.drawable.ic_vibrate,"Виброотклик",toggle=vm.tactile){vm.toggle("touch",!vm.tactile)}}
   ),
   listOf(
    Setting("Агент OMP память правила заметки Magic Words магические слова контекст повторы тетрадь субагенты JavaScript сжатие"){
     Item(R.drawable.ic_sparkles,"Агент OMP"){vm.panel=PocketPanel.Agent}
    },
    Setting("Поиск в интернете веб search ChatGPT Codex "+SearchService.entries.joinToString(" "){it.title}){SearchItem(vm)},
    Setting("Доступ к командам изменения чтение подтверждение вручную ручной авто полный разрешения"){
     val full=vm.editing&&vm.approval==Approval.Full
     Item(if(full)R.drawable.ic_alert_triangle else R.drawable.ic_shield_check,"Доступ к командам",
      tint=if(full)Alarm else Ink,extra=if(vm.editing)vm.approval.label else "Чтение"){vm.sheet=PocketSheet.Access}
    }
   ),
   listOf(
    Setting("Голосовой ввод диктовка микрофон распознавание речи звук TinyASR Telegram RU-IT Android"){
     Item(R.drawable.ic_mic,stringResource(R.string.voice_title)){vm.sheet=PocketSheet.Voice}
    },
    Setting("Рассуждения пояснения модели"){
     Item(R.drawable.ic_brain,"Рассуждения",toggle=vm.showThinking){vm.toggle("thinking",!vm.showThinking)}
    },
    Setting("Ход решения действия агента"){
     Item(R.drawable.ic_list_tree,"Раскрывать ход решения",toggle=vm.showSteps){vm.toggle("steps",!vm.showSteps)}
    },
    Setting("Расход токенов"){Item(R.drawable.ic_activity,"Расход токенов",toggle=vm.showStats){vm.toggle("stats",!vm.showStats)}}
   ),
   listOf(
    Setting("Провайдеры подключения ключ API сервер OAuth аккаунт подписка "+vendors.joinToString(" "){it.name}){
     Item(R.drawable.ic_layers,"Провайдеры",extra=if(vm.accounts.isEmpty())stringResource(R.string.nav_connect) else vm.accounts.size.toString()){vm.tab=Tabs.Providers}
    },
    Setting("Модель"){Item(R.drawable.ic_brain,"Модель",extra=if(vm.accounts.isEmpty())stringResource(R.string.nav_disconnected) else vm.current?.name?:"Выбрать"){vm.pickModels()}},
    Setting("Каталог моделей"){Item(R.drawable.ic_book_open,"Каталог моделей",extra=vm.models.size.toString()){vm.sheet=PocketSheet.Catalog}}
   ),
   listOf(Setting("О приложении версия лицензии"){Item(R.drawable.ic_info,"О приложении",extra=BuildConfig.VERSION_NAME){vm.sheet=PocketSheet.About}})
  )
 }
 val filtered=remember(query,sections){
  val word=query.trim()
  if(word.isEmpty())sections else sections.mapNotNull{group->group.filter{settingMatches(it.keywords,word)}.ifEmpty{null}}
 }
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  if(searching){
   HeaderRow{
    val focus=remember{FocusRequester()}
    Round(R.drawable.ic_arrow_left,"Закрыть поиск",onTap=close)
    Spacer(Modifier.width(10.dp))
    Box(Modifier.weight(1f).focusRequester(focus)){Field(query,"Поиск в настройках"){query=it}}
    LaunchedEffect(Unit){focus.requestFocus()}
   }
  }else Head("Настройки",R.drawable.ic_panel_left,drawer){
   Round(R.drawable.ic_search,"Поиск в настройках"){searching=true}
  }
  val normal=rememberLazyListState()
  val results=rememberLazyListState()
  LaunchedEffect(query){if(searching)results.requestScrollToItem(0)}
  LazyColumn(Modifier.widthIn(max=640.dp).fillMaxWidth().dockFade(),state=if(searching)results else normal,
   contentPadding=PaddingValues(start=15.dp,end=15.dp,bottom=DockFadeHeight),
   verticalArrangement=Arrangement.spacedBy(13.dp+RowGap)){
   if(filtered.isEmpty())item{Message("Ничего не найдено")}
   items(filtered,key={it.first().keywords}){section->
    SettingGroup{
     section.forEachIndexed{i,setting->key(setting){
      if(i>0)Rule()
      setting.draw()
     }}
    }
   }
   if(query.isBlank())item{
    Text("Облачная модель получает сообщения и результаты команд. Ключи хранятся на телефоне.",
     fontSize=13.sp,color=Muted,lineHeight=18.sp,modifier=Modifier.padding(horizontal=5.dp,vertical=6.dp))
   }
  }
 }
}

@Composable fun RuntimeSheet(vm:Pocket){
 val s=vm.setup
 val image by produceState<Pair<String?,Long?>>(null to null,vm.engine,s.ready){
  value=withContext(Dispatchers.IO){vm.engine.imageDetails()}
 }
 val version by produceState(BUNDLED_OMP,vm.engine,s.ready,vm.engine.updates.version){
  value=withContext(Dispatchers.IO){runCatching{vm.engine.ompVersion}.getOrDefault(BUNDLED_OMP)}
 }
 Sheet(vm,"Среда OMP"){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Row(Modifier.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Dot(if(s.ready)Mint else if(s.error.isEmpty())Sky else Alarm,9)
    Text(if(vm.busy)vm.busyLabel else s.label,color=Ink,fontSize=17.sp,fontWeight=Medium)
   }
   if(!s.ready && s.error.isBlank())LinearProgressIndicator(progress={s.percent/100f},modifier=Modifier.fillMaxWidth())
   if(s.error.isNotBlank())SelectionContainer{Text(s.error,color=Alarm,fontSize=13.sp,lineHeight=18.sp)}
   Section("Компоненты")
   val alpine="Alpine ${image.first?:BuildConfig.ALPINE_VERSION}"
   Text("OMP $version   /   $alpine   /   ${vm.engine.arch.label}\nBash, Git и curl",fontSize=14.sp,lineHeight=22.sp,fontFamily=Mono,color=Ink)
   Spacer(Modifier.height(14.dp))
   val size=image.second?.let{stringResource(R.string.nav_runtime_size,android.text.format.Formatter.formatShortFileSize(vm.ctx,it))+" "}.orEmpty()
   Text(size+stringResource(R.string.nav_runtime_storage),color=Muted,fontSize=14.sp,lineHeight=20.sp)
   Spacer(Modifier.height(20.dp))
   if(s.ready)UpdateControls(vm)
   var reset by remember{mutableStateOf(false)}
   if(s.error.isNotBlank()||s.ready)Primary(if(s.ready)"Переустановить среду" else "Повторить",enabled=!vm.busy&&!vm.oauth.busy&&!vm.engine.updates.busy,background=Surface2,fg=Ink){
    if(s.ready)reset=true else vm.prepare(true)
   }
   if(reset)Confirm("Вернуть встроенную среду?","Обновления OMP будут сброшены. Проекты и чаты останутся.","Переустановить",{reset=false}){reset=false;vm.prepare(true)}
  }
 }
}
@Composable fun About(vm:Pocket){
 var content by remember{mutableStateOf("")}
 Sheet(vm,"OMP Pocket"){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Wordmark(Modifier.width(106.dp).padding(vertical=17.dp))
   Text("Android  ·  "+BuildConfig.VERSION_NAME,color=Muted,fontSize=14.sp)
   Text("Независимый клиент Oh My Pi с локальным запуском агента. Поставщик модели выбирается отдельно.",color=Ink,fontSize=15.sp,lineHeight=21.sp,modifier=Modifier.padding(vertical=14.dp))
   Section("Компоненты и лицензии")
   val list=remember{vm.ctx.assets.list("notices").orEmpty()}
   if(content.isEmpty())list.forEach{n->Item(R.drawable.ic_file_text,n.substringBeforeLast(".")){content=n}}
   else{
    TextButton({content=""}){Text("К списку")}
    SelectionContainer{Text(remember(content){vm.ctx.assets.open("notices/"+content).bufferedReader().use{it.readText()}},fontFamily=Mono,fontSize=12.sp,lineHeight=16.sp,color=Muted)}
   }
  }
 }
}
@Composable fun Catalog(vm:Pocket){
 var search by remember{mutableStateOf("")}
 val term=search.trim()
 val models=remember(term,vm.models){vm.models.filter{it.key.contains(term,true)||it.name.contains(term,true)||vendor(it.source).matchesProvider(term)}}
 Sheet(vm,"Каталог моделей"){
  Field(search,"Название или ID",R.drawable.ic_search){search=it}
  Text(nameFor(models.size),color=Muted,fontSize=13.sp,modifier=Modifier.padding(vertical=13.dp))
  if(models.isEmpty())Message(stringResource(R.string.nav_no_models),stringResource(R.string.nav_model_hint))
  LazyColumn(Modifier.heightIn(max=(LocalConfiguration.current.screenHeightDp*.59).dp)){
   items(models,key={it.key}){m->
    val v=vendor(m.source)
    val connected=v.id in vm.accounts
    val favorite=m.key in vm.favourites
    Row(Modifier.fillMaxWidth().clip(rounded(16))
     .clickable(role=Role.Button,onClickLabel=stringResource(if(connected)R.string.choose_model else R.string.nav_connect_provider),
      onClick=touch{if(connected)vm.select(m,"inherit")else vm.prefsFor(v)})
     .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
     Brand(v,38)
     Column(Modifier.weight(1f)){
      Text(m.name,fontSize=15.sp,color=Ink,maxLines=2,overflow=TextOverflow.Ellipsis)
      Text(v.name+"  ·  "+m.detail,fontSize=12.sp,lineHeight=16.sp,color=Muted)
     }
     val action=if(favorite)R.string.nav_unfavorite else R.string.nav_favorite
     Round(if(favorite)R.drawable.ic_pin_off else R.drawable.ic_pin,stringResource(action,m.name),if(favorite)Bubble else Color.Transparent,if(favorite)Sky else Quiet,40,18){vm.favorite(m)}
    }
   }
  }
 }
}
