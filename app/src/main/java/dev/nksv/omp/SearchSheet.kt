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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable internal fun SearchResults(text:String){
 SelectionContainer{Text(linkedText(text),Modifier.padding(vertical=8.dp),fontSize=14.sp,lineHeight=21.sp,color=Muted)}
}

@Composable internal fun SearchItem(vm:Pocket){
 Item(R.drawable.ic_globe,bi("Поиск в интернете","Web search"),extra=vm.searchSummary){vm.sheet=PocketSheet.Search}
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
  SearchService.Auto->R.drawable.ic_sparkles to Sky
  else->R.drawable.ic_cloud_off to Muted
 }
 val color=if(Panel.luminance()>.5f&&(service.keyless||service.env!=null))Color.Black.copy(.42f).compositeOver(tint) else tint
 Glyph(icon,color,20)
}

@Composable private fun SearchRow(title:String,active:Boolean,opens:Boolean=false,hint:String="",icon:@Composable ()->Unit,onTap:()->Unit){
 val hit=if(opens)Modifier.clickable(role=Role.Button,onClick=touch(onTap)) else Modifier.selectable(active,role=Role.RadioButton,onClick=touch(onTap))
 Row(Modifier.fillMaxWidth().settingTile().background(if(active)Sky.copy(alpha=.075f) else Color.Transparent)
  .then(hit).heightIn(min=maxOf(48.dp,48.dp+RowGap*2)).padding(horizontal=14.dp,vertical=8.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
  icon()
  Text(title,Modifier.weight(1f),color=if(active)Sky else Ink,fontWeight=if(active)Bold else Medium,
   fontSize=14.5.sp,lineHeight=20.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
  if(hint.isNotEmpty())Text(hint,color=Muted,fontSize=13.sp,lineHeight=18.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
  when{
   active->Glyph(R.drawable.ic_check,Sky,19,bi("Выбрано","Selected"))
   opens->Glyph(R.drawable.ic_chevron_right,Quiet,17)
  }
 }
}

@Composable internal fun IntroSearchOptions(vm:Pocket,enabled:Boolean,onSelected:()->Unit,later:()->Unit){
 fun select(choice:SearchChoice){
  if(!enabled)return
  vm.chooseSearch(choice)
  onSelected()
 }
 Column(Modifier.fillMaxWidth().padding(top=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  SettingGroup{
   val exa=SearchChoice(SearchService.Exa)
   SearchRow("Exa MCP",vm.search==exa,hint=bi("Без ключа","No API key"),icon={SearchLogo(exa.service)}){select(exa)}
   // API routes require a cost confirmation. Only linked subscriptions
   // are shortcuts; all providers remain available in the full picker.
   for(account in vm.searchAccounts.filter{it.plan}){
    Rule()
    val choice=SearchChoice(SearchService.ModelAccount,source=account.source)
    SearchRow(account.title,vm.search==choice,hint=bi("Подключён","Connected"),
     icon={Brand(vendor(account.source),20)}){select(choice)}
   }
   Rule()
   SearchRow(bi("Другой сервис","Other service"),false,opens=true,icon={Glyph(R.drawable.ic_globe,Muted,20)}){
    if(enabled)vm.sheet=PocketSheet.Search
   }
  }
  Primary(bi("Позже","Later"),enabled,background=Color.Transparent,fg=Muted,onTap=later)
 }
}

@Composable private fun SearchAccounts(vm:Pocket,choose:(SearchChoice)->Unit){
 val accounts=vm.searchAccounts
 val chat=vendor("oauth-openai-codex")
 val connect=chat.id !in vm.accounts&&vm.current?.source !in loginBySource
 if(accounts.isEmpty()&&!connect)return
 var confirm by remember{mutableStateOf<AccountSearch?>(null)}
 SettingGroup(Surface2){
  accounts.forEachIndexed{i,account->
   if(i>0)Rule()
   val choice=SearchChoice(SearchService.ModelAccount,source=account.source)
   val selected=vm.search==choice
   val hint=if(account.plan||account.title.endsWith(" API"))"" else "API"
   SearchRow(account.title,selected,hint=hint,icon={Brand(vendor(account.source),20)}){
    if(account.plan||selected)choose(choice) else confirm=account
   }
  }
  if(connect){
   if(accounts.isNotEmpty())Rule()
   SearchRow("ChatGPT",false,opens=true,hint=bi("Подключить","Connect"),icon={Brand(chat,20)}){vm.connectSearchChatGPT()}
  }
 }
 confirm?.takeIf{it in accounts}?.let{account->
  Confirm(bi("Искать через ${account.title}?","Search with ${account.title}?"),bi("Провайдер может списывать деньги за поиск во всех чатах.","Your provider may charge for searches across all chats."),bi("Использовать","Use"),{confirm=null}){
   confirm=null
   choose(SearchChoice(SearchService.ModelAccount,source=account.source))
  }
 }
}

@Composable internal fun SearchSheet(vm:Pocket,onSelected:()->Unit={}){
 fun choose(choice:SearchChoice){
  vm.chooseSearch(choice)
  onSelected()
 }
 var editor by remember{mutableStateOf<SearchService?>(null)}
 var saving by remember{mutableStateOf(false)}
 val scroll=rememberScrollState()
 val service=editor
 Sheet(vm,service?.title?:bi("Поиск в интернете","Web search"),close={if(!saving)vm.sheet=PocketSheet.None}){
  if(service!=null){
   SearchEditor(vm,service,saving,{saving=it},onSelected){editor=null}
   return@Sheet
  }
  Column(Modifier.verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(14.dp+RowGap)){
   val selected=vm.search.service
   SettingGroup(Surface2){
    val off=SearchService.Off
    SearchRow(off.title,selected==off,icon={SearchLogo(off)}){choose(SearchChoice())}
    Rule()
    val auto=SearchChoice(SearchService.Auto)
    SearchRow(auto.service.title,selected==auto.service,icon={SearchLogo(auto.service)}){choose(auto)}
   }
   SearchAccounts(vm,::choose)
   SettingGroup(Surface2){
    SearchService.entries.filter{it.keyless||it.env!=null}.forEachIndexed{i,engine->
     if(i>0)Rule()
     val active=selected==engine
     val hint=when{
      active&&vm.search.useKey->if(vm.search.full)bi("Сводки","Summaries") else "API"
      !engine.keyless->bi("Ключ API","API key")
      else->""
     }
     SearchRow(engine.title,active,engine.env!=null,hint,{SearchLogo(engine)}){
      if(engine.env==null)choose(SearchChoice(engine)) else editor=engine
     }
    }
   }
  }
 }
}

@Composable private fun SearchEditor(vm:Pocket,service:SearchService,saving:Boolean,setSaving:(Boolean)->Unit,onSelected:()->Unit,back:()->Unit){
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
   vm.chooseSearch(choice);onSelected();return
  }
  setSaving(true)
  vm.saveSearchKey(service,if(forget)"" else secret.trim(),if(forget)null else choice){
   setSaving(false)
   if(it!=null)error=it else if(forget)back() else onSelected()
  }
 }
 Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=6.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
  Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(enabled=!saving,onClick=touch(back)),verticalAlignment=Alignment.CenterVertically){
   Glyph(R.drawable.ic_arrow_left,Sky,19);Spacer(Modifier.width(9.dp));Text(bi("Все сервисы","All services"),fontSize=15.sp,color=Sky)
   Spacer(Modifier.weight(1f));SearchLogo(service)
  }
  if(service.keyless)ChoiceBar(listOf(bi("Без ключа","No key"),bi("Ключ API","API key")),if(keyed)1 else 0){
   if(!saving){focus.clearFocus();keyed=it==1;error=""}
  }
  if(keyed){
   Field(secret,if(saved)bi("••••••••  Сохранён","••••••••  Saved") else bi("Введите ключ ${service.title}","Enter your ${service.title} key"),R.drawable.ic_key_round,true){secret=it;error=""}
   if(service==SearchService.Exa){
    ChoiceBar(listOf(bi("Фрагменты","Snippets"),bi("Сводки","Summaries")),if(full)1 else 0){if(!saving)full=it==1}
   }
   Text(when{
    full->bi("Exa берёт дополнительную плату за каждую сводку.","Exa charges extra for each summary.")
    else->bi("Поиск оплачивается по тарифу ${service.title}.","Your ${service.title} plan determines search costs.")
   },Modifier.padding(horizontal=5.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
  }
  if(error.isNotEmpty())Text(error,color=Alarm,fontSize=14.sp)
  if(vm.busy&&keyed)Text(bi("Измените ключ после завершения задачи.","Edit the key once the task finishes."),color=Muted,fontSize=14.sp)
  Primary(if(saving)bi("Сохранение…","Saving…") else bi("Использовать ${service.title}","Use ${service.title}"),!saving&&(!keyed||!vm.busy&&(saved||secret.isNotBlank()))){apply()}
  if(saved&&keyed)TextButton({remove=true},Modifier.fillMaxWidth(),enabled=!saving&&!vm.busy){Text(bi("Удалить ключ","Delete key"),color=Alarm)}
  if(remove)Confirm(bi("Удалить ключ ${service.title}?","Delete your ${service.title} key?"),if(previous?.useKey==true)bi("Поиск выключится во всех чатах.","This will turn off search in every chat.") else bi("Ключ будет удалён с этого устройства.","This removes the key from this device."),bi("Удалить","Delete"),{remove=false}){remove=false;apply(true)}
 }
}
