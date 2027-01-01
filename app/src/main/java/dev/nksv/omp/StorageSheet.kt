package dev.nksv.omp

import android.text.format.Formatter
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
  info.groups.mapNotNull{(group,amount)->
   if(amount<=0L)null else{
    val sweep=360f*(amount.toDouble()/info.total).toFloat()
    Segment(group,angle,sweep).also{angle+=sweep}
   }
  }
 }
 val motion=LocalMotion.current
 val expansion=StorageGroup.entries.map{group->
  val target=if(group==selected)1f else 0f
  val t by animateFloatAsState(target,label="Storage segment")
  if(motion)t else target
 }
 val empty=Surface2
 Box(Modifier.fillMaxWidth().padding(vertical=10.dp),contentAlignment=Alignment.Center){
  Canvas(Modifier.size(196.dp).pointerInput(arcs,selected){
   detectTapGestures{p->
    val x=p.x-size.width/2
    val y=p.y-size.height/2
    val d=Offset(x,y).getDistance()
    if(d<size.width*.32f){select(null);return@detectTapGestures}
    val angle=(Math.toDegrees(atan2(y.toDouble(),x.toDouble()))+450.0).rem(360.0).toFloat()
    select(arcs.firstOrNull{angle>=it.start&&angle<it.start+it.sweep}?.group?.takeUnless{it==selected})
   }
  }){
   val width=19.dp.toPx()
   val radius=size.minDimension*.407f
   drawCircle(empty,radius,style=Stroke(width))
   for(arc in arcs){
    val ring=radius+expansion[arc.group.ordinal]*6.dp.toPx()
    val gap=if(arcs.size>1)minOf(.9f,arc.sweep*.12f) else 0f
    drawArc(arc.group.color,arc.start-90f+gap/2,arc.sweep-gap,false,
     topLeft=center-Offset(ring,ring),size=Size(2*ring,2*ring),
     alpha=if(selected==null||arc.group==selected)1f else .32f,style=Stroke(width))
   }
  }
  Column(Modifier.widthIn(max=130.dp),horizontalAlignment=Alignment.CenterHorizontally){
   val bytes=selected?.let{info.groups[it]}?:info.total
   Text(Formatter.formatShortFileSize(ctx,bytes),color=Ink,fontSize=20.sp,fontWeight=Bold,maxLines=1)
   Text(selected?.label?:bi("Данные Bivak","Bivak data"),color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
  }
 }
}

@Composable private fun StorageChips(values:List<String>,index:Int,onChange:(Int)->Unit){
 Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=6.dp),
  horizontalArrangement=Arrangement.spacedBy(6.dp)){
  values.forEachIndexed{i,name->
   val active=i==index
   Text(name,color=if(active)OnBlue else Ink,fontSize=13.sp,maxLines=1,
    modifier=Modifier.semantics{selected=active}.pane(if(active)Blue else Surface2,20)
     .clickable(role=Role.Button,onClick=touch{onChange(i)}).padding(horizontal=14.dp,vertical=11.dp))
  }
 }
}

@Composable private fun UsageRow(title:String,detail:String,icon:Int,action:(()->Unit)?=null){
 val behavior=if(action==null)Modifier else Modifier.clickable(role=Role.Button,onClick=touch(action))
 Row(Modifier.fillMaxWidth().then(behavior).padding(vertical=11.dp,horizontal=4.dp),
  verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Glyph(icon,Muted,17)
  Text(title,Modifier.weight(1f),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink)
  Text(detail,color=if(action==null)Muted else Sky,fontSize=13.sp)
 }
}

