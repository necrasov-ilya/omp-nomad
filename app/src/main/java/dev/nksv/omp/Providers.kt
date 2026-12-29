@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.nksv.omp

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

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
 val bg=if(settings!=null)brand else lerp(Color(0xFF101116),brand,.275f)
 val fg=if(settings==null||bg.luminance()<=.179f)Color.White else Color.Black
 val title=if(settings==null&&v.id in openCodeIds)"OpenCode" else v.name
 val tile=modifier.clip(rounded(22)).background(bg)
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
   Glyph(v.icon,fg,36)
   Labels(Modifier.weight(1f))
   if(settings==null)Glyph(R.drawable.ic_plus,fg,22)
   else Round(R.drawable.ic_pencil,"Настроить "+v.name,Color.Transparent,fg,48,21,settings)
  }
 }else{
  Column(tile){
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    Glyph(v.icon,fg,35)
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
 Column(Modifier.fillMaxSize().background(Ground)){
  Head("Провайдеры",R.drawable.ic_align_left,drawer){ Round(R.drawable.ic_plus,"Свой сервер"){vm.prefsFor(customVendor)} }
  LazyColumn(Modifier.fillMaxWidth(),contentPadding=PaddingValues(start=17.dp,end=17.dp,bottom=22.dp)){
   item{
    Spacer(Modifier.height(9.dp))
    Field(query,"Поиск по названию или модели",R.drawable.ic_search){query=it}
   }
   if(saved.isEmpty()&&available.isEmpty())item{Message("Ничего не найдено","Попробуйте другое название")}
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
 customVendor.id->"Если сервер не требует ключа, оставьте поле пустым."
 else->"Вставьте ключ из кабинета $name без префикса Bearer."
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
  if(!saving){
   if(route!=null&&vm.oauth.route==route)vm.oauth.cancel()
   vm.sheet=""
  }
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
    var url by remember{mutableStateOf(if(custom&&has)vm.server else "")}
    var ids by remember{mutableStateOf(if(custom&&has)vm.customIds.joinToString("\n") else "")}
    var error by remember{mutableStateOf("")}
    var remove by remember{mutableStateOf(false)}
    val base=url.trim().trimEnd('/')
    val keep=remember(has){has&&vm.vault.has(v.id)}&&(!custom||base==vm.server)
    fun submit(forget:Boolean){
     if(saving||vm.busy||vm.picked!=v)return
     saving=true
     keyboard?.hide()
     val models=if(custom&&!forget)ids.lines().flatMap{it.split(",")}.map{it.trim()}.filter{it.isNotBlank()}.distinct() else emptyList()
     vm.saveProvider(v,if(forget)"" else secret.trim(),base,models,forget){
      saving=false
      error=it.orEmpty()
     }
    }
    if(custom){
     Section("Базовый адрес API")
     Field(url,"http://192.168.1.10:8080/v1",R.drawable.ic_globe){url=it}
     Section("ID моделей, по одному в строке")
     Field(ids,"model-id",lines=3){ids=it}
    }
    if(methods.isEmpty())Section(if(custom)"Ключ API, если требуется" else "Ключ API")
    else Spacer(Modifier.height(16.dp))
    Field(secret,if(keep)"••••••••  Сохранён" else if(custom)"Без ключа" else "Введите ключ API",R.drawable.ic_key_round,true){secret=it}
    val hint=if(custom&&base.startsWith("http://"))"HTTP без шифрования. Используйте только свою доверенную локальную сеть." else v.keyHint()
    Text(hint,Modifier.padding(5.dp,12.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(start=5.dp,bottom=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Glyph(R.drawable.ic_lock_keyhole,Mint,15)
     Text("Ключ шифруется на устройстве",color=Muted,fontSize=13.sp)
    }
    if(error.isNotBlank())Text(error,color=Alarm,modifier=Modifier.padding(bottom=12.dp),fontSize=14.sp)
    val enabled=!saving&&!vm.busy
    val action=if(saving)"Сохранение…" else if(LocalDensity.current.fontScale>1.3f)"Сохранить" else "Сохранить и выбрать модель"
    Primary(action,enabled&&(custom||secret.isNotBlank()||keep)){submit(false)}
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
 var choice by remember { mutableStateOf(current?.takeIf{it.source in vm.accounts&&(source==""||source==it.source)}?:vm.models.firstOrNull{it.source in vm.accounts&&(source==""||it.source==source)}) }
 var level by remember{mutableStateOf(if(choice==current)vm.effort else "inherit")}
 val rows=remember(search,vm.models,vm.accounts,source,favorites,vm.favourites,vm.recent){
  val word=search.trim()
  val matches=if(word.isEmpty())emptySet() else accountList.filter{it.matchesProvider(word)}.mapTo(mutableSetOf()){it.id}
  vm.models.filter{m->(m.source in vm.accounts)&&(source.isEmpty()||source==m.source)&&(!favorites||m.key in vm.favourites)&&
   (word.isEmpty()||m.source in matches||m.name.contains(word,true)||m.key.contains(word,true))}
   .sortedBy{m->when{m.key in vm.favourites->-1;m.key in vm.recent->vm.recent.indexOf(m.key);else->20}}
 }
 val list=rememberLazyListState()
 LaunchedEffect(search,source,favorites){list.scrollToItem(0)}
 Sheet(vm,"Выбрать модель"){
  if(accountList.isEmpty()){
   Message("Нет подключений","Добавьте провайдера, чтобы выбрать модель")
   Primary("Провайдеры"){vm.sheet="";vm.tab=1}
  }else{
   Field(search,"Поиск среди моделей",R.drawable.ic_search){search=it}
   LazyRow(Modifier.padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
    item{Tag("Все",source==""&&!favorites){source="";favorites=false}}
    item{Tag("Избранное",favorites,R.drawable.ic_star){favorites=!favorites;source=""}}
    items(accountList){v-> Tag(v.name,v.id==source,v.icon){source=v.id;favorites=false}}
   }
   LazyColumn(Modifier.fillMaxWidth().heightIn(min=70.dp,max=(LocalConfiguration.current.screenHeightDp*.42f).dp).weight(1f,fill=false),state=list){
    if(rows.isEmpty())item{Message(if(favorites)"Нет избранных моделей" else "Модели не найдены",if(favorites)"Нажмите звезду рядом с моделью" else "Измените запрос")}
    items(rows,key={it.key}){m->
     val v=vendor(m.source)
     val checked=choice?.key==m.key
     Row(Modifier.fillMaxWidth().padding(vertical=2.dp).clip(rounded(17)).background(if(checked)Surface2 else Color.Transparent)
      .semantics{selected=checked}.clickable(onClick=touch{choice=m; level=if(m==current)vm.effort else "inherit"})
      .padding(start=10.dp,end=3.dp,top=7.dp,bottom=7.dp),
      verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
       Glyph(v.icon,Ink,23)
       Column(Modifier.weight(1f)){
        Text(m.name,fontSize=15.sp,color=Ink,fontWeight=Medium,lineHeight=20.sp)
        Text(if(m.context>0)"${v.name}  ·  ${m.context/1000}k" else v.name,color=Muted,fontSize=13.sp,lineHeight=18.sp)
       }
       if(checked)Glyph(R.drawable.ic_check,Sky,20)
       val fav=m.key in vm.favourites
       Round(R.drawable.ic_star,if(fav)"Убрать из избранного" else "В избранное",
        if(fav)Blue else Color.Transparent,if(fav)OnBlue else Quiet,48,20){vm.favorite(m)}
     }
    }
   }
   val c=choice?.takeIf{it.source in vm.accounts&&(source.isEmpty()||source==it.source)}
   if(c!=null){
    if(c.efforts.size>1)Effort(c,level){level=it}
    else Text(c.name+"  ·  Авто",modifier=Modifier.padding(vertical=16.dp),fontSize=14.sp,color=Muted,maxLines=2,overflow=TextOverflow.Ellipsis)
   }else if(rows.isNotEmpty())Text("Выберите модель",modifier=Modifier.padding(vertical=16.dp),fontSize=14.sp,color=Muted)
   Primary("Готово",c!=null&&!vm.busy){c?.let{vm.select(it,level)}}
  }
 }
}

@Composable fun Effort(m:Model,level:String,change:(String)->Unit){
 val values=m.efforts
 val n=values.size
 val idx=values.indexOf(level).coerceAtLeast(0)
 val value=if(LocalMotion.current)animateFloatAsState(idx.toFloat(),spring(stiffness=650f),label="effort").value else idx.toFloat()
 val large=LocalDensity.current.fontScale>1.3f
 if(large)Text(m.name,Modifier.padding(start=6.dp,top=8.dp),color=Ink,fontSize=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
 Row(Modifier.fillMaxWidth().padding(start=6.dp,top=6.dp),verticalAlignment=Alignment.CenterVertically){
  Glyph(R.drawable.ic_zap,Sky,18);Spacer(Modifier.width(8.dp))
  if(!large)Text(m.name,color=Ink,fontSize=14.sp,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
  Text(levels[level]?:"Авто",color=Sky,fontWeight=Medium,fontSize=14.sp,modifier=if(large)Modifier.weight(1f) else Modifier.padding(start=8.dp))
  Round(R.drawable.ic_rotate_ccw,"Автоматически",Color.Transparent,Muted,48,18){change("inherit")}
 }
 val track=Surface2
 val fill=Blue
 val thumb=OnBlue
 val tick=Quiet
 val h=LocalHapticFeedback.current
 val enabled=LocalTouch.current
 val callback by rememberUpdatedState(change)
 Canvas(Modifier.fillMaxWidth().padding(bottom=14.dp,top=4.dp).height(48.dp)
  .semantics{contentDescription="Уровень рассуждения";stateDescription=levels[level].orEmpty()
    progressBarRangeInfo=androidx.compose.ui.semantics.ProgressBarRangeInfo(idx.toFloat(),0f..(n-1).toFloat(),(n-2).coerceAtLeast(0))
    setProgress{callback(values[it.roundToInt().coerceIn(0,n-1)]);true}}
  .pointerInput(m.key,enabled){
   awaitEachGesture{
    val d=awaitFirstDown(); val pad=size.height/2f
    var prev=-1
    fun choose(x:Float){val i=(((x-pad)/(size.width-2*pad))*(n-1)).roundToInt().coerceIn(0,n-1)
     if(i!=prev){if(enabled)h.performHapticFeedback(HapticFeedbackType.TextHandleMove);callback(values[i]);prev=i}}
    choose(d.position.x);d.consume()
    drag(d.id){p->choose(p.position.x);p.consume()}
   }
  }){
  val r=size.height/2;val gap=(size.width-2*r)/(n-1);val x=r+gap*value.coerceIn(0f,(n-1).toFloat())
  drawRoundRect(track,cornerRadius=CornerRadius(r,r))
  drawRoundRect(fill,Offset(4.dp.toPx(),4.dp.toPx()),Size(x+r-8.dp.toPx(),size.height-8.dp.toPx()),CornerRadius(r,r))
  repeat(n){i->drawCircle(if(r+i*gap<=x)thumb else tick,3.7.dp.toPx(),Offset(r+i*gap,r))}
  drawCircle(thumb,r-7.dp.toPx(),Offset(x,r))
 }
}
