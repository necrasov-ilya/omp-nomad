@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

private const val GoId="opencode-go"
private const val ZenId="opencode-zen"
private val openCodeIds=listOf(GoId,ZenId)
private val openCodePlans=listOf("Go","Кредиты")
private val providerOrder=connectionVendors.sortedByDescending{it.id in openCodeIds}
private val routesByVendor=loginRoutes.groupBy{it.baseId}

internal fun Vendor.matchesProvider(word:String):Boolean=
 name.contains(word,true)||id.contains(word,true)||routesByVendor[id].orEmpty().any{
  it.title.contains(word,true)||it.providerId.contains(word,true)||"OAuth".contains(word,true)
 }||when(id){
  GoId->"OpenCode Подписка Go".contains(word,true)
  ZenId->"OpenCode Кредиты API".contains(word,true)||"OpenCode Console".contains(word,true)||"credits".contains(word,true)
  else->false
 }

private fun Vendor.tileColor()=when(loginBySource[id]?.baseId?:id){
 in openCodeIds->Color(0xFF92A8FF)
 "openai"->Color(0xFF53E3AC)
 "anthropic"->Color(0xFFFF8968)
 "google"->Color(0xFFFFD659)
 "deepseek"->Color(0xFF2454DF)
 "openrouter"->Color(0xFFC29CFF)
 "moonshot"->Color(0xFF54D4FF)
 "zai"->Color(0xFF6735CF)
 "mistral"->Color(0xFFFFA339)
 "xai"->Color(0xFFFF91BB)
 customVendor.id->Color(0xFFC4ED65)
 else->tint
}

@Composable private fun ProviderHeading(title:String,count:Int){
 FlowRow(Modifier.fillMaxWidth().padding(top=21.dp,bottom=12.dp,start=3.dp,end=3.dp),
  horizontalArrangement=Arrangement.SpaceBetween){
  Text(title,color=Ink,fontSize=17.sp,fontWeight=Bold)
  if(count>0)Text(nameFor(count),Modifier.padding(top=3.dp),color=Quiet,fontSize=13.sp)
 }
}

@Composable private fun ProviderTile(v:Vendor,detail:String,wide:Boolean,modifier:Modifier,
 active:Boolean=false,settings:(()->Unit)?=null,open:()->Unit){
 val brand=v.tileColor()
 val light=Ground.luminance()>.5f
 val look=LocalLook.current
 val glass=look.finish==Finish.GLASS&&!look.highContrast
 // Keep glass text on the same side of the contrast range as the wallpaper.
 // A bright brand with black lettering would become unreadable on a clear dark lens.
 val bg=when{
  light->lerp(Color.White,brand,if(settings==null).17f else .34f)
  settings==null->lerp(Color(0xFF101116),brand,.275f)
  glass||look.highContrast->lerp(Color(0xFF101116),brand,.42f)
  else->brand
 }
 val fg=when{
  light&&look.highContrast->Color.Black
  light->lerp(Color(0xFF10121B),brand,.14f)
  bg.luminance()<=.179f->Color.White
  else->Color.Black
 }
 val logo=when{
  look.highContrast->fg
  light->lerp(Color(0xFF10121B),brand,.40f)
  glass->lerp(Color.White,brand,.40f)
  else->fg
 }
 val title=if(settings==null&&v.id in openCodeIds)"OpenCode" else v.name
 val tile=modifier.pane(bg,22)
  .clickable(role=Role.Button,onClickLabel=if(settings==null)"Подключить" else "Выбрать модель",onClick=touch(open))
  .padding(start=15.dp,end=if(settings==null)15.dp else 5.dp,top=15.dp,bottom=15.dp)
 @Composable fun Labels(mod:Modifier){
  Column(mod){
   Text(title,color=fg,fontWeight=Bold,fontSize=16.5.sp,lineHeight=21.sp)
   Spacer(Modifier.height(3.dp))
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
    if(active)Glyph(R.drawable.ic_check,fg,16,"Выбрана")
    Text(detail,color=fg,fontSize=13.5.sp,lineHeight=18.sp)
   }
  }
 }
 if(wide){
  Row(tile,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
   Glyph(v.icon,logo,36)
   Labels(Modifier.weight(1f))
   if(settings==null)Glyph(R.drawable.ic_plus,fg,22)
   else Round(R.drawable.ic_pencil,"Настроить "+v.name,Color.Transparent,fg,48,21,settings)
  }
 }else{
  Column(tile){
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    Glyph(v.icon,logo,35)
    Spacer(Modifier.weight(1f))
    Glyph(R.drawable.ic_plus,fg,22)
   }
   Spacer(Modifier.height(18.dp))
   Labels(Modifier.fillMaxWidth())
  }
 }
}

