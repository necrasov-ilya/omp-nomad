package dev.nksv.omp

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONArray
import kotlinx.coroutines.launch

internal fun readModelPins(prefs:SharedPreferences):List<String>{
 val raw=prefs.getString("modelPins",null)
 if(raw!=null)runCatching{return JSONArray(raw).texts().filter{it.isNotBlank()}.distinct()}
 return emptyList()
}

// Pin order precedes recency. A temporarily disconnected account keeps its slot.
internal fun modelShelf(models:List<Model>,accounts:Set<String>,pins:List<String>,recent:List<String>,
 source:String="",query:String=""):List<Model>{
 val rank=(pins+recent).distinct().withIndex().associate{it.value to it.index}
 return filterModels(models,accounts,source,query).sortedBy{rank[it.key]?:Int.MAX_VALUE}
}

private val splitQuery=Regex("\\s+")
// Filtering a ranked shelf preserves its order. Avoid rebuilding the pin
// index and sorting the entire model catalogue for every keystroke.
private fun filterModels(models:List<Model>,accounts:Set<String>,source:String,query:String):List<Model>{
 if(query.isBlank())return models.filter{it.source in accounts&&(source.isEmpty()||it.source==source)}
 val words=query.trim().split(splitQuery)
 val providers=accounts.associateWith{key->words.filterNot{word->
  val v=vendor(key)
  when(word.lowercase()){
   "oauth"->key in loginBySource
   "api"->key !in loginBySource
   else->if(key.startsWith("opencode-"))v.matchesProvider(word) else v.name.contains(word,true)||v.id.contains(word,true)||loginBySource[key]?.providerId?.contains(word,true)==true
  }
 }}
 return models.filter{m->(source.isEmpty()||source==m.source)&&providers[m.source]?.all{
  m.name.contains(it,true)||m.key.contains(it,true)
 }==true}
}

private enum class PickerPage(private val text:()->String){
 Main({bi("Модель","Model")}),Library({bi("Другие модели","More models")}),Pins({bi("Закреплённые","Pinned")}),Effort({bi("Уровень усилий","Reasoning effort")});
 val title get()=text()
}

// A dialog owns a different window, so showing it disconnects the editor from
// the IME. Keep an already-open keyboard and slide the same list over the chat.
internal class KeyboardModels {
 var editor by mutableStateOf<FocusRequester?>(null)
 var back:()->Unit={}
}
internal val LocalKeyboardModels=compositionLocalOf<KeyboardModels?>{null}

@Composable internal fun KeyboardModelOverlay(vm:Pocket,host:KeyboardModels,visible:Boolean){
 val motion=LocalLook.current.motion
 val slide=motion==Motion.FULL
 val fade=motion!=Motion.OFF
 LaunchedEffect(visible){
  if(!visible){
   if(vm.sheet==PocketSheet.None)host.editor?.requestFocus()
   host.editor=null
   host.back={}
  }
 }
 androidx.compose.animation.AnimatedVisibility(visible,modifier=Modifier.fillMaxSize(),
  enter=if(fade)fadeIn(tween(145)) else EnterTransition.None,
  exit=if(fade)fadeOut(tween(155)) else ExitTransition.None){
  val close={if(visible)vm.sheet=PocketSheet.None}
  val density=LocalDensity.current
  var drag by remember{mutableFloatStateOf(0f)}
  var dragging by remember{mutableStateOf(false)}
  val settle=remember{Animatable(0f)}
  val scope=rememberCoroutineScope()
  val title=bi("Модель","Model")
  Box(Modifier.fillMaxSize().background(Color.Black.copy(.5f))
   .then(if(visible)Modifier.semantics{paneTitle=title} else Modifier.clearAndSetSemantics{}),
   contentAlignment=Alignment.BottomCenter){
   Box(Modifier.matchParentSize().clickable(remember{MutableInteractionSource()},indication=null,
    onClickLabel=bi("Закрыть","Close"),role=Role.Button,onClick=close))
   Box(Modifier.widthIn(max=640.dp).fillMaxWidth().imePadding().navigationBarsPadding().padding(top=16.dp)
    .animateEnterExit(
     enter=if(slide)slideInVertically(tween(240,easing=LinearOutSlowInEasing)){it} else EnterTransition.None,
     exit=if(slide)slideOutVertically(tween(185,easing=FastOutLinearInEasing)){it} else ExitTransition.None)
    .graphicsLayer{translationY=if(dragging)drag else settle.value}
    .draggable(rememberDraggableState{drag=(drag+it).coerceAtLeast(0f)},orientation=Orientation.Vertical,
     enabled=visible,onDragStarted={
      settle.stop()
      drag=settle.value
      dragging=true
     },onDragStopped={speed->
      if(drag>with(density){72.dp.toPx()}||speed>with(density){900.dp.toPx()})close()
      else{
       settle.snapTo(if(slide)drag else 0f)
       dragging=false
       if(slide)scope.launch{settle.animateTo(0f,spring(.94f,750f),initialVelocity=speed.coerceIn(-1800f,0f))}
      }
     })){
    ModelPicker(vm,host)
   }
  }
 }
}

