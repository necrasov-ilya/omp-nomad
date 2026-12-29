@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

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

@Composable fun Message(title:String,body:String){
 Column(Modifier.fillMaxWidth().padding(20.dp,28.dp),horizontalAlignment=Alignment.CenterHorizontally){
  Text(title,color=Ink,fontSize=18.sp,fontWeight=Bold,textAlign=TextAlign.Center)
  Text(body,Modifier.padding(top=6.dp),color=Muted,fontSize=14.sp,lineHeight=20.sp,textAlign=TextAlign.Center)
 }
}
@Composable fun Confirm(title:String,text:String,action:String,cancel:()->Unit,ok:()->Unit){
 AlertDialog(onDismissRequest=cancel,title={Text(title,fontSize=20.sp)},text={Text(text,fontSize=15.sp,color=Muted)},
  confirmButton={TextButton(ok){Text(action,color=Alarm)}},dismissButton={TextButton(cancel){Text("Отмена")}},containerColor=Panel)
}
@Composable fun Root(vm:Pocket){
 CompositionLocalProvider(LocalTouch provides vm.tactile){
 val drawer=rememberDrawerState(DrawerValue.Closed)
 val scope=rememberCoroutineScope()
 val keyboard=LocalSoftwareKeyboardController.current
 val focus=LocalFocusManager.current
 val open:()->Unit={keyboard?.hide();focus.clearFocus();scope.launch{drawer.open()};Unit}
 val close:()->Unit={scope.launch{drawer.close()};Unit}
 val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{u->vm.attach(u)}}
 val photo=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{u->vm.attach(u)}}
 val speech=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){res->
  val voice=res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
  if(!voice.isNullOrBlank())vm.updateDraft((vm.draft+" "+voice).trim())
 }
 val dictate:()->Unit={
  runCatching {speech.launch(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))}
    .onFailure{vm.toast("Голосовой ввод недоступен. Можно использовать микрофон клавиатуры.")};Unit
 }
 val importer:()->Unit={pick.launch(arrayOf("*/*"))}
 val visibleIme=WindowInsets.ime.getBottom(LocalDensity.current)>0
 BackHandler(vm.panel!=""||vm.tab!=0||vm.filter.isNotEmpty()||drawer.isOpen){
  when{
   drawer.isOpen->close()
   vm.panel.isNotEmpty()->vm.panel=""
   vm.tab==3&&vm.projectPage!=null->vm.projectPage=null
   vm.filter.isNotEmpty()->vm.filter=""
   else->vm.tab=0
  }
 }
 Surface(Modifier.fillMaxSize(),color=Ground){
 ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=vm.sheet.isEmpty(),scrimColor=Color.Black.copy(.48f),drawerContent={Drawer(vm,close)}){
  PageBackground{
   // The appearance panel draws to the edge and reserves the last inset inside its scroll area.
   val safe=WindowInsets.safeDrawing
   val bounds=if(vm.panel=="appearance")safe.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top) else safe
   Box(Modifier.fillMaxSize().windowInsetsPadding(bounds)){
    PocketScaffold(vm,!visibleIme&&vm.panel.isEmpty()){panel,tab->
    when{
     panel=="appearance"->AppearancePanel(vm)
     panel=="agent"->AgentSettings(vm)
     panel=="files"->FilesPage(vm,importer)
     tab==1->Providers(vm,open)
     tab==2->Settings(vm,open)
     tab==3->Projects(vm,open)
     else->Chat(vm,open,dictate)
    }
    }
   }
  }
 }
 }
 key(vm.sheet){
 when(vm.sheet){
  "models"->Models(vm)
  "runs"->RunSheet(vm)
  "project"->ProjectEditor(vm)
  "access"->AccessSheet(vm)
  "search"->SearchSheet(vm)
  "shortcuts"->AgentShortcuts(vm)
  "forgetMemory"->Confirm("Очистить память OMP?","Сохранённые в Mnemopi записи этой папки будут удалены. Сообщения и контекст в существующих чатах останутся.","Очистить",{vm.sheet=""}){vm.clearMemory()}
  "connection"->ConnectionSheet(vm)
  "runtime"->RuntimeSheet(vm)
  "add"->Sheet(vm,""){
   Column(Modifier.verticalScroll(rememberScrollState())){
    SearchItem(vm)
    Item(R.drawable.ic_zap,"Команды и Magic Words",arrow=false){vm.sheet="shortcuts"}
    if(vm.editing&&vm.approval==Approval.Full){
     Item(R.drawable.ic_alert_triangle,"Полный доступ","Команды и изменения без подтверждения",tint=Alarm){vm.sheet="access"}
    }else Item(R.drawable.ic_shield_check,"Доступ к командам",extra=if(vm.editing)vm.approval.label else "Чтение"){vm.sheet="access"}
    Item(R.drawable.ic_image,"Фото",arrow=false){vm.sheet="";photo.launch(arrayOf("image/*"))}
    Item(R.drawable.ic_paperclip,"Файлы",arrow=false){vm.sheet="";importer()}
    Item(R.drawable.ic_folder_open,"Файлы проекта",arrow=false){vm.sheet="";vm.panel="files"}
    Item(R.drawable.ic_layers,"Провайдеры",arrow=false){vm.sheet="";vm.tab=1}
   }
  }
  "menu"->ChatMenu(vm)
  "rename"->Rename(vm)
  "steps"->Steps(vm)
  "file"->FilePreview(vm)
  "about"->About(vm)
  "catalog"->Catalog(vm)
 }
 }
 vm.pendingDelete?.let{d->
  val details=if(d.projectId==null)"История и локальные файлы будут удалены." else "Общие файлы проекта сохранятся."
  Confirm("Удалить чат?","«${d.pretty}». $details","Удалить",{vm.pendingDelete=null}){vm.pendingDelete=null;vm.remove(d)}
 }
 if(vm.tab==0&&vm.panel.isEmpty()&&vm.sheet.isEmpty()&&!drawer.isOpen&&vm.activeRun?.deferred==false){
  vm.pending?.let{j->key(vm.active.id,j){RequestSheet(vm,j)}}
 }
 }
}
@Composable private fun Drawer(vm:Pocket,close:()->Unit){
 var query by remember{mutableStateOf("")}
 var search by remember{mutableStateOf(false)}
 ModalDrawerSheet(Modifier.fillMaxWidth(.86f).widthIn(max=386.dp),drawerContainerColor=Panel,drawerShape=RoundedCornerShape(topEnd=26.dp,bottomEnd=26.dp)){
  Column(Modifier.padding(horizontal=14.dp).fillMaxSize()){
   Spacer(Modifier.height(13.dp))
   destinations.forEach{dest->
    Row(Modifier.fillMaxWidth().padding(vertical=1.dp).clip(rounded(25)).background(if(vm.tab==dest.tab&&vm.panel=="")Surface2 else Color.Transparent)
     .clickable(onClick=touch{vm.tab=dest.tab;vm.projectPage=null;vm.panel="";close()}).padding(horizontal=14.dp).heightIn(min=48.dp),
      verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(17.dp)){
     Glyph(dest.icon);Text(dest.title,fontSize=16.sp,fontWeight=Medium,color=Ink)
    }
   }
   HorizontalDivider(Modifier.padding(vertical=15.dp,horizontal=9.dp),color=LineColor)
   if(search)Field(query,"Поиск в истории",R.drawable.ic_search){query=it}
   val chats=vm.chats.filter{c->c.pretty.contains(query,true)||c.lines.any{it.body.contains(query,true)}}
   LazyColumn(Modifier.weight(1f)){
    for(pinned in listOf(true,false)){
     val group=chats.filter{it.pinned==pinned}
     if(group.isNotEmpty()){
      item{Text(if(pinned)"Закреплённое" else "Чаты",fontWeight=Medium,color=Ink,fontSize=15.sp,modifier=Modifier.padding(13.dp,13.dp))}
      items(group,key={it.id}){chat->
       Row(Modifier.fillMaxWidth().clip(rounded(16)).background(if(vm.active.id==chat.id)Surface2 else Color.Transparent)
        .combinedClickable(onClick={vm.open(chat);close()},onLongClick={if(!vm.importing){vm.open(chat);close();vm.sheet="menu"}})
        .heightIn(min=48.dp).padding(12.dp,5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
         if(chat.pinned)Glyph(R.drawable.ic_pin,Muted,17)
         Column(Modifier.weight(1f)){
          Text(chat.pretty,color=Ink,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
          vm.projects.find{it.id==chat.projectId}?.let{Text(it.name,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
         }
         vm.runs[chat.id]?.let{RunIndicator(it)}
       }
      }
     }
    }
    if(chats.isEmpty())item{Text(if(search)"Совпадений нет" else "Здесь появятся ваши чаты",color=Quiet,fontSize=14.sp,modifier=Modifier.padding(14.dp))}
   }
   Row(Modifier.fillMaxWidth().padding(bottom=12.dp,top=8.dp),verticalAlignment=Alignment.CenterVertically){
    Row(Modifier.clip(CircleShape).background(Blue).clickable(onClick=touch{vm.newChat();close()}).padding(horizontal=14.dp).height(49.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Glyph(R.drawable.ic_square_pen,OnBlue,19);Text("Новый чат",color=OnBlue,fontWeight=Medium,fontSize=14.sp)
    }
    Spacer(Modifier.weight(1f))
    Round(R.drawable.ic_search,"Найти чат"){search=!search;query=""}
   }
  }
 }
}

@Composable private fun RuntimeStatus(vm:Pocket){
 val s=vm.setup
 val status=when{
  s.error.isNotBlank()->Alarm
  !s.ready||vm.busy||vm.engine.updates.busy->Color(0xFFFF982E)
  else->Mint
 }
 val label=when{
  vm.engine.updates.busy->"Обновление"
  vm.busy->vm.busyLabel
  else->s.label
 }
 Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=touch{vm.sheet="runtime"})
  .semantics{stateDescription=label}.padding(horizontal=16.dp,vertical=18.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Wordmark(Modifier.width(75.dp))
  Dot(status,8)
  Spacer(Modifier.weight(1f))
  Text("Среда OMP",fontSize=14.sp,color=Muted)
  Glyph(R.drawable.ic_chevron_right,Muted,17)
 }
}

private class Setting(val keywords:String,val draw:@Composable ()->Unit)

@Composable private fun Settings(vm:Pocket,drawer:()->Unit){
 var query by remember{mutableStateOf("")}
 var searching by remember{mutableStateOf(false)}
 val close={searching=false;query=""}
 BackHandler(searching){close()}
 val sections=remember(vm,vm.busy){
  listOf(
   listOfNotNull(
    Setting("Среда OMP на телефоне обновление"){RuntimeStatus(vm)},
    if(vm.busy)Setting("Активные задачи"){Item(R.drawable.ic_activity,"Активные задачи",extra="${vm.runs.size}/$RunLimit"){vm.sheet="runs"}} else null
   ),
   listOf(
    Setting("Оформление тема палитра акцент шрифт стиль материал стекло фон анимации размер текста"){
     Item(R.drawable.ic_sliders_horizontal,"Оформление"){vm.panel="appearance"}
    },
    Setting("Уведомления"){
     val manager=vm.ctx.getSystemService(android.app.NotificationManager::class.java)
     Item(R.drawable.ic_clock,"Уведомления",extra=if(manager.areNotificationsEnabled())"Включены" else "Выключены"){
      vm.ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,vm.ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
     }
    },
    Setting("Виброотклик"){Item(R.drawable.ic_vibrate,"Виброотклик",toggle=vm.tactile){vm.toggle("touch",!vm.tactile)}}
   ),
   listOf(
    Setting("Агент OMP память правила Magic Words контекст субагенты"){
     Item(R.drawable.ic_sparkles,"Агент OMP","Память, правила и Magic Words"){vm.panel="agent"}
    },
    Setting("Поиск в интернете веб search ChatGPT Codex Exa DuckDuckGo Parallel Firecrawl Brave Tavily Kagi"){SearchItem(vm)},
    Setting("Доступ к командам изменения подтверждение ручной авто полный"){
     Item(R.drawable.ic_shield_check,"Доступ к командам",extra=if(vm.editing)vm.approval.label else "Чтение"){vm.sheet="access"}
    }
   ),
   listOf(
    Setting("Рассуждения пояснения модели"){
     Item(R.drawable.ic_brain,"Рассуждения","Показывать и сохранять пояснения модели в новых ответах",toggle=vm.showThinking){vm.toggle("thinking",!vm.showThinking)}
    },
    Setting("Ход решения действия агента"){
     Item(R.drawable.ic_list_tree,"Ход решения","Раскрывать шаги в истории чата",toggle=vm.showSteps){vm.toggle("steps",!vm.showSteps)}
    },
    Setting("Расход токенов"){Item(R.drawable.ic_activity,"Расход токенов",toggle=vm.showStats){vm.toggle("stats",!vm.showStats)}}
   ),
   listOf(
    Setting("Файлы проекта"){Item(R.drawable.ic_folder_open,"Файлы проекта",vm.project?.name?:vm.active.pretty){vm.panel="files"}},
    Setting("Провайдеры подключения"){Item(R.drawable.ic_layers,"Провайдеры",extra=vm.accounts.size.toString()){vm.tab=1}},
    Setting("Модель"){Item(R.drawable.ic_brain,"Модель",extra=vm.current?.name?:"Выбрать"){vm.pickModels()}},
    Setting("Каталог моделей"){Item(R.drawable.ic_book_open,"Каталог моделей",extra=vm.models.size.toString()){vm.sheet="catalog"}}
   ),
   listOf(Setting("О приложении версия лицензии"){Item(R.drawable.ic_info,"О приложении",extra=BuildConfig.VERSION_NAME){vm.sheet="about"}})
  )
 }
 val filtered=remember(query,sections){
  val word=query.trim()
  if(word.isEmpty())sections else sections.mapNotNull{group->group.filter{it.keywords.contains(word,true)}.ifEmpty{null}}
 }
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Row(Modifier.fillMaxWidth().padding(18.dp,9.dp),verticalAlignment=Alignment.CenterVertically){
   if(searching){
    val focus=remember{FocusRequester()}
    Round(R.drawable.ic_arrow_left,"Закрыть поиск",onTap=close)
    Spacer(Modifier.width(10.dp))
    Box(Modifier.weight(1f).focusRequester(focus)){Field(query,"Поиск в настройках"){query=it}}
    LaunchedEffect(Unit){focus.requestFocus()}
   }else{
    Round(R.drawable.ic_align_left,"Меню",onTap=drawer)
    Text("Настройки",Modifier.weight(1f).semantics{heading()},textAlign=TextAlign.Center,fontSize=18.sp,fontWeight=Medium,color=Ink)
    Round(R.drawable.ic_search,"Поиск в настройках"){searching=true}
   }
  }
  val normal=rememberScrollState()
  val results=rememberScrollState()
  LaunchedEffect(query){results.scrollTo(0)}
  Column(Modifier.widthIn(max=640.dp).fillMaxWidth().verticalScroll(if(searching)results else normal).padding(18.dp,8.dp),
   verticalArrangement=Arrangement.spacedBy(14.dp+RowGap)){
   if(filtered.isEmpty())Message("Ничего не найдено","Попробуйте другое слово")
   filtered.forEach{section->
    Group{
     section.forEachIndexed{i,setting->key(setting){
      if(i>0)Rule()
      setting.draw()
     }}
    }
   }
   if(query.isBlank())Text("Ключи хранятся на телефоне. Облачная модель получает сообщения и результаты вызванных ею инструментов. Разрешайте команды только в доверенных проектах.",
    fontSize=13.sp,color=Muted,lineHeight=18.sp,modifier=Modifier.padding(horizontal=5.dp,vertical=6.dp))
  }
 }
}

@Composable fun RuntimeSheet(vm:Pocket){
 val s=vm.setup
 Sheet(vm,"Среда OMP"){
  Column(Modifier.verticalScroll(rememberScrollState())){
   Row(Modifier.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
    Dot(if(s.ready)Mint else if(s.error.isEmpty())Sky else Alarm,9)
    Text(if(vm.busy)vm.busyLabel else s.label,color=Ink,fontSize=17.sp,fontWeight=Medium)
   }
   if(!s.ready && s.error.isBlank())LinearProgressIndicator(progress={s.percent/100f},modifier=Modifier.fillMaxWidth())
   if(s.error.isNotBlank())SelectionContainer{Text(s.error,color=Alarm,fontSize=13.sp,lineHeight=18.sp)}
   Section("Компоненты")
   Text("OMP ${vm.engine.ompVersion}   /   Alpine 3.24.2   /   ${vm.engine.arch.label}\nBash, Git и curl",fontSize=14.sp,lineHeight=22.sp,fontFamily=Mono,color=Ink)
   Spacer(Modifier.height(14.dp))
   Text("Образ занимает около 386 МБ после распаковки. После задачи OMP завершает работу. История и файлы остаются на устройстве.",color=Muted,fontSize=14.sp,lineHeight=20.sp)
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
 val models=remember(search,vm.models){vm.models.filter{it.key.contains(search,true)||it.name.contains(search,true)||vendor(it.source).matchesProvider(search)}}
 Sheet(vm,"Каталог моделей"){
  Field(search,"Название или ID",R.drawable.ic_search){search=it}
  Text(nameFor(models.size),color=Muted,fontSize=13.sp,modifier=Modifier.padding(vertical=13.dp))
  LazyColumn(Modifier.heightIn(max=(LocalConfiguration.current.screenHeightDp*.59).dp)){
   items(models,key={it.key}){m->
    val v=vendor(m.source)
    Row(Modifier.fillMaxWidth().clip(rounded(16)).clickable(onClick=touch{if(v.id in vm.accounts)vm.select(m,"inherit")else vm.prefsFor(v)}).padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
     Brand(v,38)
     Column(Modifier.weight(1f)){
      Text(m.name,fontSize=15.sp,color=Ink,maxLines=2,overflow=TextOverflow.Ellipsis)
      Text(v.name+"  ·  "+m.detail,fontSize=12.sp,lineHeight=16.sp,color=Muted)
     }
     Round(R.drawable.ic_star,"Избранное",Color.Transparent,if(m.key in vm.favourites)Color(0xFFFFCF78) else Quiet,40,18){vm.favorite(m)}
    }
   }
  }
 }
}