@Composable fun Providers(vm:Pocket,drawer:()->Unit){
 var query by remember{mutableStateOf("")}
 val word=query.trim()
 val groups=remember(vm.models){vm.models.groupBy{it.source}}
 val current=remember(vm.chosen,vm.models){vm.current}
 val (saved,available)=remember(word,vm.accounts,vm.models){
  providerOrder.filter{v->(v.id !in loginBySource||v.id in vm.accounts)&&(
   word.isEmpty()||v.matchesProvider(word)||v.sub.contains(word,true)||
   groups[v.id].orEmpty().any{it.id.contains(word,true)||it.name.contains(word,true)})
  }.partition{it.id in vm.accounts}
 }
 val columns=if(LocalConfiguration.current.screenWidthDp>=312*LocalDensity.current.fontScale)2 else 1
 val rows=remember(available,columns){
  available.distinctBy{if(it.id in openCodeIds)GoId else it.id}.chunked(columns)
 }
 val both=available.count{it.id in openCodeIds}==2
 Column(Modifier.fillMaxSize()){
  Head("Провайдеры",R.drawable.ic_panel_left,drawer){ Round(R.drawable.ic_plus,"Свой сервер"){vm.prefsFor(customVendor)} }
  LazyColumn(Modifier.fillMaxWidth().dockFade(),contentPadding=PaddingValues(start=17.dp,end=17.dp,bottom=DockFadeHeight)){
   item{
    Field(query,"Поиск по названию или модели",R.drawable.ic_search){query=it}
   }
   if(saved.isEmpty()&&available.isEmpty())item{Message("Ничего не найдено")}
   if(saved.isNotEmpty()){
    item{ProviderHeading("Мои подключения",saved.sumOf{groups[it.id].orEmpty().size})}
    items(saved,key={"saved."+it.id}){v->
     val model=current?.takeIf{it.source==v.id}
     ProviderTile(v,model?.name?:nameFor(groups[v.id].orEmpty().size),true,Modifier.fillMaxWidth().padding(bottom=11.dp),
      active=model!=null,settings={vm.prefsFor(v)}){vm.pickModels(v.id)}
    }
   }
   if(available.isNotEmpty()){
    item{ProviderHeading("Каталог",available.sumOf{groups[it.id].orEmpty().size})}
    items(rows,key={"catalog."+it.first().id}){row->
     Row(Modifier.fillMaxWidth().padding(bottom=11.dp),horizontalArrangement=Arrangement.spacedBy(11.dp)){
      row.forEach{v->
       val detail=when{
        both&&v.id in openCodeIds->"Go и кредиты"
        v.id==GoId->"Подписка Go"
        v.id==ZenId->"Кредиты API"
        v==customVendor->v.sub
        v.id=="openai"->"API и ChatGPT"
        v.id=="nanogpt"->"API и Pro"
        v.id=="moonshot"->"API и Kimi Code"
        v.id in routesByVendor->"API и OAuth"
        else->nameFor(groups[v.id].orEmpty().size)
       }
       ProviderTile(v,detail,row.size==1,Modifier.weight(1f)){vm.prefsFor(v)}
      }
     }
    }
   }
   item{
    Text("Доступ к моделям зависит от тарифа. Чтобы добавить другой способ входа, откройте настройки подключения.",color=Quiet,fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.padding(5.dp,6.dp))
   }
  }
 }
}

