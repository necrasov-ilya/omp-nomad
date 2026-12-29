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

@Composable fun Providers(vm:Pocket,drawer:()->Unit){
 var query by remember{mutableStateOf("")}
 val groups=remember(vm.models){vm.models.groupBy{it.source}}
 val list=remember(query,vm.accounts,vm.models){
  vendors.filter{v->query.isBlank()||v.name.contains(query,true)||v.sub.contains(query,true)||groups[v.id].orEmpty().any{it.id.contains(query,true)}}
 }
 Column(Modifier.fillMaxSize()){
  Head("Провайдеры",R.drawable.ic_align_left,drawer){ Round(R.drawable.ic_plus,"Свой сервер"){vm.prefsFor(customVendor)} }
  LazyColumn(Modifier.fillMaxWidth(),contentPadding=PaddingValues(start=17.dp,end=17.dp,bottom=22.dp)){
   item{
    Spacer(Modifier.height(9.dp))
    Field(query,"Поиск по названию или модели",R.drawable.ic_search){query=it}
   }
   if(list.isEmpty())item{Message("Ничего не найдено","Попробуйте другое название")}
   for(connected in listOf(true,false)){
    val vs=list.filter{(it.id in vm.accounts)==connected}
    if(vs.isEmpty())continue
    item{Row(Modifier.fillMaxWidth().padding(top=21.dp,bottom=12.dp,start=3.dp,end=3.dp),verticalAlignment=Alignment.CenterVertically){
     Text(if(connected)"Мои подключения" else "Каталог",color=Ink,fontSize=17.sp,fontWeight=Bold)
     Spacer(Modifier.weight(1f))
     val count=vs.sumOf{groups[it.id]?.size?:0}
     if(count>0) Text(nameFor(count),color=Quiet,fontSize=13.sp)
    }}
    if(connected){
     items(vs,key={"saved."+it.id}){v->
      Row(Modifier.fillMaxWidth().padding(bottom=11.dp).clip(rounded(24)).background(Brush.linearGradient(listOf(lerp(Panel,v.tint,.105f),Panel)))
       .border(1.dp,v.tint.copy(.22f),rounded(24)).clickable(onClick=touch{vm.pickModels(v.id)}).padding(15.dp),
       verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
       Brand(v,48)
       Column(Modifier.weight(1f)){
        Text(v.name,color=Ink,fontWeight=Bold,fontSize=16.sp)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
         Dot(if(vm.current?.source==v.id)Mint else v.tint,6)
         Text(if(vm.current?.source==v.id)vm.current?.name.orEmpty() else nameFor(groups[v.id]?.size?:0),fontSize=13.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
       }
       Round(R.drawable.ic_settings_2,"Настроить "+v.name,Color.White.copy(.065f),Ink,42,19){vm.prefsFor(v)}
      }
     }
    }else{
     items(vs.chunked(2)){row->
      Row(Modifier.fillMaxWidth().padding(bottom=11.dp),horizontalArrangement=Arrangement.spacedBy(11.dp)){
       row.forEach { v->
        Column(Modifier.weight(1f).clip(rounded(23)).background(Color(0xFF1A1A1D))
         .drawBehind{drawRect(Brush.radialGradient(listOf(v.tint.copy(.105f),Color.Transparent),Offset(size.width*.12f,0f),size.width*.94f))}
         .border(1.dp,LineColor,rounded(23)).clickable(onClick=touch{vm.prefsFor(v)}).padding(15.dp)){
         Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
          Brand(v,40);Spacer(Modifier.weight(1f))
          Box(Modifier.size(28.dp).background(Color.White.copy(.075f),CircleShape),contentAlignment=Alignment.Center){Glyph(R.drawable.ic_plus,Ink,17)}
         }
         Spacer(Modifier.height(18.dp))
         Text(v.name,color=Ink,fontWeight=Bold,fontSize=15.5.sp,lineHeight=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
         Spacer(Modifier.height(3.dp))
         Text(if(v==customVendor)"OpenAI API" else nameFor(groups[v.id]?.size?:0),fontSize=13.sp,color=Muted,maxLines=1)
        }
       }
       if(row.size==1)Spacer(Modifier.weight(1f))
      }
     }
    }
   }
   item{
    Text("Каталог OMP 19.8.9. Доступ к моделям зависит от вашего тарифа и ключа.",color=Quiet,fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.padding(5.dp,6.dp))
   }
  }
 }
}

@Composable fun ConnectionSheet(vm:Pocket){
 val v=vm.picked
 val custom=v==customVendor
 val has=v.id in vm.accounts
 var key by remember(v){mutableStateOf("")}
 var url by remember(v){mutableStateOf(if(has)vm.server else "")}
 var ids by remember(v){mutableStateOf(if(has)vm.customIds.joinToString("\n") else "")}
 var error by remember{mutableStateOf("")}
 var saving by remember{mutableStateOf(false)}
 var remove by remember{mutableStateOf(false)}
 val count=vm.models.count{it.source==v.id}
 val keyboard=LocalSoftwareKeyboardController.current
 fun submit(forget:Boolean){
  saving=true;keyboard?.hide()
  vm.saveProvider(v,key.trim(),url.trim().trimEnd('/'),ids.lines().flatMap{it.split(",")}.map{it.trim()}.filter{it.isNotBlank()}.distinct(),forget){
   saving=false;error=it.orEmpty()
  }
 }
 Sheet(vm,if(has)"Подключение" else "Новый провайдер"){
  Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=6.dp)){
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp),modifier=Modifier.padding(vertical=8.dp)){
    Brand(v,51)
    Column(Modifier.weight(1f)){
     Text(v.name,color=Ink,fontWeight=Bold,fontSize=21.sp)
     Text(when{custom->"Совместимый с OpenAI сервер";else->nameFor(count)+" в каталоге"},color=Muted,fontSize=14.sp)
    }
   }
   if(custom){
    Section("Базовый адрес API")
    Field(url,"http://192.168.1.10:8080/v1",R.drawable.ic_globe){url=it}
    Section("ID моделей, по одному в строке")
    Field(ids,"model-id",lines=3){ids=it}
   }
   Section(if(custom)"Ключ API, если требуется" else "Ключ API")
   val keep=has && vm.vault.has(v.id)&&(!custom||url.trim().trimEnd('/')==vm.server)
   Field(key,if(keep)"••••••••  Сохранён" else if(custom)"Без ключа" else "Введите ключ "+v.name,R.drawable.ic_key_round,true){key=it}
   val hint=when{
    custom&&url.trim().startsWith("http://")->"HTTP без шифрования. Используйте только свою доверенную локальную сеть."
    v.id=="opencode-go"->"Используйте ключ из OpenCode Console с активным Go. Приложение OpenCode не требуется."
    v.id=="openai"->"Для запросов нужен ключ API. Подписка ChatGPT не включает оплату API."
    else->"Для подключения нужен ключ провайдера. Проверка доступа произойдёт при первом запросе."
   }
   Text(hint,Modifier.padding(5.dp,12.dp),fontSize=13.sp,lineHeight=18.sp,color=Muted)
   Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(start=5.dp,bottom=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
    Glyph(R.drawable.ic_lock_keyhole,Mint,15)
    Text("Ключ шифруется на устройстве",color=Muted,fontSize=13.sp)
   }
   if(error.isNotBlank())Text(error,color=Alarm,modifier=Modifier.padding(bottom=12.dp),fontSize=14.sp)
   Primary(if(saving)"Сохранение…" else "Сохранить и выбрать модель",!saving&&!vm.busy&&(custom||key.isNotBlank()||has)){submit(false)}
   if(has) TextButton({remove=true},Modifier.fillMaxWidth(),enabled=!saving&&!vm.busy){Text("Отключить провайдера",color=Alarm)}
   if(vm.busy)Text("Дождитесь завершения задания",color=Muted)
  }
  if(remove)Confirm("Отключить "+v.name+"?","Сохранённый ключ удалится с телефона. Переписка останется.","Отключить",{remove=false}){remove=false;submit(true)}
 }
}

