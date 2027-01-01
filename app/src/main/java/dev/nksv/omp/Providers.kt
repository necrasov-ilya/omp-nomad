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
private val openCodePlans get()=listOf("Go",bi("Кредиты","Credits"))
internal val providerOrder=connectionVendors.sortedByDescending{it.id in openCodeIds}
private val routesByVendor=loginRoutes.groupBy{it.baseId}

internal fun Vendor.matchesProvider(word:String):Boolean=
 name.contains(word,true)||id.contains(word,true)||routesByVendor[id].orEmpty().any{
  it.title.contains(word,true)||it.providerId.contains(word,true)||"OAuth".contains(word,true)
 }||when(id){
  GoId->bi("OpenCode Подписка Go","OpenCode Go subscription").contains(word,true)
  ZenId->bi("OpenCode Кредиты API","OpenCode API credits").contains(word,true)||"OpenCode Console".contains(word,true)||"credits".contains(word,true)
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
  .clickable(role=Role.Button,onClickLabel=if(settings==null)bi("Подключить","Connect") else bi("Выбрать модель","Choose model"),onClick=touch(open))
  .padding(start=15.dp,end=if(settings==null)15.dp else 5.dp,top=15.dp,bottom=15.dp)
 @Composable fun Labels(mod:Modifier){
  Column(mod){
   Text(title,color=fg,fontWeight=Bold,fontSize=16.5.sp,lineHeight=21.sp)
   Spacer(Modifier.height(3.dp))
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
    if(active)Glyph(R.drawable.ic_check,fg,16,bi("Выбрана","Selected"))
    Text(detail,color=fg,fontSize=13.5.sp,lineHeight=18.sp)
   }
  }
 }
 if(wide){
  Row(tile,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
   Glyph(v.icon,logo,36)
   Labels(Modifier.weight(1f))
   if(settings==null)Glyph(R.drawable.ic_plus,fg,22)
   else Round(R.drawable.ic_pencil,bi("Настроить ","Configure ")+v.name,Color.Transparent,fg,48,21,settings)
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

@Composable fun Providers(vm:Pocket,drawer:()->Unit,setup:Boolean=false){
 var query by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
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
  if(setup)HeaderRow{
   Text(bi("Провайдеры","Providers"),Modifier.weight(1f),fontSize=19.sp,color=Ink)
   TextButton(onClick=drawer){Text(bi("Это всё","Done"))}
  }else Head(bi("Провайдеры","Providers"),R.drawable.ic_panel_left,drawer){ Round(R.drawable.ic_plus,bi("Свой сервер","Custom server")){vm.prefsFor(customVendor)} }
  LazyColumn(Modifier.fillMaxWidth().dockFade(),contentPadding=PaddingValues(start=17.dp,end=17.dp,bottom=DockFadeHeight)){
   if(setup)item{TextButton(onClick={vm.prefsFor(customVendor)}){Text(bi("Свой сервер","Custom server"))}}
   item{
    Field(query,bi("Поиск по названию или модели","Search by name or model"),R.drawable.ic_search){query=it}
   }
   if(saved.isEmpty()&&available.isEmpty())item{Message(bi("Ничего не найдено","No results"))}
   if(saved.isNotEmpty()){
    item{ProviderHeading(bi("Мои подключения","My connections"),saved.sumOf{groups[it.id].orEmpty().size})}
    items(saved,key={"saved."+it.id}){v->
     val model=current?.takeIf{it.source==v.id}
     ProviderTile(v,model?.name?:nameFor(groups[v.id].orEmpty().size),true,Modifier.fillMaxWidth().padding(bottom=11.dp),
      active=model!=null,settings={vm.prefsFor(v)}){vm.pickModels(v.id)}
    }
   }
   if(available.isNotEmpty()){
    item{ProviderHeading(bi("Каталог","Catalog"),available.sumOf{groups[it.id].orEmpty().size})}
    items(rows,key={"catalog."+it.first().id}){row->
     Row(Modifier.fillMaxWidth().padding(bottom=11.dp),horizontalArrangement=Arrangement.spacedBy(11.dp)){
      row.forEach{v->
       val detail=when{
        both&&v.id in openCodeIds->bi("Go и кредиты","Go and credits")
        v.id==GoId->bi("Подписка Go","Go subscription")
        v.id==ZenId->bi("Кредиты API","API credits")
        v==customVendor->v.sub
        v.id=="openai"->bi("API и ChatGPT","API and ChatGPT")
        v.id=="nanogpt"->bi("API и Pro","API and Pro")
        v.id=="moonshot"->bi("API и Kimi Code","API and Kimi Code")
        v.id in routesByVendor->bi("API и OAuth","API and OAuth")
        else->nameFor(groups[v.id].orEmpty().size)
       }
       ProviderTile(v,detail,row.size==1,Modifier.weight(1f)){vm.prefsFor(v)}
      }
     }
    }
   }
   item{
    Text(bi("Доступ к моделям зависит от тарифа. Чтобы добавить другой способ входа, откройте настройки подключения.","Available models depend on your plan. Open connection settings to add another sign-in method."),color=Quiet,fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.padding(5.dp,6.dp))
   }
  }
 }
}

private fun Vendor.keyHint()=when(id){
 GoId->bi("Нужен ключ из OpenCode Console с активной подпиской Go. Если включено «Use balance», после исчерпания лимита расходуются кредиты.","Use an OpenCode Console key with an active Go subscription. If Use balance is on, requests will spend credits after you reach the limit.")
 ZenId->bi("В OpenCode Console (ранее Zen) платные запросы списывают кредиты с баланса. Бесплатные чат-модели доступны только в приложении OpenCode.","OpenCode Console (formerly Zen) deducts credits for paid requests. Free chat models are only available in the OpenCode app.")
 "openai"->bi("Используйте ключ OpenAI Platform. API оплачивается отдельно от подписки ChatGPT.","Use an OpenAI Platform key. API usage is billed separately from ChatGPT subscriptions.")
 "anthropic"->bi("Нужен ключ из Claude Console. Подписка Claude Pro или Max не заменяет ключ API.","Use a Claude Console key. Claude Pro and Max subscriptions require a separate API key.")
 "google"->bi("Используйте ключ Gemini API из Google AI Studio. Это подключение не использует Vertex AI.","Use a Gemini API key from Google AI Studio. This connection does not use Vertex AI.")
 "moonshot"->bi("Нужен ключ Moonshot Platform. У Kimi Code другие ключи.","Use a Moonshot Platform key. Kimi Code uses separate keys.")
 "zai"->bi("Это подключение для GLM Coding Plan. Используйте ключ API из кабинета Z.ai.","For GLM Coding Plan, use an API key from your Z.ai dashboard.")
 "xai"->bi("Нужен ключ API из xAI Console. Подписка SuperGrok подключается отдельно от API.","Use an API key from the xAI Console. Connect your SuperGrok subscription separately.")
 "openrouter"->bi("Введите ключ OpenRouter, а не ключ разработчика модели.","Enter your OpenRouter key here.")
 "nanogpt"->bi("Без подписки токены оплачиваются с баланса. Чтобы тратить только лимит Pro, выберите Subscription only в настройках ключа. Фильтр меняет лишь список моделей.","Without a subscription, tokens use your balance. To use only your Pro allowance, choose Subscription only in key settings. The filter only changes the model list.")
 "chutes"->bi("Создайте ключ в Account → Access и разрешите вызов моделей.","Create a key under Account → Access and enable model inference.")
 "venice"->bi("Создайте ключ для генерации в настройках API Venice. Проверьте лимит расходов ключа.","Create an inference key in Venice API settings and review its spending limit.")
 "deepinfra"->bi("Вставьте ключ из раздела API Keys в панели DeepInfra.","Paste a key from API Keys in your DeepInfra dashboard.")
 "together"->bi("Используйте ключ проекта Together AI, с которого будут списываться средства.","Use a key from the Together AI project you want to charge.")
 customVendor.id->bi("Если сервер не требует ключа, оставьте поле пустым.","Leave this blank if your server does not require a key.")
 else->bi("Вставьте ключ из кабинета $name без префикса Bearer.","Paste your key from $name without the Bearer prefix.")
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
 Sheet(vm,if(has)bi("Подключение","Connection") else bi("Новый провайдер","New provider"),canDismiss=!saving){
  val keyboard=LocalSoftwareKeyboardController.current
  val focus=LocalFocusManager.current
  Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=6.dp)){
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp),modifier=Modifier.padding(vertical=8.dp)){
    Brand(v,51)
    Column(Modifier.weight(1f)){
     Text(v.name,color=Ink,fontWeight=Bold,fontSize=21.sp,lineHeight=26.sp)
     Text(when{
      custom->bi("Совместимый с OpenAI сервер","OpenAI-compatible server")
      route!=null&&!has->bi("Вход через OMP","Sign in with OMP")
      else->nameFor(count)+bi(" в каталоге"," in the catalog")
     },color=Muted,fontSize=14.sp)
    }
   }
   if(plan>=0||methods.isNotEmpty()){
    Spacer(Modifier.height(8.dp))
    val labels=if(plan>=0)openCodePlans else listOf(bi("Ключ API","API key"))+methods.map{it.label}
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
     Section(bi("Базовый адрес API","API base URL"))
     Field(url,"http://192.168.1.10:8080/v1",R.drawable.ic_globe){url=it}
     Section(bi("ID моделей, по одному в строке","Model IDs, one per line"))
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
     Section(bi("Модели NanoGPT","NanoGPT models"))
     ChoiceBar(listOf(bi("Все модели","All models"),bi("Только Pro","Pro only")),if(proOnly)1 else 0){
      if(!saving){proOnly=it==1;error=""}
     }
    }
    if(methods.isEmpty())Section(if(custom)bi("Ключ API, если требуется","API key, if required") else bi("Ключ API","API key"))
    else Spacer(Modifier.height(16.dp))
    Field(secret,if(keep)bi("••••••••  Сохранён","••••••••  Saved") else if(custom)bi("Без ключа","No key") else bi("Введите ключ API","Enter API key"),R.drawable.ic_key_round,true){if(!saving)secret=it}
    val hint=if(custom&&base.startsWith("http://"))bi("HTTP без шифрования. Используйте только свою доверенную локальную сеть.","HTTP is unencrypted. Use only on a trusted local network.") else v.keyHint()
    v.keyPage?.let{address->
     val uri=LocalUriHandler.current
     TextButton(onClick=touch{
      runCatching{uri.openUri(address)}.onFailure{vm.toast(bi("Не удалось открыть браузер","Could not open browser"))}
     },enabled=!saving){
      Glyph(R.drawable.ic_external_link,Sky,17)
      Spacer(Modifier.width(8.dp))
      Text(bi("Получить ключ","Get a key"),color=Sky)
     }
    }
    Text(hint,Modifier.padding(start=5.dp,end=5.dp,top=if(v.keyPage==null)12.dp else 0.dp,bottom=12.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(start=5.dp,bottom=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Glyph(R.drawable.ic_lock_keyhole,Mint,15)
     Text(bi("Ключ шифруется на устройстве","The key is encrypted on this device"),color=Muted,fontSize=13.sp)
    }
    if(error.isNotBlank())Text(error,color=Alarm,modifier=Modifier.padding(bottom=12.dp),fontSize=14.sp)
    val enabled=!saving&&!vm.busy
    val action=when{
     saving->bi("Сохранение…","Saving…")
     proOnly&&keep&&secret.isBlank()->bi("Обновить список Pro","Refresh Pro list")
     LocalDensity.current.fontScale>1.3f->bi("Сохранить","Save")
     else->bi("Сохранить и выбрать модель","Save and choose a model")
    }
    Primary(action,enabled&&(if(custom)limits!=null else secret.isNotBlank()||keep)){submit(false)}
    if(has) TextButton({remove=true},Modifier.fillMaxWidth(),enabled=enabled){Text(bi("Отключить провайдера","Disconnect provider"),color=if(enabled)Alarm else Quiet)}
    if(vm.busy)Text(bi("Дождитесь завершения задания","Wait for the task to finish"),color=Muted)
    if(remove)Confirm(bi("Отключить ","Disconnect ")+v.name+"?",bi("С телефона удалится ключ только этого подключения. Переписка останется.","This removes only the key for this connection. Chats will be kept."),bi("Отключить","Disconnect"),{remove=false}){remove=false;submit(true)}
   }
  }
 }
}