private fun Vendor.keyHint()=when(id){
 GoId->"Нужен ключ из OpenCode Console с активной подпиской Go. Если включено «Use balance», после исчерпания лимита расходуются кредиты."
 ZenId->"В OpenCode Console (ранее Zen) платные запросы списывают кредиты с баланса. Бесплатные чат-модели доступны только в приложении OpenCode."
 "openai"->"Используйте ключ OpenAI Platform. API оплачивается отдельно от подписки ChatGPT."
 "anthropic"->"Нужен ключ из Claude Console. Подписка Claude Pro или Max не заменяет ключ API."
 "google"->"Используйте ключ Gemini API из Google AI Studio. Это подключение не использует Vertex AI."
 "moonshot"->"Нужен ключ Moonshot Platform. У Kimi Code другие ключи."
 "zai"->"Это подключение для GLM Coding Plan. Используйте ключ API из кабинета Z.ai."
 "xai"->"Нужен ключ API из xAI Console. Подписка SuperGrok подключается отдельно от API."
 "openrouter"->"Введите ключ OpenRouter, а не ключ разработчика модели."
 "nanogpt"->"Без подписки токены оплачиваются с баланса. Чтобы тратить только лимит Pro, выберите Subscription only в настройках ключа. Фильтр меняет лишь список моделей."
 "chutes"->"Создайте ключ в Account → Access и разрешите вызов моделей."
 "venice"->"Создайте ключ для генерации в настройках API Venice. Проверьте лимит расходов ключа."
 "deepinfra"->"Вставьте ключ из раздела API Keys в панели DeepInfra."
 "together"->"Используйте ключ проекта Together AI, с которого будут списываться средства."
 customVendor.id->"Если сервер не требует ключа, оставьте поле пустым."
 else->"Вставьте ключ из кабинета $name без префикса Bearer."
}

@Composable private fun TokenField(label:String,value:String,modifier:Modifier,change:(String)->Unit){
 Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)){
  Text(label,color=Muted,fontSize=13.sp,lineHeight=18.sp)
  BasicTextField(value,change,Modifier.fillMaxWidth().pane(Surface2,18)
   .semantics{contentDescription=label}.heightIn(min=48.dp).padding(horizontal=14.dp,vertical=13.dp),
   singleLine=true,textStyle=LocalTextStyle.current.copy(color=Ink,fontSize=16.sp,lineHeight=22.sp),
   cursorBrush=SolidColor(Sky),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
 }
}

