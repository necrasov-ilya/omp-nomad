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
  confirmButton={TextButton({pulse(Pulse.Confirm);ok()}){Text(action,color=Alarm)}},dismissButton={TextButton({pulse(Pulse.Cancel);cancel()}){Text(bi("Отмена","Cancel"))}},containerColor=Panel)
}
@Composable fun Root(vm:Pocket){
 val pick=rememberImport(vm)
 val keyboardModels=remember(vm.activeId,vm.tab,vm.projectPage,vm.panel){KeyboardModels()}
 CompositionLocalProvider(LocalTouch provides vm.tactile,LocalAttachmentPicker provides pick,LocalKeyboardModels provides keyboardModels){
 val addSources=rememberSourcePicker(vm)
 val drawer=rememberDrawerState(DrawerValue.Closed)
 var drawerWidth by remember{mutableIntStateOf(0)}
 val drawerVisible by remember(drawer){derivedStateOf{
  drawer.isOpen||drawer.targetValue==DrawerValue.Open||drawerWidth>0&&drawer.currentOffset> -drawerWidth.toFloat()
 }}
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
   vm.tab==Tabs.Chat&&vm.fromProject->vm.activeProjectId?.let{vm.openProject(it,focusInput=false)}
   else->vm.tab=Tabs.Chat
  }
 }
 Surface(Modifier.fillMaxSize(),color=Ground){
 ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=!expanded&&vm.sheet==PocketSheet.None,scrimColor=Color.Black.copy(.48f),drawerContent={HistoryDrawer(vm,drawerVisible,{drawerWidth=it},close)}){
  PageBackground{
   // Paint each page all the way through the gesture bar. Only interactive
   // content and dock icons are inset from the bottom in PocketScaffold.
   val bounds=WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top)
   val pageSemantics=if(drawer.isOpen)Modifier.clearAndSetSemantics{} else Modifier
   CompositionLocalProvider(LocalHistoryOpen provides drawerVisible){
   EffortHost(vm,Modifier.fillMaxSize().windowInsetsPadding(bounds).then(pageSemantics)){
    PocketScaffold(vm,!expanded&&vm.panel==PocketPanel.None,open){panel,tab,project,settled->
    when{
     panel==PocketPanel.Collab->CollabPanel(vm)
     panel==PocketPanel.Computers->CollabPanel(vm,computers=true)
     panel==PocketPanel.Storage->StoragePanel(vm)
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
  PocketSheet.Models->if(keyboardModels.editor==null)Models(vm)
  PocketSheet.Runs->RunSheet(vm)
  PocketSheet.Project->ProjectEditor(vm)
  PocketSheet.Access->AccessSheet(vm)
  PocketSheet.Search->SearchSheet(vm)
  PocketSheet.Shortcuts->AgentShortcuts(vm)
  PocketSheet.ForgetMemory->Confirm(bi("Очистить память OMP?","Clear OMP memory?"),bi("Сохранённые в Mnemopi записи этой папки будут удалены. Сообщения и контекст в существующих чатах останутся.","This removes Mnemopi entries for this folder. Existing messages and context stay intact."),bi("Очистить","Clear"),{vm.sheet=PocketSheet.None}){vm.clearMemory()}
  PocketSheet.Connection->CompositionLocalProvider(LocalCompactUi provides false){ConnectionSheet(vm)}
  PocketSheet.Language->LanguageSheet(vm)
  PocketSheet.ResponseHaptics->ResponseHapticsSheet(vm)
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
   d.remote->bi("История, ссылка и черновик удалятся с телефона. Работа на компьютере продолжится.","History, link and draft will be removed from this phone. Work will continue on the computer.")
   d.projectId!=null->bi("Общие файлы проекта сохранятся.","Shared project files will be kept.")
   vm.chats.any{it.id!=d.id&&it.workspaceId==d.workspaceId}->bi("Другие ветки и общие файлы сохранятся.","Other branches and shared files will be kept.")
   else->bi("История и локальные файлы будут удалены.","History and local files will be deleted.")
  }
  Confirm(if(d.remote)bi("Забыть сеанс?","Forget session?") else bi("Удалить чат?","Delete chat?"),
   "«${d.pretty}». $details",if(d.remote)bi("Забыть","Forget") else bi("Удалить","Delete"),{vm.pendingDelete=null}){vm.pendingDelete=null;vm.remove(d)}
 }
 if(vm.tab==Tabs.Chat&&vm.panel==PocketPanel.None&&vm.sheet==PocketSheet.None&&!drawer.isOpen&&vm.activeRun?.deferred==false){
  vm.pending?.let{j->key(vm.activeId,j){RequestSheet(vm,j)}}
 }
 }
}
private fun environmentLabel(vm:Pocket):String{
 val s=vm.setup
 val u=vm.engine.updates
 return when{
  u.busy&&u.percent>=0->bi("Обновление среды OMP","Updating OMP")+" · ${u.percent}%"
  u.busy->bi("Проверка обновлений OMP","Checking for OMP updates")
  vm.engine.packagesBusy->bi("Настройка инструментов","Configuring tools")
  s.error.isNotBlank()->bi("Установка OMP приостановлена","OMP installation paused")
  s.active&&s.percent in 1..86->bi("Загрузка среды OMP","Downloading OMP")+" · ${s.percent}%"
  s.active->bi("Подготовка среды OMP","Setting up OMP")
  !s.ready->bi("Среда OMP не установлена","OMP is not installed")
  u.offer!=null->bi("Доступно обновление OMP","OMP update available")
  else->bi("Среда OMP готова","OMP is ready")
 }
}
@Composable private fun RuntimeStatus(vm:Pocket){
 val s=vm.setup
 val status=when{
  s.error.isNotBlank()->Alarm
  s.active||vm.engine.updates.busy||vm.engine.packagesBusy->Sky
  !s.ready->Muted
  else->Mint
 }
 Row(Modifier.fillMaxWidth().settingTile().clickable(role=Role.Button,onClick=touch{vm.sheet=PocketSheet.Runtime})
  .padding(horizontal=14.dp,vertical=13.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  SettingSymbol(R.drawable.ic_terminal,Ink,18)
  Dot(status,8)
  Text(environmentLabel(vm),Modifier.weight(1f),fontSize=14.5.sp,lineHeight=20.sp,fontWeight=Medium,color=Ink)
  Glyph(R.drawable.ic_chevron_right,Muted,17)
 }
}

private class Setting(val keywords:String,val draw:@Composable ()->Unit)

@Composable private fun NotificationSetting(vm:Pocket){
 val manager=remember(vm){vm.ctx.getSystemService(android.app.NotificationManager::class.java)}
 val enabled=remember(manager,vm.notificationRevision){manager.areNotificationsEnabled()}
 val launch=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){vm.notificationRevision++}
 Item(R.drawable.ic_clock,bi("Уведомления","Notifications"),extra=if(enabled)bi("Включены","On") else bi("Выключены","Off")){
  runCatching{
   vm.prefs.edit().putBoolean("returnSettings",true).apply()
   launch.launch(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,vm.ctx.packageName))
  }.recoverCatching{
   launch.launch(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",vm.ctx.packageName,null)))
  }.onFailure{vm.prefs.edit().remove("returnSettings").apply();vm.toast(Language.localized(vm.ctx).getString(R.string.nav_notifications_hint))}
 }
}

private val whitespace=Regex("\\s+")
private fun String.searchable()=lowercase().replace('ё','е')
internal fun settingMatches(keywords:String,query:String):Boolean{
 val haystack=keywords.searchable()
 return query.trim().searchable().split(whitespace).all{it in haystack}
}

@Composable private fun Settings(vm:Pocket,drawer:()->Unit){
 var query by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
 var searching by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(false)}
 val close={searching=false;query=""}
 BackHandler(searching){close()}
 val sections=remember(vm,vm.busy,Language.english){
  listOf(
   listOfNotNull(
    Setting(bi("Среда OMP на телефоне обновление","OMP environment device update install")){RuntimeStatus(vm)},
    Setting(bi("Хранилище кеш пакеты Storage cache","Storage cache packages")){Item(R.drawable.ic_hard_drive,bi("Хранилище","Storage")){vm.panel=PocketPanel.Storage}},
    Setting("Collab компьютер удалённо remote bridge"){Item(R.drawable.ic_monitor_smartphone,bi("Компьютеры","Computers")){vm.panel=PocketPanel.Computers}},
    Setting("Активные задачи parallel tasks"){Item(R.drawable.ic_activity,bi("Параллельные задачи","Parallel tasks"),extra=vm.runs.size.toString()){vm.sheet=PocketSheet.Runs}}
   ),
   listOf(
    Setting(bi("Оформление тема палитра акцент цвет шрифт стиль материал стекло фон анимации размер текста светлая тёмная OLED контраст движение Ambient эмбиент пиксели подсветка навигация цветные значки иконки статусы эффекты выбор модели список OpenAI","Appearance theme palette accent style color font glass animation size text light dark OLED contrast motion Ambient navigation icons effects model picker OpenAI")){
     Item(R.drawable.ic_sliders_horizontal,bi("Оформление","Appearance")){vm.panel=PocketPanel.Appearance}
    },
    Setting("Язык Language English Русский"){Item(R.drawable.ic_globe,bi("Язык","Language"),extra=Language.labels[Language.index]){vm.sheet=PocketSheet.Language}},
    Setting(bi("Уведомления оповещения разрешения Android","Notifications alerts Android permission")){NotificationSetting(vm)},
    Setting(bi("Виброотклик вибрация тактильный","Haptics vibration feedback")){Item(R.drawable.ic_vibrate,bi("Виброотклик","Haptics"),toggle=vm.tactile){vm.toggle("touch",!vm.tactile)}}
   ),
   listOf(
    Setting(bi("Агент OMP память правила заметки Magic Words магические слова контекст повторы тетрадь субагенты JavaScript сжатие","OMP agent memory rules notes magic words context retries notebook subagents JavaScript compaction")){
     Item(R.drawable.ic_sparkles,bi("Агент OMP","OMP agent")){vm.panel=PocketPanel.Agent}
    },
    Setting(bi("Поиск в интернете веб search ChatGPT Codex ","Web search internet ChatGPT Codex ")+SearchService.entries.joinToString(" "){it.title}){SearchItem(vm)},
    Setting(bi("Доступ к командам изменения чтение подтверждение вручную ручной авто полный разрешения","Command access permissions edit read approve manual auto full")){
     val full=vm.editing&&vm.approval==Approval.Full
     Item(if(full)R.drawable.ic_alert_triangle else R.drawable.ic_shield_check,bi("Доступ к командам","Command access"),
      tint=if(full)Alarm else Ink,extra=if(vm.editing)vm.approval.label else bi("Чтение","Read only")){vm.sheet=PocketSheet.Access}
    }
   ),
   listOf(
    Setting(bi("Голосовой ввод диктовка микрофон распознавание речи звук TinyASR Telegram RU-IT Android","Voice input dictation microphone speech recognition audio TinyASR Telegram RU-IT Android")){
     Item(R.drawable.ic_mic,stringResource(R.string.voice_title)){vm.sheet=PocketSheet.Voice}
    },
    Setting(bi("Рассуждения пояснения модели","Reasoning model explanations")){
     Item(R.drawable.ic_brain,bi("Рассуждения","Reasoning"),toggle=vm.showThinking){vm.toggle("thinking",!vm.showThinking)}
    },
    Setting(bi("Ход решения действия агента","Activity steps tool calls")){
     Item(R.drawable.ic_list_tree,bi("Раскрывать ход решения","Expand activity"),toggle=vm.showSteps){vm.toggle("steps",!vm.showSteps)}
    },
    Setting("Живые статусы live status"){Item(R.drawable.ic_sparkles,bi("Живые статусы","Live status"),toggle=vm.liveWords){
     vm.liveWords=!vm.liveWords
     vm.prefs.edit().putBoolean("liveWords",vm.liveWords).apply()
    }},
    Setting(bi("Вибрация ответа","Response haptics")){Item(R.drawable.ic_vibrate,bi("Вибрация ответа","Response haptics"),
     extra=responseLevels()[vm.feedback]){vm.sheet=PocketSheet.ResponseHaptics}},
    Setting(bi("Расход токенов","Token usage")){Item(R.drawable.ic_activity,bi("Расход токенов","Token usage"),toggle=vm.showStats){vm.toggle("stats",!vm.showStats)}}
   ),
   listOf(
    Setting(bi("Провайдеры подключения ключ API сервер OAuth аккаунт подписка ","Providers connections API key server OAuth account plan ")+vendors.joinToString(" "){it.name}){
     Item(R.drawable.ic_layers,bi("Провайдеры","Providers"),extra=if(vm.accounts.isEmpty())stringResource(R.string.nav_connect) else vm.accounts.size.toString()){vm.tab=Tabs.Providers}
    },
    Setting(bi("Модель","Model")){Item(R.drawable.ic_brain,bi("Модель","Model"),extra=if(vm.accounts.isEmpty())stringResource(R.string.nav_disconnected) else vm.current?.name?:bi("Выбрать","Choose")){vm.pickModels()}},
    Setting(bi("Каталог моделей","Model catalog")){Item(R.drawable.ic_book_open,bi("Каталог моделей","Model catalog"),extra=vm.models.size.toString()){vm.sheet=PocketSheet.Catalog}}
   ),
   listOf(Setting(bi("Знакомство первая настройка setup","Introduction first setup")){Item(R.drawable.ic_sparkles,bi("Повторить знакомство","Run setup again")){vm.intro.restart()}},
    Setting(bi("О приложении версия лицензии","About version licenses")){Item(R.drawable.ic_info,bi("О приложении","About"),extra=BuildConfig.VERSION_NAME){vm.sheet=PocketSheet.About}})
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
    Round(R.drawable.ic_arrow_left,bi("Закрыть поиск","Close search"),onTap=close)
    Spacer(Modifier.width(10.dp))
    Box(Modifier.weight(1f).focusRequester(focus)){Field(query,bi("Поиск в настройках","Search settings")){query=it}}
    LaunchedEffect(Unit){focus.requestFocus()}
   }
  }else Head(bi("Настройки","Settings"),R.drawable.ic_panel_left,drawer){
   Round(R.drawable.ic_search,bi("Поиск в настройках","Search settings")){searching=true}
  }
  val normal=rememberLazyListState()
  val results=rememberLazyListState()
  LaunchedEffect(query){if(searching)results.requestScrollToItem(0)}
  LazyColumn(Modifier.widthIn(max=640.dp).fillMaxWidth().dockFade(),state=if(searching)results else normal,
   contentPadding=PaddingValues(start=15.dp,end=15.dp,bottom=DockFadeHeight),
   verticalArrangement=Arrangement.spacedBy(13.dp+RowGap)){
   if(filtered.isEmpty())item{Message(bi("Ничего не найдено","No results"))}
   items(filtered,key={it.first().keywords}){section->
    SettingGroup{
     section.forEachIndexed{i,setting->key(setting){
      if(i>0)Rule()
      setting.draw()
     }}
    }
   }
   if(query.isBlank())item{
    Text(bi("Облачная модель получает сообщения и результаты команд. Ключи хранятся на телефоне.","Cloud models receive your messages and command results. Keys stay on this device."),
     fontSize=13.sp,color=Muted,lineHeight=18.sp,modifier=Modifier.padding(horizontal=5.dp,vertical=6.dp))
   }
  }
 }
}

