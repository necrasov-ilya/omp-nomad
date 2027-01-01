package dev.nksv.omp

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlin.math.atan2

private val colors=listOf(Color(0xff7965df),Color(0xff4593ed),Color(0xff33bdad),Color(0xffed8370),
 Color(0xffe9ad45),Color(0xff80b554),Color(0xffc477cf),Color(0xff309bb8),Color(0xff949dae))
private val StorageGroup.color get()=colors[ordinal]
private data class Segment(val group:StorageGroup,val start:Float,val sweep:Float)

@Composable private fun SizeRing(info:StorageInfo,selected:StorageGroup?,select:(StorageGroup?)->Unit){
 val ctx=LocalContext.current
 val arcs=remember(info){
  var angle=0f
  info.breakdown.mapNotNull{(group,amount)->
   if(amount<=0L)null else{
    val sweep=360f*(amount.toDouble()/info.total).toFloat()
    Segment(group,angle,sweep).also{angle+=sweep}
   }
  }
 }
 val motion=LocalMotion.current
 val expansion=StorageGroup.entries.map{group->
  val target=if(group==selected)1f else 0f
  if(motion)animateFloatAsState(target,label="Storage segment") else rememberUpdatedState(target)
 }
 val empty=Surface2
 Box(Modifier.fillMaxWidth().padding(vertical=10.dp),contentAlignment=Alignment.Center){
  Canvas(Modifier.size(190.dp).graphicsLayer().testTag("storage-chart").pointerInput(arcs,selected){
   detectTapGestures{p->
    val x=p.x-size.width/2
    val y=p.y-size.height/2
    val d=Offset(x,y).getDistance()
    if(d<size.width*.32f){select(null);return@detectTapGestures}
    val angle=(Math.toDegrees(atan2(y.toDouble(),x.toDouble()))+450.0).rem(360.0).toFloat()
    select(arcs.firstOrNull{angle>=it.start&&angle<it.start+it.sweep}?.group?.takeUnless{it==selected})
   }
  }){
   val width=20.dp.toPx()
   val radius=size.minDimension*.407f
   drawCircle(empty,radius,style=Stroke(width))
   for(arc in arcs){
    val ring=radius+expansion[arc.group.ordinal].value*6.dp.toPx()
    val gap=if(arcs.size>1)minOf(.9f,arc.sweep*.12f) else 0f
    drawArc(arc.group.color,arc.start-90f+gap/2,arc.sweep-gap,false,
     topLeft=center-Offset(ring,ring),size=Size(2*ring,2*ring),
     alpha=if(selected==null||arc.group==selected)1f else .32f,style=Stroke(width))
   }
  }
  Column(Modifier.widthIn(max=130.dp),horizontalAlignment=Alignment.CenterHorizontally){
   val bytes=selected?.let{info.breakdown[it]}?:info.total
   Text(Formatter.formatShortFileSize(ctx,bytes),color=Ink,fontSize=21.sp,fontWeight=Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
   Text(selected?.caption?:bi("Данные Bivak","Bivak data"),color=Muted,fontSize=12.sp,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
  }
 }
}

private val StorageGroup.caption get()=when(this){
 StorageGroup.Projects->bi("Файлы и вложения","Files and attachments")
 StorageGroup.System->bi("Среда и инструменты","Environment and tools")
 else->label
}
private enum class StoragePage(val ru:String,val en:String,val icon:Int){
 Main("Хранилище","Storage",R.drawable.ic_hard_drive),
 Projects("Проекты","Projects",R.drawable.ic_folder),
 Chats("Чаты","Chats",R.drawable.ic_messages_square),
 Files("Крупные файлы","Largest files",R.drawable.ic_files),
 Tools("Наборы инструментов","Tool sets",R.drawable.ic_box);
 val title get()=bi(ru,en)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CacheSlider(title:String,tag:String,values:List<Int>,value:Int,
 enabled:Boolean,label:(Int)->String,save:(Int)->Unit){
 var index by remember(value){mutableIntStateOf(values.indexOf(value).coerceAtLeast(0))}
 val caption=label(values[index])
 val tint=if(enabled)Sky else Quiet
 val off=Ink.copy(alpha=.12f)
 val tick=Panel
 Column(Modifier.fillMaxWidth().settingTile().padding(horizontal=16.dp).padding(top=14.dp,bottom=3.dp)){
  Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
   Text(title,Modifier.weight(1f),fontSize=15.sp,color=Ink,lineHeight=20.sp)
   Text(caption,color=tint,fontSize=14.sp,fontWeight=Medium)
  }
  Slider(value=index.toFloat(),enabled=enabled,onValueChange={index=it.roundToInt()},
   onValueChangeFinished={if(values[index]!=value)save(values[index])},
   valueRange=0f..values.lastIndex.toFloat(),steps=values.size-2,
   modifier=Modifier.fillMaxWidth().testTag(tag).semantics{contentDescription=title;stateDescription=caption},
   thumb={Box(Modifier.size(21.dp).background(tint,CircleShape))},
   track={
    Canvas(Modifier.fillMaxWidth().height(6.dp)){
     val rtl=layoutDirection==LayoutDirection.Rtl
     val active=size.width*index/values.lastIndex
     drawRoundRect(off,cornerRadius=CornerRadius(size.height))
     drawRoundRect(tint,Offset(if(rtl)size.width-active else 0f,0f),Size(active,size.height),CornerRadius(size.height))
     for(i in 1 until values.lastIndex){
      val x=size.width*i/values.lastIndex
      drawCircle(if(i<index)tick else tint,1.8.dp.toPx(),Offset(if(rtl)size.width-x else x,size.height/2))
     }
    }
   })
 }
}

@Composable private fun Breakdown(info:StorageInfo,selected:StorageGroup?,select:(StorageGroup?)->Unit){
 val ctx=LocalContext.current
 SizeRing(info,selected,select)
 Text(bi("Свободно на устройстве","Available on device")+" · "+Formatter.formatShortFileSize(ctx,info.free),
  Modifier.fillMaxWidth().padding(bottom=14.dp),textAlign=TextAlign.Center,color=Muted,fontSize=13.sp)
 if(info.total==0L)return
 Group{
  info.breakdown.forEach{(group,amount)->
   val active=group==selected
   val ratio=amount*100.0/info.total
   val share=when{ratio<1->"<1%";ratio>99&&amount<info.total->">99%";else->"${ratio.roundToInt()}%"}
   Row(Modifier.fillMaxWidth().background(if(active)group.color.copy(alpha=.11f) else Color.Transparent)
    .semantics{this.selected=active}.clickable(role=Role.Button,onClick=touch{select(if(active)null else group)})
    .heightIn(min=44.dp).padding(horizontal=15.dp,vertical=8.dp),
    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
    Dot(group.color,10)
    Text(group.caption,Modifier.weight(1f),fontSize=14.sp,lineHeight=18.sp,color=Ink)
    Text(share,color=Muted,fontSize=12.sp)
    Text(Formatter.formatShortFileSize(ctx,amount),fontSize=14.sp,color=Ink,fontWeight=Medium)
   }
  }
 }
}

@Composable internal fun StoragePanel(vm:Pocket){
 val engine=vm.engine
 val context=vm.ctx
 fun format(n:Long)=Formatter.formatShortFileSize(context,n)
 var refresh by remember{mutableIntStateOf(0)}
 var page by rememberSaveable{mutableStateOf(StoragePage.Main)}
 var selected by remember{mutableStateOf<StorageGroup?>(null)}
 var removing by remember{mutableStateOf<ToolSet?>(null)}
 var clearing by remember{mutableStateOf(false)}
 var confirm by remember{mutableStateOf(false)}
 var limit by remember{mutableIntStateOf(vm.prefs.getInt(CacheMbKey,1024))}
 var days by remember{mutableIntStateOf(vm.prefs.getInt(CacheDaysKey,30))}
 val scope=rememberCoroutineScope()
 val enabled=!vm.busy&&!vm.importing&&!vm.oauth.busy&&!vm.setup.active&&!engine.updates.busy&&!engine.packagesBusy&&!clearing
 val snapshot by produceState<StorageInfo?>(null,refresh,enabled,clearing,vm.setup.ready,vm.sheet){
  if(clearing||vm.sheet!=PocketSheet.None)return@produceState
  val projects=vm.projects
  val chats=vm.chats
  value=withContext(Dispatchers.IO){engine.inventory(projects,chats)}
 }
 val mainState=rememberLazyListState()
 val back:()->Unit={if(page==StoragePage.Main)vm.panel=PocketPanel.None else page=StoragePage.Main}
 BackHandler(page!=StoragePage.Main&&vm.sheet==PocketSheet.None,onBack=back)
 fun clean(groups:Set<StorageGroup>?=null){
  if(!enabled)return
  scope.launch{
   clearing=true
   try{
    if(groups==null)withContext(Dispatchers.IO){engine.trimCaches()}
    else{
     val reclaimed=withContext(Dispatchers.IO){engine.clearCaches(groups)}
     vm.toast(bi("Освобождено","Freed")+" · "+format(reclaimed))
    }
   }finally{if(isActive){selected=null;clearing=false;refresh++}}
  }
 }
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Head(page.title,onBack=back)
  val info=snapshot
  if(info==null){
   Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator(color=Sky)}
   return@Column
  }
  val purgeable=info.breakdown.filterKeys{it.purgeable}
  SectionContent(page,Modifier.weight(1f)){shown->
   val state=if(shown==StoragePage.Main)mainState else rememberLazyListState()
   var count by rememberSaveable(shown){mutableIntStateOf(12)}
   val rows=remember(info,shown){when(shown){
    StoragePage.Projects->info.projects
    StoragePage.Chats->info.chats
    StoragePage.Files->info.files
    StoragePage.Tools->info.packages.entries.sortedByDescending{it.value}.map{StorageRow(it.key,it.value,it.key)}
    else->emptyList()
   }}
   LazyColumn(Modifier.widthIn(max=640.dp).fillMaxSize().testTag("storage-list"),state,
    contentPadding=PaddingValues(start=15.dp,end=15.dp,top=6.dp,bottom=24.dp)){
    if(shown==StoragePage.Main){
     item{Breakdown(info,selected?.takeIf{it in info.breakdown}){selected=it}}
     if(purgeable.isNotEmpty())item{
      Spacer(Modifier.height(12.dp))
      Primary(bi("Очистить кеш","Clear cache")+" · "+format(purgeable.values.sum()),enabled,icon=R.drawable.ic_trash_2){confirm=true}
     }
     item{
      Section(bi("Кеш pip и npm","pip & npm cache"))
      SettingGroup{
       CacheSlider(bi("Лимит кеша","Cache limit"),"storage-limit",cacheLimits,limit,enabled,
        {when(it){0->bi("Без лимита","Unlimited");512->bi("512 МБ","512 MB");else->"${it/1024} "+bi("ГБ","GB")}}){
         limit=it;vm.prefs.edit().putInt(CacheMbKey,it).apply();clean()
        }
       Rule()
       CacheSlider(bi("Автоочистка","Auto-clear"),"storage-age",cacheAges,days,enabled,
        {when(it){0->bi("Никогда","Never");3->bi("3 дня","3 days");else->"$it "+bi("дней","days")}}){
         days=it;vm.prefs.edit().putInt(CacheDaysKey,it).apply();clean()
        }
      }
      Text(bi("Сначала удаляются самые старые файлы кеша. Проекты и чаты сохраняются.",
       "The oldest cached files go first. Your projects and chats are kept."),Modifier.padding(start=5.dp,end=5.dp,top=8.dp),color=Muted,fontSize=12.sp,lineHeight=17.sp)
     }
     if(info.projects.isNotEmpty()||info.chats.isNotEmpty()||info.files.isNotEmpty())item{
      Section(bi("Ваши данные","Your data"))
      SettingGroup{
       listOf(StoragePage.Projects to info.projects,StoragePage.Chats to info.chats,StoragePage.Files to info.files)
        .filter{it.second.isNotEmpty()}.forEachIndexed{i,(target,entries)->
         if(i>0)Rule()
         Item(target.icon,target.title,extra=if(target==StoragePage.Files)format(entries.first().bytes) else entries.size.toString()){page=target}
        }
      }
     }
     item{
      Section(bi("Компоненты","Components"))
      SettingGroup{
       Item(R.drawable.ic_terminal,bi("Среда OMP","OMP environment"),extra=info.size(StorageGroup.System,::format)){vm.sheet=PocketSheet.Runtime}
       Rule()
       Box(Modifier.testTag("storage-tools")){
        Item(StoragePage.Tools.icon,StoragePage.Tools.title,extra=info.size(StorageGroup.Tools,::format)){page=StoragePage.Tools}
       }
       Rule()
       Item(R.drawable.ic_mic,bi("Голосовой пакет","Voice pack"),extra=info.size(StorageGroup.Voice,::format)){vm.sheet=PocketSheet.Voice}
      }
     }
    }else{
     if(shown==StoragePage.Tools)item{
      Spacer(Modifier.height(8.dp))
      SettingGroup{
       if(!vm.setup.ready){
        Item(R.drawable.ic_terminal,bi("Установить среду OMP","Install OMP environment"),tint=Sky){vm.sheet=PocketSheet.Runtime}
        Rule()
       }
       ToolSet.entries.forEachIndexed{i,tool->
        if(i>0)Rule()
        val installed=tool in engine.installedTools
        val available=enabled&&vm.setup.ready
        Item(if(installed)R.drawable.ic_check_circle_2 else R.drawable.ic_download,tool.title,
         tint=if(available)Ink else Muted,extra=if(installed)bi("Удалить","Remove") else bi("Установить","Install"),arrow=false){
         if(!vm.setup.ready)vm.sheet=PocketSheet.Runtime
         else if(available){if(installed)removing=tool else vm.changeTools(setOf(tool),true)}
        }
       }
      }
      if(engine.packagesBusy)LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=12.dp),color=Sky)
      if(engine.packageError.isNotEmpty())Text(engine.packageError,color=Alarm,fontSize=13.sp)
     }
     if(rows.isNotEmpty())item{Section(when(shown){
      StoragePage.Tools->bi("Пакеты Alpine","Alpine packages")
      StoragePage.Files->bi("По размеру · до 250 файлов","By size · up to 250 files")
      else->bi("По размеру","By size")
     })}
     items(rows.take(count)){entry->
      val readOnly=shown==StoragePage.Tools
      val click=if(readOnly)Modifier else Modifier.clickable(role=Role.Button,onClick=touch{
       when(shown){
        StoragePage.Projects->vm.openProject(entry.owner,focusInput=false)
        StoragePage.Chats->vm.chats.firstOrNull{it.id==entry.owner}?.let{vm.open(it)}
        StoragePage.Files->{
         val project=vm.projects.find{it.id==entry.owner}
         if(project==null&&vm.active.workspaceId!=entry.owner)vm.chats.firstOrNull{it.workspaceId==entry.owner}?.let{vm.open(it)}
         if(project!=null||vm.active.workspaceId==entry.owner)vm.openFile(entry.name,project)
         else vm.toast(bi("Файл недоступен","File unavailable"))
        }
        else->Unit
       }
      })
      Row(Modifier.fillMaxWidth().then(click).heightIn(min=48.dp).padding(horizontal=6.dp,vertical=9.dp),
       verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
       Glyph(if(readOnly)R.drawable.ic_code_2 else shown.icon,Muted,17)
       Text(entry.name,Modifier.weight(1f),fontSize=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis,color=Ink)
       Text(format(entry.bytes),color=Muted,fontSize=13.sp)
      }
     }
     if(rows.size>count)item{
      TextButton(onClick={count+=12},modifier=Modifier.fillMaxWidth()){Text(bi("Показать ещё","Show more"),color=Sky)}
     }
    }
    item{Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))}
   }
  }
  if(confirm){
   var chosen by remember{mutableStateOf(purgeable.keys)}
   val total=chosen.sumOf{purgeable[it]?:0L}
   AlertDialog(onDismissRequest={confirm=false},containerColor=Panel,title={Text(bi("Очистить кеш?","Clear cache?"),color=Ink)},
    text={Column{
     purgeable.forEach{(group,size)->
      Row(Modifier.fillMaxWidth().clickable{chosen=if(group in chosen)chosen-group else chosen+group},
       verticalAlignment=Alignment.CenterVertically){
       Checkbox(group in chosen,onCheckedChange=null,modifier=Modifier.padding(end=12.dp))
       Text(group.label,Modifier.weight(1f).padding(vertical=12.dp),color=Ink,fontSize=14.sp)
       Text(format(size),color=Muted,fontSize=13.sp)
      }
     }
     Text(bi("Проекты, вложения и чаты останутся на месте.","Projects, attachments and chats will be kept."),color=Muted,fontSize=13.sp)
    }},confirmButton={TextButton(enabled=enabled&&total>0,onClick={confirm=false;clean(chosen)}){
     Text(bi("Очистить","Clear")+" · "+format(total))}},
    dismissButton={TextButton(onClick={confirm=false}){Text(bi("Отмена","Cancel"))}})
  }
  removing?.let{tool->Confirm(bi("Удалить набор?","Remove tool set?"),tool.title,bi("Удалить","Remove"),{removing=null}){
   removing=null;vm.changeTools(setOf(tool),false)
  }}
 }
}
private fun StorageInfo.size(group:StorageGroup,format:(Long)->String)=groups[group]?.takeIf{it>0L}?.let(format).orEmpty()