@Composable fun ConnectionSheet(vm:Pocket){
 val v=vm.picked
 val custom=v==customVendor
 val has=v.id in vm.accounts
 val plan=openCodeIds.indexOf(v.id)
 val route=loginBySource[v.id]
 val baseId=route?.baseId?:v.id
 val methods=routesByVendor[baseId].orEmpty()
 val count=remember(vm.models,v.id){vm.models.count{it.source==v.id}}
 var saving by remember{mutableStateOf(false)}
 Sheet(vm,if(has)"Подключение" else "Новый провайдер",close={
  if(!saving)vm.sheet=PocketSheet.None
 }){
  val keyboard=LocalSoftwareKeyboardController.current
  val focus=LocalFocusManager.current
  Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=6.dp)){
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp),modifier=Modifier.padding(vertical=8.dp)){
    Brand(v,51)
    Column(Modifier.weight(1f)){
     Text(v.name,color=Ink,fontWeight=Bold,fontSize=21.sp,lineHeight=26.sp)
     Text(when{
      custom->"Совместимый с OpenAI сервер"
      route!=null&&!has->"Вход через OMP"
      else->nameFor(count)+" в каталоге"
     },color=Muted,fontSize=14.sp)
    }
   }
   if(plan>=0||methods.isNotEmpty()){
    Spacer(Modifier.height(8.dp))
    val labels=if(plan>=0)openCodePlans else listOf("Ключ API")+methods.map{it.label}
    val index=if(plan>=0)plan else if(route==null)0 else methods.indexOf(route)+1
    ChoiceBar(labels,index){next->
     if(!saving&&!vm.oauth.busy&&next!=index){
      focus.clearFocus()
      keyboard?.hide()
      val source=when{plan>=0->openCodeIds[next];next==0->baseId;else->methods[next-1].id}
      vm.prefsFor(vendor(source))
     }
    }
   }
   if(route!=null){
    key(route.id){BrowserLogin(vm,route,has)}
    return@Column
   }
   // Меняем вместе с провайдером и черновик ключа, и состояние показа пароля внутри Field.
   key(v.id){
    var secret by remember{mutableStateOf("")}
    var proOnly by remember{mutableStateOf(v.id=="nanogpt"&&vm.nanoProOnly)}
    var url by remember{mutableStateOf(if(custom&&has)vm.server else "")}
    var ids by remember{mutableStateOf(if(custom&&has)vm.customIds.joinToString("\n") else "")}
    val initial=remember{if(custom&&has)vm.customLimits else ServerLimits()}
    var window by remember{mutableStateOf(initial.contextWindow.toString())}
    var reply by remember{mutableStateOf(initial.maxTokens.toString())}
    val limits=remember(window,reply){ServerLimits.parse(window,reply)}
    var error by remember{mutableStateOf("")}
    var remove by remember{mutableStateOf(false)}
    val base=url.trim().trimEnd('/')
    val keep=remember(has){has&&vm.vault.has(v.id)}&&(!custom||base==vm.server)
    fun submit(forget:Boolean){
     if(saving||vm.busy||vm.picked!=v)return
     if(custom&&!forget&&limits==null)return
     saving=true
     error=""
     keyboard?.hide()
     val models=if(custom&&!forget)ids.lines().flatMap{it.split(",")}.map{it.trim()}.filter{it.isNotBlank()}.distinct() else emptyList()
     vm.saveProvider(v,if(forget)"" else secret.trim(),base,models,forget,limits?:initial,proOnly){
      saving=false
      error=it.orEmpty()
     }
    }
    if(custom){
     Section("Базовый адрес API")
     Field(url,"http://192.168.1.10:8080/v1",R.drawable.ic_globe){url=it}
     Section("ID моделей, по одному в строке")
     Field(ids,"model-id",lines=3){ids=it}
     Section(stringResource(R.string.server_tokens))
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Bottom){
      TokenField(stringResource(R.string.server_context),window,Modifier.weight(1f)){window=it}
      TokenField(stringResource(R.string.server_reply),reply,Modifier.weight(1f)){reply=it}
     }
     Text(stringResource(if(limits==null)R.string.server_limits_invalid else R.string.server_limits_hint),
      Modifier.padding(horizontal=5.dp,vertical=8.dp),fontSize=13.sp,lineHeight=18.sp,color=if(limits==null)Alarm else Muted)
     if(limits!=ServerLimits())TextButton({
      val defaults=ServerLimits()
      window=defaults.contextWindow.toString();reply=defaults.maxTokens.toString()
     }){Text(stringResource(R.string.server_limits_reset),color=Sky)}
    }
    if(v.id=="nanogpt"){
     Section("Модели NanoGPT")
     ChoiceBar(listOf("Все модели","Только Pro"),if(proOnly)1 else 0){
      if(!saving){proOnly=it==1;error=""}
     }
    }
    if(methods.isEmpty())Section(if(custom)"Ключ API, если требуется" else "Ключ API")
    else Spacer(Modifier.height(16.dp))
    Field(secret,if(keep)"••••••••  Сохранён" else if(custom)"Без ключа" else "Введите ключ API",R.drawable.ic_key_round,true){if(!saving)secret=it}
    val hint=if(custom&&base.startsWith("http://"))"HTTP без шифрования. Используйте только свою доверенную локальную сеть." else v.keyHint()
    v.keyPage?.let{address->
     val uri=LocalUriHandler.current
     TextButton(onClick=touch{
      runCatching{uri.openUri(address)}.onFailure{vm.toast("Не удалось открыть браузер")}
     },enabled=!saving){
      Glyph(R.drawable.ic_external_link,Sky,17)
      Spacer(Modifier.width(8.dp))
      Text("Получить ключ",color=Sky)
     }
    }
    Text(hint,Modifier.padding(start=5.dp,end=5.dp,top=if(v.keyPage==null)12.dp else 0.dp,bottom=12.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(start=5.dp,bottom=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Glyph(R.drawable.ic_lock_keyhole,Mint,15)
     Text("Ключ шифруется на устройстве",color=Muted,fontSize=13.sp)
    }
    if(error.isNotBlank())Text(error,color=Alarm,modifier=Modifier.padding(bottom=12.dp),fontSize=14.sp)
    val enabled=!saving&&!vm.busy
    val action=when{
     saving->"Сохранение…"
     proOnly&&keep&&secret.isBlank()->"Обновить список Pro"
     LocalDensity.current.fontScale>1.3f->"Сохранить"
     else->"Сохранить и выбрать модель"
    }
    Primary(action,enabled&&(if(custom)limits!=null else secret.isNotBlank()||keep)){submit(false)}
    if(has) TextButton({remove=true},Modifier.fillMaxWidth(),enabled=enabled){Text("Отключить провайдера",color=if(enabled)Alarm else Quiet)}
    if(vm.busy)Text("Дождитесь завершения задания",color=Muted)
    if(remove)Confirm("Отключить "+v.name+"?","С телефона удалится ключ только этого подключения. Переписка останется.","Отключить",{remove=false}){remove=false;submit(true)}
   }
  }
 }
}