@Composable internal fun StorageSheet(vm:Pocket){
 val engine=vm.engine
 val context=vm.ctx
 fun format(n:Long)=Formatter.formatShortFileSize(context,n)
 var refresh by remember{mutableIntStateOf(0)}
 var selected by remember{mutableStateOf<StorageGroup?>(null)}
 var purge by remember{mutableStateOf(StorageGroup.entries.filter{it.purgeable}.toSet())}
 var tab by remember{mutableIntStateOf(0)}
 var removing by remember{mutableStateOf<ToolSet?>(null)}
 var clearing by remember{mutableStateOf(false)}
 var confirm by remember{mutableStateOf(false)}
 var limit by remember{mutableIntStateOf(vm.prefs.getInt(CacheMbKey,1024))}
 var days by remember{mutableIntStateOf(vm.prefs.getInt(CacheDaysKey,30))}
 val scope=rememberCoroutineScope()
 val enabled=!vm.busy&&!vm.importing&&!vm.oauth.busy&&!vm.setup.active&&!engine.updates.busy&&!engine.packagesBusy&&!clearing
 val snapshot by produceState<StorageInfo?>(null,refresh,enabled,vm.setup.ready){
  val projects=vm.projects
  val chats=vm.chats
  value=withContext(Dispatchers.IO){engine.inventory(projects,chats)}
 }
 fun trim(){
  if(!enabled)return
  scope.launch{
   clearing=true
   try{withContext(Dispatchers.IO){engine.trimCaches()}}
   finally{clearing=false;refresh++}
  }
 }
 Sheet(vm,bi("Хранилище","Storage")){
  val info=snapshot
  if(info==null){
   Box(Modifier.fillMaxWidth().height(220.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(color=Sky)}
   return@Sheet
  }
  val total=purge.sumOf{info.groups[it]?:0L}
  LazyColumn(Modifier.fillMaxWidth()){
   item{
    SizeRing(info,selected){selected=it}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center){
     Text(bi("Свободно на устройстве","Available on device")+" · "+format(info.free),color=Muted,fontSize=13.sp)
    }
    Spacer(Modifier.height(14.dp))
   }
   items(info.groups.entries.sortedByDescending{it.value},key={it.key.name}){(group,size)->
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=touch{
     selected=group.takeUnless{it==selected}
    }).heightIn(min=41.dp).padding(horizontal=5.dp),
     verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
     Spacer(Modifier.size(10.dp).background(group.color,CircleShape))
     Text(group.label,color=if(group==selected)Sky else Ink,fontWeight=if(group==selected)Medium else null,
      fontSize=14.sp,modifier=Modifier.weight(1f))
     Text(format(size),color=Muted,fontSize=13.sp)
     if(group.purgeable){
      Checkbox(group in purge,onCheckedChange={purge=if(it)purge+group else purge-group},
       colors=CheckboxDefaults.colors(checkedColor=Blue,checkmarkColor=OnBlue))
     }
    }
   }
   item{
    Spacer(Modifier.height(10.dp))
    Primary(bi("Очистить кеш","Clear cache")+" · "+format(total),enabled&&total>0){confirm=true}
    Section(bi("Лимит кеша pip и npm","pip & npm cache limit"))
    val sizes=listOf(512,1024,2048,5120,10240,0)
    StorageChips(sizes.map{when(it){
     0->bi("Без лимита","Unlimited")
     512->bi("512 МБ","512 MB")
     else->"${it/1024} "+bi("ГБ","GB")
    }},sizes.indexOf(limit)){limit=sizes[it];vm.prefs.edit().putInt(CacheMbKey,limit).apply();trim()}
    Section(bi("Автоочистка кеша","Clear cache after"))
    val ages=listOf(3,7,14,30,0)
    StorageChips(ages.map{if(it==0)bi("Никогда","Never") else "$it "+bi("дн.","days")},ages.indexOf(days)){
     days=ages[it];vm.prefs.edit().putInt(CacheDaysKey,days).apply();trim()
    }
    Text(bi("Очищаются только временные файлы и кеш инструментов. Проекты, вложения и чаты сохраняются.",
     "Only temporary files and package caches can be cleared. Projects, attachments and chats are kept."),
     color=Muted,fontSize=12.sp,lineHeight=17.sp,modifier=Modifier.padding(vertical=8.dp))
    UsageRow(bi("Среда OMP","OMP environment"),bi("Управление","Manage"),R.drawable.ic_terminal){vm.sheet=PocketSheet.Runtime}
    UsageRow("TinyASR",bi("Управление","Manage"),R.drawable.ic_mic){vm.sheet=PocketSheet.Voice}
    StorageChips(listOf(bi("Проекты","Projects"),bi("Чаты","Chats"),bi("Файлы","Files"),bi("Пакеты","Packages")),tab){tab=it}
   }
   val rows=when(tab){0->info.projects;1->info.chats;2->info.files;else->emptyList()}
   if(tab<3){
    if(rows.isEmpty())item{Message(bi("Пока пусто","Nothing here yet"))}
    if(tab==2&&rows.size==250)item{Text(bi("250 самых больших файлов","250 largest files"),fontSize=12.sp,color=Muted)}
    items(rows){entry->
     UsageRow(entry.name,format(entry.bytes),if(tab==0)R.drawable.ic_folder else R.drawable.ic_file_text){
      when(tab){
       0->{vm.sheet=PocketSheet.None;vm.openProject(entry.owner,focusInput=false)}
       1->vm.chats.firstOrNull{it.id==entry.owner}?.let{vm.open(it)}
       else->{
        val project=vm.projects.find{it.id==entry.owner}
        if(project==null&&vm.active.workspaceId!=entry.owner){
         vm.chats.firstOrNull{it.workspaceId==entry.owner}?.let{vm.open(it)}
        }
        if(project!=null||vm.active.workspaceId==entry.owner)vm.openFile(entry.name,project)
       }
      }
     }
    }
   }else{
    item{
     if(!vm.setup.ready)Text(bi("Сначала установите среду OMP.","Install the OMP environment first."),fontSize=13.sp,color=Muted)
     if(engine.packagesBusy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Sky)
     if(engine.packageError.isNotEmpty())Text(engine.packageError,color=Alarm,fontSize=13.sp)
     Section(bi("Наборы инструментов","Tool sets"))
    }
    items(ToolSet.entries.toList()){tool->
     val installed=tool in engine.installedTools
     val label=if(installed)bi("Удалить","Remove") else bi("Установить","Install")
     UsageRow(tool.title,label,if(installed)R.drawable.ic_check_circle_2 else R.drawable.ic_download,
      if(!enabled||!vm.setup.ready)null else {{if(installed)removing=tool else vm.changeTools(setOf(tool),true)}})
    }
    if(info.packages.isNotEmpty())item{Section(bi("Пакеты Alpine","Alpine packages"))}
    items(info.packages.entries.sortedByDescending{it.value}){(name,amount)->UsageRow(name,format(amount),R.drawable.ic_code_2)}
   }
   item{Spacer(Modifier.height(16.dp))}
  }
  if(confirm)Confirm(bi("Очистить кеш?","Clear cache?"),
   purge.joinToString(", "){it.label}+" · "+format(total),bi("Очистить","Clear"),{confirm=false}){
   confirm=false
   if(enabled)scope.launch{
    clearing=true
    try{
     val reclaimed=withContext(Dispatchers.IO){engine.clearCaches(purge)}
     vm.toast(bi("Освобождено","Freed")+" · "+format(reclaimed))
    }finally{clearing=false;refresh++}
   }
  }
  removing?.let{tool->Confirm(bi("Удалить набор?","Remove tool set?"),tool.title,bi("Удалить","Remove"),{removing=null}){
   removing=null;vm.changeTools(setOf(tool),false)
  }}
 }
}