@Composable private fun ModelSheet(vm:Pocket,host:KeyboardModels?,back:()->Unit,content:@Composable ColumnScope.()->Unit){
 if(host==null)Sheet(vm,"",handleBack=false){
  BackHandler(onBack=back)
  content()
 }else{
  SideEffect{if(vm.sheet==PocketSheet.Models)host.back=back}
  SheetFace("",back,rounded(26),floating=true,aboveIme=true,content=content)
 }
}

@Composable fun Models(vm:Pocket)=ModelPicker(vm,null)

@Composable private fun ModelPicker(vm:Pocket,host:KeyboardModels?){
 val accounts=remember(vm.accounts){providerOrder.filter{it.id in vm.accounts}}
 val current=remember(vm.models,vm.chosen,vm.accounts){vm.current?.takeIf{it.source in vm.accounts}}
 val shelf=remember(vm.models,vm.accounts,vm.favourites,vm.recent){modelShelf(vm.models,vm.accounts,vm.favourites,vm.recent)}
 val favourites=remember(vm.favourites){vm.favourites.toSet()}
 val pins=remember(shelf,favourites){shelf.filter{it.key in favourites}}
 val legacy=LocalLook.current.openAiPicker
 val start=when{
  legacy||vm.pickerSource.isNotEmpty()->PickerPage.Library
  vm.pickerEfforts&&current!=null->PickerPage.Effort
  else->PickerPage.Main
 }
 var page by remember(start){mutableStateOf(start)}
 var parent by remember{mutableStateOf(start)}
 var source by remember{mutableStateOf(vm.pickerSource)}
 var query by remember{mutableStateOf("")}
 var only by remember{mutableStateOf(vm.pinnedOnly&&vm.pickerSource.isEmpty())}
 var choice by remember(current,vm.models,vm.accounts,vm.pickerSource){
  mutableStateOf((listOfNotNull(current)+shelf).firstOrNull{source.isEmpty()||source==it.source})
 }
 var level by remember(choice){mutableStateOf(if(choice==current)vm.effort else "inherit")}
 var delegate by remember(choice){mutableStateOf(choice==current&&vm.orchestration)}
 var fast by remember(choice){mutableStateOf(choice?.key!=null&&choice?.key==vm.fastFor)}
 var confirm by remember(choice){mutableStateOf(false)}
 var fromLibrary by remember(current,vm.models,vm.accounts,vm.pickerSource){mutableStateOf<Model?>(null)}
 val selected=choice
 val options=remember(selected){sendChoices(false,selected)}
 val issue=vm.orchestrationIssue
 // Rank by the committed model. A tap only changes the checkmark until Done
 // closes this sheet. An extra library choice gets its own trailing slot.
 val suggestions=remember(shelf,pins,vm.pinnedOnly,current){
  if(vm.pinnedOnly&&pins.isNotEmpty())pins else
   (pins.asSequence()+listOfNotNull(current)+shelf).distinctBy{it.key}.take(maxOf(4,pins.size+1)).toList()
 }
 val quick=remember(suggestions,fromLibrary){
  val extra=fromLibrary
  if(extra!=null&&extra !in suggestions)suggestions+extra else suggestions
 }
 val quickList=rememberLazyListState()
 val found=remember(shelf,vm.accounts,source,query){
  if(source.isEmpty()&&query.isBlank())shelf else filterModels(shelf,vm.accounts,source,query)
 }
 val subset=remember(only,pins,found,favourites){if(only&&pins.isNotEmpty())found.filter{it.key in favourites} else found}
 val visible=when(page){
  PickerPage.Library->selected in subset
  PickerPage.Main->selected in quick
  else->true
 }
 val allowed=visible&&selected!=null&&!vm.activeBusy&&(!delegate||issue==null)
 // The header can outlive an animated page. Read the current staged
 // selection on click, including when both models have the same effort.
 val confirmSelection:()->Unit={
  val next=choice
  if(visible&&next!=null&&!vm.activeBusy&&next.source in vm.accounts&&next in vm.models&&(!delegate||vm.orchestrationIssue==null)){
   vm.select(next,level.takeIf{it in next.efforts}?:"inherit")
   vm.orchestration=delegate
   vm.fastFor=next.key.takeIf{fast&&next.supportsFast}
  }
 }
 fun close(){vm.sheet=PocketSheet.None}
 fun back(){
  page=when{
   page==start->{close();return}
   page==PickerPage.Pins->parent
   else->start
  }
 }
 val motion=LocalMotion.current
 val style=LocalLook.current.motion
 val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
 if(host!=null)LaunchedEffect(page){
  if(page!=PickerPage.Library&&vm.sheet==PocketSheet.Models)host.editor?.requestFocus()
 }
 ModelSheet(vm,host,::back){
  Box(Modifier.fillMaxWidth().heightIn(min=48.dp),contentAlignment=Alignment.Center){
   Box(Modifier.align(Alignment.CenterStart)){
    if(page==start)Round(R.drawable.ic_x,bi("Закрыть","Close"),Color.Transparent,Ink,48,20,::close)
    else Round(R.drawable.ic_arrow_left,bi("Назад","Back"),Color.Transparent,Ink,48,20,::back)
   }
   Text(if(page==PickerPage.Library&&start==PickerPage.Library)PickerPage.Main.title else page.title,
    Modifier.padding(horizontal=65.dp).semantics{heading()},fontWeight=Bold,fontSize=16.sp,
    color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
   if(page==PickerPage.Pins){
    Text(bi("Готово","Done"),Modifier.align(Alignment.CenterEnd).clip(rounded(14)).clickable(onClick=touch(::back))
      .padding(horizontal=6.dp,vertical=15.dp),fontSize=14.sp,fontWeight=Medium,color=Sky)
   }else if(accounts.isNotEmpty()){
    Text(bi("Готово","Done"),Modifier.align(Alignment.CenterEnd).clip(rounded(14))
     .clickable(enabled=allowed,role=Role.Button,onClick=touch(confirmSelection)).padding(horizontal=6.dp,vertical=15.dp),
     fontSize=14.sp,fontWeight=Medium,color=if(allowed)Sky else Quiet)
   }
  }
  if(vm.activeBusy)Text(bi("Дождитесь завершения задачи","Wait for the task to finish"),fontSize=13.sp,color=Muted)
  Spacer(Modifier.height(9.dp))
  if(accounts.isEmpty()){
   Message(bi("Нет подключений","No connections")){
    EmptyAction(bi("Подключить провайдера","Connect provider")){if(vm.leaveProject()){close();vm.tab=Tabs.Providers}}
   }
   return@ModelSheet
  }
  val height=(LocalConfiguration.current.screenHeightDp*.66f).dp.coerceAtLeast(270.dp)
  val sort={parent=page;page=PickerPage.Pins}
  AnimatedContent(page,modifier=Modifier.fillMaxWidth().heightIn(max=height).weight(1f,fill=false),
   contentAlignment=Alignment.TopCenter,transitionSpec={
    val forward=(targetState.ordinal>initialState.ordinal)!=rtl
    when(style){
     Motion.OFF->(EnterTransition.None togetherWith ExitTransition.None) using null
     Motion.CALM->(fadeIn(tween(110)) togetherWith fadeOut(tween(105))) using null
     Motion.FULL->sectionChange(forward) using SizeTransform{_,_->tween(220,easing=LinearOutSlowInEasing)}
    }
   },label="Model pages"){screen->
   when(screen){
    PickerPage.Main->{
     Column{
      LazyColumn(Modifier.fillMaxWidth().weight(1f,false).selectableGroup(),state=quickList,verticalArrangement=Arrangement.spacedBy(2.dp)){
       itemsIndexed(quick,key={_,m->m.key}){i,m->
        ModelTile(m,m==selected,i,quick.size,{choice=m}){
         if(m.key in vm.favourites)Glyph(R.drawable.ic_pin,Muted,15,mod=Modifier.padding(end=14.dp))
        }
       }
      }
      if(quick.isEmpty())Message(bi("Обновите список моделей у провайдера","Refresh the provider’s model list"))
      Spacer(Modifier.height(12.dp))
      SettingGroup(Surface2){
       if(selected!=null&&selected in quick){
        Item(R.drawable.ic_sliders_horizontal,PickerPage.Effort.title,extra=if(delegate)"Orchestration" else levels[level]?:bi("Авто","Auto")){
         page=PickerPage.Effort
        }
        Rule()
       }
       Item(R.drawable.ic_search,PickerPage.Library.title){only=false;page=PickerPage.Library}
       if(pins.isNotEmpty()){
        Rule()
        Item(R.drawable.ic_pin,PickerPage.Pins.title,extra=pins.size.toString()){sort()}
       }
      }
     }
    }
    PickerPage.Library->{
     val list=rememberLazyListState()
     LaunchedEffect(query,source,only){list.scrollToItem(0)}
     Column{
      Row(verticalAlignment=Alignment.CenterVertically){
       Box(Modifier.weight(1f)){Field(query,bi("Поиск среди моделей","Search models"),R.drawable.ic_search){query=it}}
       if(pins.isNotEmpty())Round(R.drawable.ic_settings_2,bi("Настроить закреплённые","Manage pinned models"),Color.Transparent,Ink,48,20,sort)
      }
      LazyRow(Modifier.padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
       item{Tag(bi("Все","All"),source.isEmpty()&&(!only||pins.isEmpty())){source="";only=false}}
       if(pins.isNotEmpty())item{Tag(PickerPage.Pins.title,only,R.drawable.ic_pin){only=!only}}
       items(accounts,key={it.id}){v->Tag(v.name,v.id==source,v.icon){source=if(source==v.id)"" else v.id;only=false}}
      }
      LazyColumn(Modifier.fillMaxWidth().weight(1f,false).selectableGroup(),state=list,verticalArrangement=Arrangement.spacedBy(2.dp)){
       if(subset.isEmpty())item{Message(bi("Модели не найдены","No models found"))}
       itemsIndexed(subset,key={_,m->m.key}){i,m->
        ModelTile(m,m==selected,i,subset.size,{
         choice=m
         if(!legacy&&start==PickerPage.Main){
          fromLibrary=m
          val index=suggestions.indexOf(m).takeIf{it>=0}?:suggestions.size
          if(quickList.layoutInfo.visibleItemsInfo.none{it.index==index})quickList.requestScrollToItem(index)
          page=PickerPage.Main
         }
        }){
         val pin=m.key in vm.favourites
         Round(if(pin)R.drawable.ic_pin_off else R.drawable.ic_pin,(if(pin)bi("Открепить ","Unpin ") else bi("Закрепить ","Pin "))+m.name,
          Color.Transparent,if(pin)Sky else Muted,48,18){
          vm.favorite(m)
          if(vm.favourites.isEmpty())only=false
         }
        }
       }
      }
     }
    }
    PickerPage.Pins->Column{
     SettingGroup(Surface2){
      Item(R.drawable.ic_eye_off,bi("Скрыть остальные","Hide other models"),toggle=vm.pinnedOnly){
       if(pins.isNotEmpty()){vm.showPinnedOnly(!vm.pinnedOnly);only=vm.pinnedOnly&&legacy}
      }
     }
     Spacer(Modifier.height(12.dp))
     LazyColumn(Modifier.fillMaxWidth().weight(1f,false),verticalArrangement=Arrangement.spacedBy(2.dp)){
      if(pins.isEmpty())item{Message(bi("Нет закреплённых моделей","No pinned models"))}
      itemsIndexed(pins,key={_,m->m.key}){i,m->
       Row(Modifier.then(if(motion)Modifier.animateItem() else Modifier).modelFace(i,pins.size)
        .padding(start=13.dp),verticalAlignment=Alignment.CenterVertically){
        ModelLabel(m,false,Modifier.weight(1f))
        if(i>0)Round(R.drawable.ic_arrow_up,bi("Поднять ","Move up ")+m.name,Color.Transparent,Ink,48,18){vm.swapPins(m,pins[i-1])}
        else Spacer(Modifier.width(48.dp))
        if(i<pins.lastIndex)Round(R.drawable.ic_arrow_down,bi("Опустить ","Move down ")+m.name,Color.Transparent,Ink,48,18){vm.swapPins(m,pins[i+1])}
        else Spacer(Modifier.width(48.dp))
        Round(R.drawable.ic_pin_off,bi("Открепить ","Unpin ")+m.name,Color.Transparent,Muted,48,18){vm.favorite(m);if(vm.favourites.isEmpty())only=false}
       }
      }
     }
    }
    PickerPage.Effort->Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).semantics{contentDescription=bi("Уровень рассуждения","Reasoning level")}){
     SettingGroup(Surface2){
      options.forEachIndexed{i,opt->
       if(i>0)Rule()
       val checked=if(delegate)opt.orchestration else opt.effort==level
       val locked=opt.orchestration&&issue!=null
       Row(Modifier.fillMaxWidth().settingTile().selectable(checked,role=Role.RadioButton,onClick=touch{
        if(locked){
         close()
         if(!vm.editing)vm.sheet=PocketSheet.Access else vm.panel=PocketPanel.Agent
        }else{
         delegate=opt.orchestration
         opt.effort?.let{level=it}
         if(start==PickerPage.Main)page=PickerPage.Main
        }
       }).heightIn(min=49.dp).padding(horizontal=15.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)){
        if(opt.orchestration)Glyph(R.drawable.ic_sparkles,Sky,20)
        Column(Modifier.weight(1f)){
         Text(opt.label,color=if(checked)Sky else Ink,fontWeight=Medium,fontSize=15.sp)
         if(opt.orchestration)Text(issue?:bi("На один запрос · выше расход токенов","One request · higher token usage"),color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        if(locked)Glyph(R.drawable.ic_chevron_right,Muted,17) else if(checked)Glyph(R.drawable.ic_check,Sky,21)
       }
      }
     }
     if(selected?.supportsFast==true){
      Spacer(Modifier.height(12.dp))
      SettingGroup(Surface2){
       Item(R.drawable.ic_zap,"Fast",bi("Приоритет на один запрос","Priority for one request"),toggle=fast){
        if(fast)fast=false else confirm=true
       }
      }
     }
    }
   }
  }
 }
 if(confirm)Confirm(bi("Включить Fast?","Enable Fast?"),bi("Приоритетная обработка в OpenAI может стоить дороже или быстрее расходовать лимит.","OpenAI priority processing may cost more or use your allowance faster."),
  bi("Включить","Enable"),{confirm=false}){fast=true;confirm=false}
}

@Composable private fun Modifier.modelFace(index:Int,count:Int):Modifier{
 val radius=LocalLook.current.corners.factor
 val a=((if(index==0)17 else 4)*radius).dp
 val b=((if(index==count-1)17 else 4)*radius).dp
 return fillMaxWidth().clip(RoundedCornerShape(a,a,b,b)).pane(Surface2,4)
}

@Composable private fun ModelTile(m:Model,checked:Boolean,index:Int,count:Int,choose:()->Unit,end:@Composable ()->Unit){
 val vendor=vendor(m.source)
 Row(Modifier.modelFace(index,count),verticalAlignment=Alignment.CenterVertically){
  Row(Modifier.weight(1f).selectable(checked,role=Role.RadioButton,onClick=touch(choose))
   .padding(start=12.dp,end=10.dp).heightIn(min=58.dp),
   verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
   Box(Modifier.size(33.dp).background(vendor.tint.copy(.13f),rounded(12)),contentAlignment=Alignment.Center){Brand(vendor,19)}
   ModelLabel(m,checked,Modifier.weight(1f))
   // Reserve the checkmark width so long names do not reflow on selection.
   if(checked)Glyph(R.drawable.ic_check,Sky,21) else Spacer(Modifier.size(21.dp))
  }
  end()
 }
}

@Composable private fun ModelLabel(m:Model,checked:Boolean,modifier:Modifier){
 Column(modifier.padding(vertical=9.dp)){
  Text(m.name,fontWeight=Medium,fontSize=15.sp,lineHeight=20.sp,color=if(checked)Sky else Ink,
   maxLines=2,overflow=TextOverflow.Ellipsis)
  Text(listOfNotNull(vendor(m.source).name,m.contextLabel).joinToString("  ·  "),color=if(checked)Sky else Muted,
   fontSize=12.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
 }
}