private fun LoginRoute.description()=when(providerId){
 "openai-codex"->"Войдите в ChatGPT и выберите нужное рабочее пространство. OMP использует лимиты Codex этого аккаунта, без ключа OpenAI Platform."
 "google-ai-ultra"->"Нужна подписка Google AI Ultra и разрешение для OMP. Перед входом прочитайте условия Google."
 "openrouter"->"OpenRouter выдаст OMP отдельный ключ. Запросы оплачиваются с вашего баланса OpenRouter."
 "mistral"->"Войдите в Mistral и разрешите доступ Vibe. OMP сохранит ключ для вашего плана."
 else->"Войдите в $title в браузере. Доступ к моделям и лимиты определяет провайдер."
}

@Composable private fun BrowserLogin(vm:Pocket,route:LoginRoute,connected:Boolean){
 val auth=vm.oauth
 val active=auth.route==route
 val waiting=auth.busy&&active
 val enabled=vm.setup.ready&&!vm.busy&&!vm.engine.updates.busy&&!auth.busy
 var remove by remember{mutableStateOf(false)}
 Column(Modifier.fillMaxWidth().padding(top=15.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  Text(route.description(),color=Ink,fontSize=15.sp,lineHeight=21.sp)
  if(active&&auth.error.isNotBlank())Text(auth.error,color=Alarm,fontSize=14.sp,lineHeight=20.sp)
  if(waiting){
   if(auth.status.isNotBlank())Text(auth.status,color=Sky,fontSize=14.sp,lineHeight=20.sp)
   if(auth.instructions.isNotBlank())SelectionContainer{
    Text(auth.instructions,color=Ink,fontSize=14.sp,lineHeight=20.sp)
   }
   if(auth.canOpen)Primary("Открыть браузер"){auth.openBrowser()}
   val question=auth.inputPrompt
   if(question!=null){
    var value by remember(question){mutableStateOf("")}
    Text(question,color=Ink,fontSize=14.sp,lineHeight=20.sp)
    Field(value,if(auth.canOpen)"Код или адрес возврата" else "Ответ",password=auth.canOpen){value=it}
    Primary("Продолжить",value.isNotBlank(),background=if(auth.canOpen)Surface2 else Blue,fg=if(auth.canOpen)Ink else OnBlue){
     auth.submit(value.trim());value=""
    }
   }
   TextButton(onClick={auth.cancel()},modifier=Modifier.fillMaxWidth()){Text("Отмена")}
  }else{
   Text(when{
    !vm.setup.ready->"Дождитесь запуска среды OMP."
    vm.busy->"Сначала завершите задачу."
    vm.engine.updates.busy->"Дождитесь завершения обновления OMP."
    connected->"Учётные данные сохранены в OMP на этом устройстве."
    else->"Пароль вводите только на сайте провайдера. После входа вернитесь в Pocket."
   },color=Muted,fontSize=13.sp,lineHeight=19.sp)
   Primary(if(connected)"Обновить список моделей" else "Войти через OMP",enabled){auth.login(route)}
   if(connected||active&&auth.error.isNotBlank())TextButton(onClick={remove=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){
    Text("Выйти из аккаунта",color=if(enabled)Alarm else Quiet)
   }
  }
 }
 if(remove){
  val text=if(route.providerId=="google-ai-ultra")"Google отзовёт доступ OMP к этому аккаунту на всех устройствах. Чаты останутся."
   else "Устройство забудет это подключение OMP. Переписка и отдельно добавленные ключи API останутся."
  Confirm("Выйти из ${route.title}?",text,"Выйти",{remove=false}){remove=false;auth.logout(route)}
 }
}

@Composable fun Models(vm:Pocket){
 var search by remember{mutableStateOf("")}
 var source by remember{mutableStateOf(vm.pickerSource)}
 var favorites by remember{mutableStateOf(false)}
 val accountList=remember(vm.accounts){providerOrder.filter{it.id in vm.accounts}}
 val current=remember(vm.models,vm.chosen){vm.current}
 var choice by remember(vm.models,vm.accounts,current,vm.pickerSource){
  fun available(m:Model)=m.source in vm.accounts&&(source.isEmpty()||source==m.source)
  mutableStateOf(current?.takeIf(::available)?:vm.models.firstOrNull(::available))
 }
 val rows=remember(search,vm.models,vm.accounts,source,favorites,vm.favourites,vm.recent){
  val word=search.trim()
  val matches=if(word.isEmpty())emptySet() else accountList.filter{it.matchesProvider(word)}.mapTo(mutableSetOf()){it.id}
  vm.models.filter{m->(m.source in vm.accounts)&&(source.isEmpty()||source==m.source)&&(!favorites||m.key in vm.favourites)&&
   (word.isEmpty()||m.source in matches||m.name.contains(word,true)||m.key.contains(word,true))}
   .sortedBy{m->when{m.key in vm.favourites->-1;m.key in vm.recent->vm.recent.indexOf(m.key);else->20}}
 }
 val list=rememberLazyListState()
 LaunchedEffect(search,source,favorites){
  list.scrollToItem(if(search.isBlank())rows.indexOfFirst{it==choice}.coerceAtLeast(0) else 0)
 }
 Sheet(vm,"Выбрать модель"){
  if(accountList.isEmpty()){
   Message("Нет подключений"){
    EmptyAction("Подключить провайдера"){if(vm.leaveProject()){vm.sheet=PocketSheet.None;vm.tab=Tabs.Providers}}
   }
  }else{
   Field(search,"Поиск среди моделей",R.drawable.ic_search){search=it}
   LazyRow(Modifier.padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
    item{Tag("Все",source==""&&!favorites){source="";favorites=false}}
    item{Tag("Избранное",favorites,R.drawable.ic_star){favorites=!favorites;source=""}}
    items(accountList){v-> Tag(v.name,v.id==source,v.icon){source=v.id;favorites=false}}
   }
   LazyColumn(Modifier.fillMaxWidth().heightIn(min=70.dp,max=(LocalConfiguration.current.screenHeightDp*.54f).dp).weight(1f,fill=false).selectableGroup(),state=list){
    if(rows.isEmpty())item{Message(if(favorites)"Нет избранных моделей" else "Модели не найдены")}
    items(rows,key={it.key}){m->
     val v=vendor(m.source)
     val checked=choice==m
     val face=if(checked)Modifier.pane(Surface2,17) else Modifier.clip(rounded(17))
     Row(Modifier.fillMaxWidth().padding(vertical=2.dp).then(face)
      .selectable(checked,role=Role.RadioButton,onClick=touch{choice=m})
      .padding(start=10.dp,end=3.dp,top=7.dp,bottom=7.dp),
      verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
       Glyph(v.icon,Ink,23)
       Column(Modifier.weight(1f)){
        Text(m.name,fontSize=15.sp,color=Ink,fontWeight=Medium,lineHeight=20.sp)
        Text(m.contextLabel?.let{"${v.name}  ·  $it"}?:v.name,color=Muted,fontSize=13.sp,lineHeight=18.sp)
       }
       if(checked)Glyph(R.drawable.ic_check,Sky,20)
       val fav=m.key in vm.favourites
       Round(R.drawable.ic_star,if(fav)"Убрать из избранного" else "В избранное",
        if(fav)Blue else Color.Transparent,if(fav)OnBlue else Quiet,48,20){vm.favorite(m)}
     }
    }
   }
   val selected=choice?.takeIf{it in rows}
   if(vm.activeBusy)Text("Дождитесь завершения задачи",modifier=Modifier.padding(top=10.dp),fontSize=14.sp,color=Muted)
   Spacer(Modifier.height(12.dp))
   Primary("Готово",selected!=null&&!vm.activeBusy){
    selected?.let{m->vm.select(m,vm.effort.takeIf{m==current&&it in m.efforts}?:"inherit")}
   }
  }
 }
}