@Composable fun Models(vm:Pocket){
 var search by remember{mutableStateOf("")}
 var source by remember{mutableStateOf(vm.pickerSource)}
 var favorites by remember{mutableStateOf(false)}
 val accountList=vendors.filter{it.id in vm.accounts}
 var choice by remember { mutableStateOf(vm.current?.takeIf{source==""||source==it.source}?:vm.models.firstOrNull{it.source in vm.accounts&&(source==""||it.source==source)}) }
 var level by remember{mutableStateOf(if(choice==vm.current)vm.effort else "inherit")}
 val rows=remember(search,vm.models,vm.accounts,source,favorites,vm.favourites){
  val word=search.trim()
  vm.models.filter{m->(m.source in vm.accounts)&&(source.isEmpty()||source==m.source)&&(!favorites||m.key in vm.favourites)&&
   (word.isEmpty()||m.name.contains(word,true)||m.key.contains(word,true)||vendor(m.source).name.contains(word,true))}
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
     Row(Modifier.fillMaxWidth().padding(vertical=2.dp).clip(rounded(17)).background(if(checked)Color.White.copy(.081f) else Color.Transparent)
      .clickable(onClick=touch{choice=m; level=if(m==vm.current)vm.effort else "inherit"}).padding(start=10.dp,end=3.dp,top=10.dp,bottom=10.dp),
      verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
       Glyph(v.icon,v.tint,23)
       Column(Modifier.weight(1f)){
        Text(m.name,fontSize=15.sp,color=Ink,fontWeight=Medium,maxLines=2,overflow=TextOverflow.Ellipsis,lineHeight=19.sp)
        Text(listOfNotNull(v.name,if(m.context>0)(m.context/1000).toString()+"k" else null).joinToString("  ·  "),color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
       }
       if(checked)Glyph(R.drawable.ic_check,Sky,20)
       if(m.key in vm.favourites){
        Box(Modifier.size(41.dp).clip(CircleShape).clickable(onClick=touch{vm.favorite(m)}),contentAlignment=Alignment.Center){Text("★",color=Color(0xFFFFCF78),fontSize=22.sp,modifier=Modifier.semantics{contentDescription="Убрать из избранного"})}
       }else Round(R.drawable.ic_star,"В избранное",Color.Transparent,Quiet,41,18){vm.favorite(m)}
     }
    }
   }
   HorizontalDivider(color=LineColor)
   val c=choice
   if(c!=null){
    if(c.efforts.size>1)Effort(c,level){level=it}
    else Text(c.name+"  ·  Авто",modifier=Modifier.padding(vertical=16.dp),fontSize=14.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
   }
   Primary("Готово",choice!=null&&!vm.busy){choice?.let{vm.select(it,level)}}
  }
 }
}

