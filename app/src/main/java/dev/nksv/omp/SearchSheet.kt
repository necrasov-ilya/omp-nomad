package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*

private val webLink=Regex("""https?://[^\s<>"]+""")

@Composable internal fun SearchResults(text:String){
 val link=Sky
 val message=remember(text,link){buildAnnotatedString{
  append(text)
  for(match in webLink.findAll(text)){
   val url=match.value.trimEnd('.',',',':',')',']')
   addLink(LinkAnnotation.Url(url,TextLinkStyles(style=SpanStyle(color=link))),match.range.first,match.range.first+url.length)
  }
 }}
 SelectionContainer{Text(message,Modifier.padding(vertical=8.dp),fontSize=14.sp,lineHeight=21.sp,color=Muted)}
}

@Composable internal fun SearchItem(vm:Pocket){
 Item(R.drawable.ic_globe,"Поиск в интернете",extra=vm.search.summary(vm.current)){vm.sheet="search"}
}

@Composable private fun SearchLogo(service:SearchService){
 val (icon,tint)=when(service){
  SearchService.Exa->R.drawable.logo_exa to Color(0xFF82AEFF)
  SearchService.Duck->R.drawable.ic_globe to Color(0xFFFF986C)
  SearchService.Parallel->R.drawable.ic_layers to Color(0xFFA8B7FF)
  SearchService.Firecrawl->R.drawable.logo_firecrawl to Color(0xFFFF9055)
  SearchService.Brave->R.drawable.logo_brave to Color(0xFFFF815C)
  SearchService.Tavily->R.drawable.logo_tavily to Color(0xFF8FC5FF)
  SearchService.Kagi->R.drawable.logo_kagi to Color(0xFFF9CC67)
  SearchService.Auto->R.drawable.ic_sparkles to Blue
  else->R.drawable.ic_cloud_off to Muted
 }
 val color=if(Panel.luminance()>.5f&&(service.keyless||service.env!=null))Color.Black.copy(.42f).compositeOver(tint) else tint
 Glyph(icon,color,24)
}

@Composable private fun SearchRow(title:String,detail:String,active:Boolean,opens:Boolean=false,icon:@Composable ()->Unit,onTap:()->Unit){
 val hit=if(opens)Modifier.clickable(role=Role.Button,onClick=touch(onTap)) else Modifier.selectable(active,role=Role.RadioButton,onClick=touch(onTap))
 Row(Modifier.fillMaxWidth().background(if(active)Bubble else Color.Transparent).then(hit).heightIn(min=56.dp+RowGap*2)
  .padding(horizontal=15.dp,vertical=12.dp+RowGap),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
  icon()
  Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
   Text(title,color=Ink,fontWeight=if(active)Bold else Medium,fontSize=16.sp,lineHeight=21.sp)
   if(detail.isNotEmpty())Text(detail,color=Muted,fontSize=13.sp,lineHeight=18.sp)
  }
  if(active)Glyph(R.drawable.ic_check,Blue,21,"Выбрано")
  if(opens)Glyph(R.drawable.ic_chevron_right,Quiet,17)
 }
}

@Composable private fun AccountRow(vm:Pocket){
 val model=vm.current
 val account=model?.accountSearch()
 val active=vm.search.service==SearchService.ModelAccount
 var confirm by remember{mutableStateOf(false)}
 if(active&&vm.search.resolve(model)==null){
  Text("Поиск через ${vendor(vm.search.source).name} на паузе. Вернитесь к этому подключению или выберите другой сервис.",
   Modifier.padding(14.dp),fontSize=14.sp,lineHeight=19.sp,color=Ink)
  Rule()
 }
 if(account==null){
  val chat=vendor("oauth-openai-codex")
  val connected=chat.id in vm.accounts
  SearchRow("ChatGPT",if(connected)"Выбрать модель ChatGPT для поиска через Codex" else "Подключить подписку через Codex",false,true,{Brand(chat,24)}){
   if(connected)vm.pickModels(chat.id) else vm.prefsFor(chat)
  }
  return
 }
 val choice=SearchChoice(SearchService.ModelAccount,source=model.source)
 val detail=when{
  model.source=="oauth-openai-codex"->"По подписке через Codex, без ключа OpenAI API"
  account.plan->"В пределах лимитов подписки"
  else->"Запросы оплачиваются по тарифу провайдера"
 }
 SearchRow(account.title,detail,vm.search==choice,icon={Brand(vendor(model.source),24)}){
  if(account.plan||vm.search==choice)vm.chooseSearch(choice) else confirm=true
 }
 if(confirm)Confirm("Использовать ${account.title}?","За поиск провайдер может списать средства с баланса. При смене подключения поиск встанет на паузу.","Использовать",{confirm=false}){vm.chooseSearch(choice)}
}