@Composable private fun LanguageSheet(vm:Pocket){
 Sheet(vm,bi("Язык","Language")){
  ChoiceBar(Language.labels,Language.index){Language.select(vm,it)}
 }
}

private fun responseLevels()=listOf(bi("Нет","Off"),bi("Тихая","Soft"),bi("Средняя","Medium"),bi("Сильная","Strong"))

@Composable private fun ResponseHapticsSheet(vm:Pocket){
 Sheet(vm,bi("Вибрация ответа","Response haptics")){
  val view=LocalView.current
  var sample by remember{mutableIntStateOf(0)}
  LaunchedEffect(sample,vm.tactile){
   if(sample==0||!vm.tactile||vm.feedback==0)return@LaunchedEffect
   repeat(3){
    if(!view.isShown||!view.hasWindowFocus())return@LaunchedEffect
    view.replyTick(vm.feedback)
    delay(tickPeriod(16))
   }
  }
  // Suppress the generic selection tick so the preview matches a real reply.
  CompositionLocalProvider(LocalTouch provides false){
   ChoiceBar(responseLevels(),vm.feedback){level->
    vm.feedback=level
    vm.prefs.edit().putInt("answerTouch",level).apply()
    sample++
   }
  }
  if(!vm.tactile)Text(bi("Включите «Виброотклик», чтобы почувствовать вибрацию ответа.",
   "Turn on Haptics to feel response feedback."),Modifier.padding(top=10.dp),color=Muted,fontSize=14.sp)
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
 Sheet(vm,bi("Среда OMP","OMP environment")){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Row(Modifier.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Dot(if(s.ready)Mint else if(s.error.isEmpty())Sky else Alarm,9)
    Text(if(s.active)"${s.label} · ${s.percent}%" else environmentLabel(vm),color=Ink,fontSize=17.sp,fontWeight=Medium)
   }
   if(s.active){
    LinearProgressIndicator(progress={s.percent/100f},modifier=Modifier.fillMaxWidth(),color=Sky,trackColor=Surface2)
    if(s.transferring)Text(s.transferLabel(),Modifier.padding(top=9.dp),color=Muted,fontSize=13.sp,lineHeight=19.sp)
   }
   if(s.error.isNotBlank())SelectionContainer{Text(s.error,color=Alarm,fontSize=13.sp,lineHeight=18.sp)}
   Section(bi("Компоненты","Components"))
   val alpine="Alpine ${image.first?:BuildConfig.ALPINE_VERSION}"
   Text("OMP $version   /   $alpine   /   ${vm.engine.arch.label}\nBash, Git, curl, ripgrep, fd, jq, unzip, tree, diffutils",
    fontSize=14.sp,lineHeight=22.sp,fontFamily=Mono,color=Ink)
   Spacer(Modifier.height(14.dp))
   val size=image.second?.let{stringResource(R.string.nav_runtime_size,android.text.format.Formatter.formatShortFileSize(vm.ctx,it))}
   if(size!=null||!s.active&&s.error.isBlank())Text(size?:bi("Первый запуск требует подключения к интернету.","The first installation requires internet access."),color=Muted,fontSize=14.sp,lineHeight=20.sp)
   Spacer(Modifier.height(20.dp))
   if(s.ready)UpdateControls(vm)
   var reset by remember{mutableStateOf(false)}
   val action=when{
    s.ready->bi("Переустановить среду","Reinstall environment")
    s.error.isNotEmpty()->bi("Повторить","Retry")
    else->bi("Скачать и установить","Download and install")
   }
   if(!s.active)Primary(action,enabled=!vm.busy&&!vm.oauth.busy&&!vm.engine.updates.busy&&!vm.engine.packagesBusy,background=Surface2,fg=Ink){
    if(s.ready)reset=true else vm.prepare(true)
   }
   if(reset)Confirm(bi("Переустановить среду?","Reinstall environment?"),
    bi("Версия OMP и дополнительные пакеты будут сброшены. Проекты и чаты останутся.",
       "The OMP version and add-ons will reset. Projects and chats will be kept."),
    bi("Переустановить","Reinstall"),{reset=false}){reset=false;vm.prepare(true)}
  }
 }
}
@Composable fun About(vm:Pocket){
 var content by remember{mutableStateOf("")}
 Sheet(vm,"OMP Bivak"){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Wordmark(Modifier.width(106.dp).padding(vertical=17.dp))
   Text("Android  ·  "+BuildConfig.VERSION_NAME,color=Muted,fontSize=14.sp)
   Text(bi("Независимый клиент Oh My Pi с локальным запуском агента. Поставщик модели выбирается отдельно.","An independent Oh My Pi client for local and remote sessions. Connect a model provider separately."),color=Ink,fontSize=15.sp,lineHeight=21.sp,modifier=Modifier.padding(vertical=14.dp))
   Section(bi("Компоненты и лицензии","Components and licenses"))
   val list=remember{vm.ctx.assets.list("notices").orEmpty()}
   if(content.isEmpty())list.forEach{n->Item(R.drawable.ic_file_text,n.substringBeforeLast(".")){content=n}}
   else{
    TextButton({content=""}){Text(bi("К списку","Back to list"))}
    SelectionContainer{Text(remember(content){vm.ctx.assets.open("notices/"+content).bufferedReader().use{it.readText()}},fontFamily=Mono,fontSize=12.sp,lineHeight=16.sp,color=Muted)}
   }
  }
 }
}
@Composable fun Catalog(vm:Pocket){
 var search by remember{mutableStateOf("")}
 val term=search.trim()
 val models=remember(term,vm.models){vm.models.filter{it.key.contains(term,true)||it.name.contains(term,true)||vendor(it.source).matchesProvider(term)}}
 Sheet(vm,bi("Каталог моделей","Model catalog")){
  Field(search,bi("Название или ID","Name or ID"),R.drawable.ic_search){search=it}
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