@Composable fun Effort(m:Model,level:String,change:(String)->Unit){
 val values=m.efforts
 val n=values.size
 val idx=values.indexOf(level).coerceAtLeast(0)
 val value by animateFloatAsState(idx.toFloat(),spring(stiffness=650f),label="effort")
 Row(Modifier.fillMaxWidth().padding(start=6.dp,top=6.dp),verticalAlignment=Alignment.CenterVertically){
  Glyph(R.drawable.ic_zap,Sky,18);Spacer(Modifier.width(8.dp))
  Text(m.name,color=Ink,fontSize=14.sp,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
  Text(levels[level]?:"Авто",color=Sky,fontWeight=Medium,fontSize=14.sp,modifier=Modifier.padding(start=8.dp))
  Round(R.drawable.ic_rotate_ccw,"Автоматически",Color.Transparent,Muted,40,17){change("inherit")}
 }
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
  drawRoundRect(Surface2,cornerRadius=CornerRadius(r,r))
  drawRoundRect(Blue,Offset(4.dp.toPx(),4.dp.toPx()),Size(x+r-8.dp.toPx(),size.height-8.dp.toPx()),CornerRadius(r,r))
  repeat(n){i->drawCircle(Color.White.copy(.28f),3.7.dp.toPx(),Offset(r+i*gap,r))}
  drawCircle(Color.White,r-7.dp.toPx(),Offset(x,r))
 }
}