@Composable internal fun SearchSheet(vm:Pocket){
 var editor by remember{mutableStateOf<SearchService?>(null)}
 var saving by remember{mutableStateOf(false)}
 val scroll=rememberScrollState()
 val service=editor
 Sheet(vm,service?.title?:"Поиск в интернете",close={if(!saving)vm.sheet=""}){
  if(service!=null){
   SearchEditor(vm,service,saving,{saving=it}){editor=null}
   return@Sheet
  }
  Column(Modifier.verticalScroll(scroll)){
   Text("Агент сам решает, когда искать. Выбранный сервис получает поисковые запросы из всех чатов.",
    Modifier.padding(start=5.dp,end=5.dp,bottom=15.dp),color=Muted,fontSize=14.sp,lineHeight=20.sp)
   val selected=vm.search.service
   Group(Surface2){
    val off=SearchService.Off
    SearchRow(off.title,"",selected==off,icon={SearchLogo(off)}){vm.chooseSearch(SearchChoice())}
    Rule()
    val auto=SearchChoice(SearchService.Auto)
    val now=auto.resolve(vm.current)!!
    SearchRow("Авто",if(now.keyless)"Сейчас Exa без ключа. С подпиской доступен поиск модели." else "Сейчас ${now.title}. Без поддержки поиска в подписке используется Exa без ключа.",
     selected==auto.service,icon={SearchLogo(auto.service)}){vm.chooseSearch(auto)}
    Rule()
    AccountRow(vm)
   }
   Section("Отдельный сервис")
   Group(Surface2){
    for(engine in SearchService.entries){
     if(!engine.keyless&&engine.env==null)continue
     if(engine!=SearchService.Exa)Rule()
     val active=selected==engine
     val detail=when{
      active&&vm.search.full->"Ключ API · Сводки"
      active&&vm.search.useKey->if(engine==SearchService.Exa)"Ключ API · Фрагменты" else "Ключ API"
      active||engine.env==null->"Без ключа"
      vm.vault.has(engine.vaultId)->"Ключ сохранён"
      engine.keyless->"Без ключа или с ключом API"
      else->"Нужен ключ API"
     }
     SearchRow(engine.title,detail,active,engine.env!=null,{SearchLogo(engine)}){
      if(engine.env==null)vm.chooseSearch(SearchChoice(engine)) else editor=engine
     }
    }
   }
   Text("Изменения действуют со следующего запроса. Выключение поиска не блокирует интернет для команд и чтения ссылок.",
    Modifier.padding(5.dp,15.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
  }
 }
}

@Composable private fun SearchEditor(vm:Pocket,service:SearchService,saving:Boolean,setSaving:(Boolean)->Unit,back:()->Unit){
 val focus=LocalFocusManager.current
 val previous=vm.search.takeIf{it.service==service}
 val saved=remember{vm.vault.has(service.vaultId)}
 var keyed by remember{mutableStateOf(!service.keyless||previous?.useKey==true)}
 var full by remember{mutableStateOf(previous?.full==true)}
 var secret by remember{mutableStateOf("")}
 var error by remember{mutableStateOf("")}
 var remove by remember{mutableStateOf(false)}
 fun apply(forget:Boolean=false){
  focus.clearFocus()
  val choice=SearchChoice(service,keyed,keyed&&full)
  if(!forget&&(!keyed||secret.isBlank()&&saved)){
   vm.chooseSearch(choice);return
  }
  setSaving(true)
  vm.saveSearchKey(service,if(forget)"" else secret.trim(),if(forget)null else choice){
   setSaving(false)
   if(it!=null)error=it else if(forget)back()
  }
 }
 Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=6.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
  Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(enabled=!saving,onClick=touch(back)),verticalAlignment=Alignment.CenterVertically){
   Glyph(R.drawable.ic_arrow_left,Blue,19);Spacer(Modifier.width(9.dp));Text("Все сервисы",fontSize=15.sp,color=Blue)
   Spacer(Modifier.weight(1f));SearchLogo(service)
  }
  if(service.keyless)ChoiceBar(listOf("Без ключа","Ключ API"),if(keyed)1 else 0){
   if(!saving){focus.clearFocus();keyed=it==1;error=""}
  }
  if(!keyed){
   Text("${service.title} ограничивает частоту запросов без ключа. Сохранённый ключ не используется.",color=Muted,fontSize=14.sp,lineHeight=20.sp)
  }else{
   Field(secret,if(saved)"••••••••  Сохранён" else "Введите ключ ${service.title}",R.drawable.ic_key_round,true){secret=it;error=""}
   if(service==SearchService.Exa){
    ChoiceBar(listOf("Фрагменты","Сводки"),if(full)1 else 0){if(!saving)full=it==1}
   }
   Text(when{
    full->"Exa составляет краткое содержание страниц и берёт отдельную плату за каждую сводку."
    service==SearchService.Exa->"Exa Lite возвращает фрагменты страниц. Поиск оплачивается по тарифу API без доплаты за сводки."
    else->"Затраты и лимиты поиска определяет ваш тариф ${service.title}."
   },color=Muted,fontSize=14.sp,lineHeight=20.sp)
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
    Glyph(R.drawable.ic_lock_keyhole,Mint,16)
    Text("Ключ шифруется на устройстве",color=Muted,fontSize=13.sp)
   }
  }
  if(error.isNotEmpty())Text(error,color=Alarm,fontSize=14.sp)
  if(vm.busy&&keyed)Text("Измените ключ после завершения задачи.",color=Muted,fontSize=14.sp)
  Primary(if(saving)"Сохранение…" else "Использовать ${service.title}",!saving&&(!keyed||!vm.busy&&(saved||secret.isNotBlank()))){apply()}
  if(saved&&keyed)TextButton({remove=true},Modifier.fillMaxWidth(),enabled=!saving&&!vm.busy){Text("Удалить ключ",color=Alarm)}
  if(remove)Confirm("Удалить ключ ${service.title}?",if(previous?.useKey==true)"Поиск выключится во всех чатах." else "Ключ будет удалён с этого устройства.","Удалить",{remove=false}){remove=false;apply(true)}
 }
}