private fun LoginRoute.description()=when(providerId){
 "openai-codex"->bi("Войдите в ChatGPT и выберите нужное рабочее пространство. OMP использует лимиты Codex этого аккаунта, без ключа OpenAI Platform.","Sign in to ChatGPT and choose a workspace. OMP uses the Codex allowance on this account without an OpenAI Platform key.")
 "google-ai-ultra"->bi("Нужна подписка Google AI Ultra и разрешение для OMP. Перед входом прочитайте условия Google.","You need a Google AI Ultra subscription and must authorize OMP. Read the Google terms before signing in.")
 "openrouter"->bi("OpenRouter выдаст OMP отдельный ключ. Запросы оплачиваются с вашего баланса OpenRouter.","OpenRouter will issue a separate key for OMP. Requests use your OpenRouter balance.")
 "mistral"->bi("Войдите в Mistral и разрешите доступ Vibe. OMP сохранит ключ для вашего плана.","Sign in to Mistral and authorize Vibe. OMP will save the key for your plan.")
 else->bi("Войдите в $title в браузере. Доступ к моделям и лимиты определяет провайдер.","Sign in to $title in your browser. The provider determines model access and limits.")
}

@Composable private fun BrowserLogin(vm:Pocket,route:LoginRoute,connected:Boolean){
 val auth=vm.oauth
 val active=auth.route==route
 val waiting=auth.busy&&active
 val enabled=vm.setup.ready&&!vm.engine.packagesBusy&&!vm.busy&&!vm.engine.updates.busy&&!auth.busy
 var remove by remember{mutableStateOf(false)}
 Column(Modifier.fillMaxWidth().padding(top=15.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  Text(route.description(),color=Ink,fontSize=15.sp,lineHeight=21.sp)
  if(active&&auth.error.isNotBlank())Text(auth.error,color=Alarm,fontSize=14.sp,lineHeight=20.sp)
  if(waiting){
   if(auth.status.isNotBlank())Text(auth.status,color=Sky,fontSize=14.sp,lineHeight=20.sp)
   if(auth.instructions.isNotBlank())SelectionContainer{
    Text(auth.instructions,color=Ink,fontSize=14.sp,lineHeight=20.sp)
   }
   if(auth.canOpen)Primary(bi("Открыть браузер","Open browser")){auth.openBrowser()}
   val question=auth.inputPrompt
   if(question!=null){
    var value by remember(question){mutableStateOf("")}
    Text(question,color=Ink,fontSize=14.sp,lineHeight=20.sp)
    Field(value,if(auth.canOpen)bi("Код или адрес возврата","Code or callback URL") else bi("Ответ","Response"),password=auth.canOpen){value=it}
    Primary(bi("Продолжить","Continue"),value.isNotBlank(),background=if(auth.canOpen)Surface2 else Blue,fg=if(auth.canOpen)Ink else OnBlue){
     auth.submit(value.trim());value=""
    }
   }
   TextButton(onClick={auth.cancel()},modifier=Modifier.fillMaxWidth()){Text(bi("Отмена","Cancel"))}
  }else{
   Text(when{
    vm.engine.packagesBusy->bi("Подождите завершения установки пакетов.","Wait for the packages to finish installing.")
    !vm.setup.ready->bi("Дождитесь запуска среды OMP.","Wait for OMP to start.")
    vm.busy->bi("Сначала завершите задачу.","Finish your task first.")
    vm.engine.updates.busy->bi("Дождитесь завершения обновления OMP.","Wait for the OMP update to finish.")
    connected->bi("Учётные данные сохранены в OMP на этом устройстве.","OMP saved the credentials on this device.")
    else->bi("Пароль вводите только на сайте провайдера. После входа вернитесь в Bivak.","Enter your password only on the provider website, then return to Bivak.")
   },color=Muted,fontSize=13.sp,lineHeight=19.sp)
   Primary(if(connected)bi("Обновить список моделей","Refresh models") else bi("Войти через OMP","Sign in with OMP"),enabled){auth.login(route)}
   if(connected||active&&auth.error.isNotBlank())TextButton(onClick={remove=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){
    Text(bi("Выйти из аккаунта","Sign out"),color=if(enabled)Alarm else Quiet)
   }
  }
 }
 if(remove){
  val text=if(route.providerId=="google-ai-ultra")bi("Google отзовёт доступ OMP к этому аккаунту на всех устройствах. Чаты останутся.","Google will revoke OMP access to this account on all devices. Chats will be kept.")
   else bi("Устройство забудет это подключение OMP. Переписка и отдельно добавленные ключи API останутся.","This device will forget the OMP connection. Chats and separate API keys will be kept.")
  Confirm(bi("Выйти из ${route.title}?","Sign out of ${route.title}?"),text,bi("Выйти","Sign out"),{remove=false}){remove=false;auth.logout(route)}
 }
}
