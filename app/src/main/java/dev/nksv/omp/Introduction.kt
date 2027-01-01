package dev.nksv.omp

import android.content.SharedPreferences
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

// Stable step IDs make a suspended conversation independent of its position in the script.
internal enum class Stage { Hello, Device, Tools, Providers, Search, Agent, Voice, Style, Notify, Launch, Finished }
internal class Introduction(private val prefs:SharedPreferences){
 var stage by mutableStateOf(Stage.entries.find{it.name==prefs.getString("intro.step",null)}?:Stage.Hello)
  private set
 var remote by mutableStateOf(prefs.getBoolean("intro.remote",false))
  private set
 var transcript by mutableStateOf(prefs.getString("intro.log","").orEmpty())
  private set
 fun move(next:Stage,log:String=transcript,connected:Boolean=remote){
  remote=connected
  transcript=log
  stage=next
  prefs.edit().putString("intro.step",stage.name).putString("intro.log",transcript).putBoolean("intro.remote",remote).apply()
 }
 fun restart()=move(Stage.Hello,log="",connected=false)
}

@Composable internal fun BivakApp(vm:Pocket){
 val base=LocalContext.current
 val config=LocalConfiguration.current
 val context=remember(Language.english,config){Language.localized(base)}
 CompositionLocalProvider(LocalContext provides context,LocalConfiguration provides context.resources.configuration){
  PocketTheme(vm.appearance){
   val intro=vm.intro
   val elapsed=remember{Animatable(0f)}
   val motion=LocalMotion.current
   val pulse=rememberPulse()
   var launching by remember{mutableStateOf(false)}
   val done=intro.stage==Stage.Finished
   val ripple=if(launching&&motion&&Build.VERSION.SDK_INT>=33&&LocalView.current.isHardwareAccelerated)
    remember{runCatching{LaunchRipple()}.getOrNull()} else null
   LaunchedEffect(launching){
    if(!launching)return@LaunchedEffect
    vm.tab=Tabs.Chat
    vm.panel=PocketPanel.None
    vm.sheet=PocketSheet.None
    if(motion)pulse(Pulse.Send)
    elapsed.animateTo(1f,tween(if(motion)3000 else 180,easing=LinearEasing))
    pulse(Pulse.Confirm)
    intro.move(Stage.Finished)
    launching=false
    elapsed.snapTo(0f)
   }
   Box(Modifier.fillMaxSize().background(Color.Black)){
    if(done||launching)Box(Modifier.graphicsLayer{
     val p=if(done)1f else if(motion)((elapsed.value-.725f)/.12f).coerceIn(0f,1f) else elapsed.value
     alpha=p
     val scale=if(motion)1f+.09f*(1-p)*cos(p*7f) else 1f
     scaleX=scale;scaleY=scale
     val ms=elapsed.value*3000f
     renderEffect=if(!done&&ms in 2200f..2700f&&Build.VERSION.SDK_INT>=33)
      ripple?.effect(size,(ms-2200f)/500f) else null
    }){Root(vm)}
    if(!done){
     val dark=MaterialTheme.colorScheme.copy(background=Color.Black,onBackground=Color.White,
      surface=Color(0xFF151519),onSurface=Color.White,onSurfaceVariant=Color(0xFFBEBEC8),primary=Color(0xFFFF94AF),onPrimary=Color.Black)
     MaterialTheme(colorScheme=dark){
      if(!launching||elapsed.value<.21f)Box(Modifier.fillMaxSize().graphicsLayer{
       alpha=if(!launching)1f else if(motion)(1f-elapsed.value*5.5f).coerceAtLeast(0f) else 1f-elapsed.value
      }){IntroConversation(vm,!launching){launching=true}}
     }
     if(launching){
      BackHandler{}
      if(motion)LaunchLight(elapsed.value)
      Box(Modifier.fillMaxSize().pointerInput(Unit){awaitEachGesture{awaitFirstDown(false).consume()}})
     }
    }
   }
  }
 }
}

private data class Choice(val text:String,val select:()->Unit)
private data class Scene(val text:String,val choices:List<Choice>,val available:()->Boolean={true})

@Composable private fun IntroConversation(vm:Pocket,enabled:Boolean,launch:()->Unit){
 val flow=vm.intro
 val step=flow.stage
 val motion=LocalMotion.current
 val hello=bi("Привет","Hello")
 val opening=remember{Animatable(if(step==Stage.Hello&&motion)0f else 1f)}
 LaunchedEffect(step){
  if(step==Stage.Hello){
   if(motion){delay(840);opening.animateTo(1f,tween(620,easing=FastOutSlowInEasing))}
   flow.move(Stage.Device)
  }
 }
 val asr=remember{TinyAsr(vm.ctx)}
 var installed by remember{mutableStateOf(false)}
 var downloading by remember{mutableIntStateOf(-1)}
 var voiceError by remember{mutableStateOf("")}
 var voiceJob by remember{mutableStateOf<Job?>(null)}
 var modal by rememberSaveable{mutableStateOf("")}
 val scope=rememberCoroutineScope()
 val scroll=rememberScrollState()
 val pulse=rememberPulse()
 LaunchedEffect(Unit){
  installed=withContext(Dispatchers.IO){asr.installed()}
  if(step !in listOf(Stage.Hello,Stage.Device,Stage.Finished)&&!flow.remote&&!vm.setup.ready&&!vm.setup.active&&vm.setup.error.isEmpty())vm.prepare()
 }
 var prompt=""
 fun advance(target:Stage,reply:String="",remote:Boolean=flow.remote){
  if(flow.stage!=step||!enabled)return
  val log=listOf(flow.transcript,prompt,if(reply.isBlank())"" else "✓  $reply").filter{it.isNotBlank()}.joinToString("\n\n")
  flow.move(target,log,remote)
  pulse(Pulse.Tick)
 }
 val later=bi("Позже","Later")
 val notify=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  advance(Stage.Launch,if(granted)bi("Уведомления включены","Notifications on") else bi("Без уведомлений","Notifications off"))
 }
 val next=bi("Дальше","Continue")
 val version=BuildConfig.VERSION_NAME.substringBefore('-')
 val downloadSize=if(BuildConfig.DEBUG||'-' in BuildConfig.VERSION_NAME)"360–400" else "190–400"
 val scenes=linkedMapOf(
  Stage.Device to Scene(bi(", я Bivak $version.\n\nГде будем работать?",", I’m Bivak $version.\n\nWhere should we work?"), listOf(
   Choice(if(vm.setup.ready)bi("На телефоне","On this phone") else bi("Скачать среду · $downloadSize МБ","Download runtime · $downloadSize MB")){
    if(!vm.setup.ready)vm.prepare()
    advance(Stage.Tools,bi("На телефоне","On this phone"),false)
   },
   Choice(bi("Подключить компьютер","Connect a computer")){modal="remote"})),
  Stage.Tools to Scene(bi("Какие инструменты установить?","Which tools should I install?"),listOf(
   "basic" to bi("Повседневные задачи","Everyday tasks"),"dev" to bi("Разработка","Development"),
   "advanced" to bi("Расширенный набор","Advanced")
  ).map{(profile,label)->Choice(label){vm.selectToolProfile(profile);advance(Stage.Providers,label)}}),
  Stage.Providers to Scene(bi("Давайте подключим первого провайдера.","Let’s connect a model provider."),listOf(
   Choice(bi("Добавить","Add")){modal="providers"},Choice(later){advance(Stage.Search,later)})),
  Stage.Search to Scene(bi("Где искать информацию?","How should I search the web?"),buildList{
   add(Choice("Exa MCP"){vm.chooseSearch(SearchChoice(SearchService.Exa));advance(Stage.Agent,"Exa MCP")})
   vm.searchAccounts.forEach{account->
    add(Choice(account.title){vm.chooseSearch(SearchChoice(SearchService.ModelAccount,source=account.source));advance(Stage.Agent,account.title)})
   }
   add(Choice(bi("Другой сервис","Other service")){vm.sheet=PocketSheet.Search;modal="search"})
   add(Choice(later){advance(Stage.Agent,later)})
  }),
  Stage.Agent to Scene(bi("Включить команды, JavaScript и субагентов для графиков и параллельной работы? На это может уйти больше токенов.",
   "Enable commands, JavaScript and subagents for charts and parallel tasks? This can use more tokens."),listOf(
   Choice(bi("Включить","Enable")){vm.toggle("editing",true);vm.toggle("advanced",true);advance(Stage.Voice,bi("Команды, JavaScript и субагенты","Commands, JavaScript and subagents"))},
   Choice(later){advance(Stage.Voice,later)})),
  Stage.Voice to Scene(bi("Могу расшифровывать речь прямо на телефоне. Скачать голосовой пакет?",
   "I can also transcribe your voice on this phone. Download the voice pack?"),listOf(
   Choice(if(voiceError.isNotBlank())bi("Скачать снова","Try again") else bi("Скачать · ${TinyAsr.downloadMb} МБ","Download · ${TinyAsr.downloadMb} MB")){
    if(downloading<0){
     downloading=0;voiceError=""
     voiceJob=scope.launch{
      try{asr.install{downloading=it};installed=true;advance(Stage.Style,bi("Голосовой пакет установлен","Voice pack installed"))}
      catch(e:CancellationException){throw e}
      catch(e:Exception){voiceError=installError(e,InstallPart.Voice)}
      finally{downloading=-1}
     }
    }
   },Choice(later){advance(Stage.Style,later)})){!installed},
  Stage.Style to Scene(bi("Добавим фоновую пиксельную подсветку?","Would you like pixel lighting in the background?"),listOf(
   Choice(bi("Включить Ambient","Enable Ambient")){vm.appearance.update{copy(ambient=true)};advance(Stage.Notify,bi("Ambient включён","Ambient on"))},
   Choice(bi("Без подсветки","Keep it off")){vm.appearance.update{copy(ambient=false)};advance(Stage.Notify,bi("Без подсветки","Keep it off"))})),
  Stage.Notify to Scene(bi("Сообщать о завершении задач?","Notify you when tasks finish?"),listOf(
   Choice(bi("Разрешить","Allow")){vm.prefs.edit().putBoolean("askedNotifications",true).apply();notify.launch(android.Manifest.permission.POST_NOTIFICATIONS)},
   Choice(later){advance(Stage.Launch,later)})){Build.VERSION.SDK_INT>=33&&!flow.remote&&
    vm.ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED},
  Stage.Launch to Scene(when{
   flow.remote||vm.setup.ready->bi("Всё готово. Что-нибудь соберём?","All set. Shall we build something?")
   vm.setup.error.isNotEmpty()->bi("Можно продолжить без локальной среды и скачать её позже в настройках.","You can continue and install the local environment later in Settings.")
   else->bi("Осталось дождаться установки среды.","Just waiting for the environment to finish installing.")
  },emptyList())
 )
 val scene=scenes[step]
 prompt=scene?.text.orEmpty()
 val visible=scene?.available?.invoke()?:true
 LaunchedEffect(step,visible){
  if(!visible)flow.move(scenes.keys.dropWhile{it!=step}.drop(1).firstOrNull{scenes.getValue(it).available()}?:Stage.Launch,flow.transcript)
 }
 if(modal.isNotEmpty()){
  fun close(){modal="";vm.sheet=PocketSheet.None}
  BackHandler{close()}
  Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()){
   when(modal){
    "remote"->CollabPanel(vm,done={
     close()
     if(vm.setup.error.isNotBlank())vm.prefs.edit().putBoolean("runtime.postponed",true).apply()
     if(step==Stage.Launch)flow.move(Stage.Launch,flow.transcript+"\n\n✓  Collab",true)
     else advance(Stage.Voice,"Collab",true)
    })
    "providers"->Providers(vm,{close();advance(Stage.Search,vm.accounts.joinToString{vendor(it).name}.ifBlank{later})},true)
    "search"->Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
     Text(bi("Поиск в интернете","Web search"),fontSize=22.sp,fontWeight=Medium)
     TextButton(onClick={vm.sheet=PocketSheet.Search}){Text(vm.searchSummary)}
     TextButton(onClick={close();advance(Stage.Agent,vm.searchSummary)}){Text(next)}
    }
   }
   when(vm.sheet){
    PocketSheet.Connection->ConnectionSheet(vm)
    PocketSheet.Models->Models(vm)
    PocketSheet.Search->SearchSheet(vm)
    else->Unit
   }
  }
  return
 }
 val start=step==Stage.Device
 var shown by remember(step,prompt){mutableIntStateOf(if(motion)0 else prompt.length)}
 LaunchedEffect(step,prompt){
  if(motion)while(shown<prompt.length){delay(14);shown++}
  else shown=prompt.length
 }
 // Follow newly revealed lines, but leave the viewport alone while the user
 // reads earlier answers. Each new choice resumes following the conversation.
 val follow=remember(step){mutableStateOf(true)}
 val reading=remember(scroll,follow){
  object:NestedScrollConnection{
   override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset{
    if(source==NestedScrollSource.UserInput&&available.y>0f)follow.value=false
    return Offset.Zero
   }
   override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource):Offset{
    if(consumed.y<0f&&!scroll.canScrollForward)follow.value=true
    return Offset.Zero
   }
  }
 }
 LaunchedEffect(step,scroll.maxValue,follow.value){
  val bottom=scroll.maxValue
  if(follow.value&&bottom in 1 until Int.MAX_VALUE&&bottom!=scroll.value){
   if(motion)scroll.animateScrollTo(bottom,tween(180)) else scroll.scrollTo(bottom)
  }
 }
 BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=20.dp,vertical=14.dp)){
  if(step==Stage.Hello){
   Greeting(hello,opening.value,motion)
  }else if(scene!=null&&visible){
   Column(Modifier.align(Alignment.TopCenter).widthIn(max=540.dp).fillMaxSize()){
    Column(Modifier.fillMaxWidth().weight(1f).scrollFade(scroll,Color.Black).nestedScroll(reading).verticalScroll(scroll).padding(vertical=4.dp)){
     IntroHistory(flow.transcript,hello)
     Text((if(start)hello else "")+prompt.take(shown),color=Color.White,fontWeight=Medium,fontSize=20.sp,lineHeight=26.sp)
     if(shown<prompt.length)Row(Modifier.padding(top=6.dp)){ThinkingLabel(true,false,Color.Black,"")}
     else if(downloading>=0){
      Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
       Text("TinyASR · $downloading%",Modifier.weight(1f),fontSize=14.sp,color=Muted)
       TextButton(onClick={voiceJob?.cancel();advance(Stage.Style,later)}){Text(later)}
      }
     }else{
      if(step==Stage.Tools)Text(bi("Для разработки добавлю Python и Node.js. В расширенном наборе есть ещё компиляторы и FFmpeg.",
       "Development includes Python and Node.js. Advanced adds compilers and FFmpeg."),
       Modifier.padding(top=6.dp),color=Muted,fontSize=14.sp,lineHeight=19.sp)
      if(step==Stage.Voice&&voiceError.isNotBlank())Text(voiceError,Modifier.padding(top=8.dp),color=Alarm,fontSize=14.sp,lineHeight=19.sp)
      if(step==Stage.Launch&&!flow.remote&&vm.setup.error.isNotBlank()){
       IntroChoices(listOf(
        Choice(bi("Продолжить без среды","Continue without installing")){
         vm.prefs.edit().putBoolean("runtime.postponed",true).apply()
         launch()
        },
        Choice(bi("Подключить компьютер","Connect a computer")){modal="remote"}
       ),false,enabled)
      }else if(scene.choices.isNotEmpty())IntroChoices(scene.choices,step in listOf(Stage.Providers,Stage.Agent,Stage.Voice,Stage.Style,Stage.Notify),enabled)
     }
    }
    if(!flow.remote&&step!=Stage.Device){
     val setup=vm.setup
     if(!setup.ready){
      InstallStatus(if(setup.active)setup.label+" · "+setup.percent+"%" else setup.error.ifBlank{bi("Установка приостановлена","Installation paused")},
       setup.active,motion,enabled,setup.transferLabel()){vm.prepare()}
     }else if(vm.engine.packagesBusy||vm.engine.packageError.isNotBlank()){
      val active=vm.engine.packagesBusy
      InstallStatus(if(active)bi("Устанавливаю инструменты…","Installing tools…") else vm.engine.packageError,active,motion,enabled){
       vm.selectToolProfile(vm.prefs.getString("tool.profile","basic")?:"basic")
      }
     }
    }
    if(step==Stage.Launch&&(flow.remote||vm.setup.ready&&!vm.engine.packagesBusy)&&shown==prompt.length)LaunchButton(enabled,launch)
   }
  }
 }
}

@Composable private fun IntroHistory(log:String,hello:String){
 if(log.isBlank())return
 val entries=remember(log,hello){(if(log.startsWith(","))hello+log else log).split("\n\n").filter{it.isNotBlank()}}
 entries.forEachIndexed{i,line->
  val answer=line.startsWith("✓  ")
  if(i!=0)Spacer(Modifier.height(if(answer)4.dp else 12.dp))
  if(answer)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
   Text("✓",color=Sky,fontSize=15.sp,lineHeight=21.sp,fontWeight=Medium)
   Spacer(Modifier.width(8.dp))
   Text(line.removePrefix("✓  "),color=Color(0xFFE6E6EB),fontSize=15.sp,lineHeight=21.sp,fontWeight=Medium)
  }else Text(line,color=Color(0xFFABAAB3),fontSize=15.sp,lineHeight=21.sp)
 }
 Spacer(Modifier.height(18.dp))
}

@Composable private fun IntroChoices(options:List<Choice>,pair:Boolean,enabled:Boolean){
 BoxWithConstraints(Modifier.fillMaxWidth().padding(top=10.dp)){
  val split=pair&&options.size==2&&maxWidth>=310.dp*LocalDensity.current.fontScale
  if(split)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),horizontalArrangement=Arrangement.spacedBy(8.dp)){
   options.forEachIndexed{i,option->IntroChoice(option,i==0,enabled,Modifier.weight(1f).fillMaxHeight())}
  }else Column(Modifier.fillMaxWidth()){
   options.forEachIndexed{i,option->IntroChoice(option,i==0&&options.size==2,enabled,Modifier.fillMaxWidth())}
  }
 }
}

@Composable private fun IntroChoice(option:Choice,primary:Boolean,enabled:Boolean,modifier:Modifier){
 // Keep a 48 dp touch target, including the 3 dp margin above and below the visible button.
 Box(modifier.heightIn(min=48.dp).clip(CircleShape).clickable(enabled=enabled,role=Role.Button,onClick=option.select)){
  Spacer(Modifier.matchParentSize().padding(vertical=3.dp).background(if(primary)Color.White else Color(0xFF1E1E23),CircleShape))
  Text(option.text,Modifier.align(Alignment.Center).padding(horizontal=12.dp,vertical=10.dp),textAlign=TextAlign.Center,
   color=if(primary)Color.Black else Color.White,fontWeight=Medium,fontSize=15.sp,lineHeight=19.sp)
 }
}

@Composable private fun InstallStatus(text:String,active:Boolean,motion:Boolean,enabled:Boolean,details:String="",retry:()->Unit){
 Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(top=4.dp),verticalAlignment=Alignment.CenterVertically,
  horizontalArrangement=Arrangement.spacedBy(8.dp)){
  if(active)PreparationMark(motion) else Glyph(R.drawable.ic_circle_alert,Muted,17)
  Column(Modifier.weight(1f)){
   Text(text,color=if(details.isBlank())Muted else Ink,fontSize=13.sp,lineHeight=18.sp)
   if(details.isNotBlank())Text(details,color=Muted,fontSize=12.sp,lineHeight=17.sp)
  }
  if(!active)TextButton(onClick=retry,enabled=enabled,contentPadding=PaddingValues(horizontal=4.dp)){Text(bi("Повторить","Retry"),fontSize=14.sp)}
 }
}

@Composable private fun BoxWithConstraintsScope.Greeting(text:String,progress:Float,motion:Boolean){
 val time=if(motion)rememberInfiniteTransition(label="breathing")
  .animateFloat(0f,2*PI.toFloat(),infiniteRepeatable(tween(4200,easing=LinearEasing)),label="glow") else remember{mutableFloatStateOf(0f)}
 val accent=Sky
 val x=maxWidth*(1-progress)*.5f
 val y=maxHeight*(1-progress)*.5f
 Canvas(Modifier.fillMaxSize()){
  val c=Offset(x.toPx(),y.toPx())
  val r=size.minDimension*(.59f+.05f*sin(time.value))
  val fade=1-progress
  drawCircle(Brush.radialGradient(listOf(accent.copy(.22f*fade),Color.Transparent),c,r),r,c)
  val pitch=r/20
  for(i in -20..20)for(j in -20..20){
   val distance=hypot(i.toFloat(),j.toFloat())/20
   if(distance>=1f)continue
   val level=(.5f+.5f*cos(15*distance-2*time.value))*(1-distance)
   drawCircle(accent.copy(alpha=.45f*level*fade),pitch*.29f,c+Offset(i*pitch,j*pitch))
  }
 }
 var width by remember{mutableIntStateOf(0)}
 var height by remember{mutableIntStateOf(0)}
 Text(text,Modifier.graphicsLayer{
  translationX=x.toPx()-width*.5f*(1-progress)
  translationY=y.toPx()-height*.5f*(1-progress)
 },onTextLayout={width=it.size.width;height=it.size.height},fontSize=(48-27*progress).sp,
  lineHeight=(56-27*progress).sp,fontWeight=Medium,color=Color.White)
}

@Composable private fun LaunchButton(enabled:Boolean,onLaunch:()->Unit){
 val density=LocalDensity.current
 val max=with(density){52.dp.toPx()}
 val pulse=rememberPulse()
 val motion=LocalMotion.current
 var lift by remember{mutableFloatStateOf(0f)}
 val drag=rememberDraggableState{delta->
  val old=lift
  lift=(old-delta*(if(delta<0)1f-old/max*.3f else 1f)).coerceIn(0f,max)
  if(old<max*.77f&&lift>=max*.77f)pulse(Pulse.Tick)
 }
 val distance=animateFloatAsState(lift,if(motion)spring(.87f,1000f) else snap(),label="release")
 val armed=lift>=max*.77f
 Box(Modifier.fillMaxWidth().height(if(motion)125.dp else 62.dp),contentAlignment=Alignment.BottomCenter){
  if(motion)Canvas(Modifier.matchParentSize()){
   val k=distance.value/max
   val c=Offset(size.width/2,size.height)
   drawCircle(Brush.radialGradient(listOf(Color(0xFF598AFF).copy(.2f+.6f*k),Color.Transparent),c,size.width*.86f),size.width*.86f,c)
   if(armed)drawRoundRect(Color.White.copy(.65f),Offset(0f,size.height-max*1.6f),Size(size.width,max*1.6f),CornerRadius(max*.42f),style=Stroke(1.dp.toPx()))
  }
  if(armed)Text(bi("Отпустите","Release"),Modifier.padding(12.dp),fontSize=13.sp,color=Color.White)
  Row(Modifier.fillMaxWidth().height(50.dp).graphicsLayer{translationY=-distance.value}
   .shadow(if(armed)20.dp else 2.dp,CircleShape,ambientColor=Color(0xFF9588FF),spotColor=Color(0xFF9588FF))
   .background(Color.White,CircleShape).draggable(drag,Orientation.Vertical,enabled=enabled&&motion,
    onDragStopped={if(lift>=max*.77f)onLaunch() else lift=0f})
   .clickable(enabled=enabled,onClick=onLaunch),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
   Glyph(R.drawable.ic_arrow_up,Color.Black,18)
   Spacer(Modifier.width(10.dp))
   Text(if(motion)bi("Проведите вверх","Swipe up") else bi("Начать","Start"),fontWeight=Medium,color=Color.Black)
  }
 }
}

@Composable private fun LaunchLight(t:Float){
 val text=bi("Запускаю Bivak","Launching Bivak")
 val ms=t*3000f
 fun phase(start:Int,duration:Int)=((ms-start)/duration).coerceIn(0f,1f)
 Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
  Canvas(Modifier.fillMaxSize()){
   val w=size.width;val h=size.height
   val rise=phase(380,270)
   val exit=phase(1950,200)
   val glow=phase(200,350)*(1-exit)
   if(glow>0f){
    for(i in 0..6){
     val c=Offset(w*(.17f+i*.11f+.11f*sin(i*3f+t*9)),h*(1.08f-.18f*rise+.085f*cos(i*4f+t*12)))
     val color=when(i%3){0->Color(0xFF6448FF);1->Color(0xFF3168FF);else->Color(0xFF18BEEF)}
     val r=w*(.64f+.15f*sin(i+10*t))
     drawCircle(Brush.radialGradient(listOf(color.copy(.46f*glow),Color.Transparent),c,r),r,c,blendMode=BlendMode.Plus)
    }
   }
   if(ms in 370f..2150f){
    val p=Offset(w/2,h*(1.18f-.60f*LinearOutSlowInEasing.transform(rise)-.83f*exit*exit))
    val r=w*.235f*(1-.4f*phase(650,1250))
    val arrow=Path().apply{moveTo(p.x-r,p.y+r*.48f);lineTo(p.x,p.y-r*.5f);lineTo(p.x+r,p.y+r*.48f);moveTo(p.x,p.y-r*.5f);lineTo(p.x,p.y+r)}
    for(i in 8 downTo 1)drawPath(arrow,Color(0xFF9990FF),alpha=.12f,style=Stroke(r*(.28f+i*i*.028f),cap=StrokeCap.Round,join=StrokeJoin.Round),blendMode=BlendMode.Plus)
    drawPath(arrow,Color.White,style=Stroke(r*.26f,cap=StrokeCap.Round,join=StrokeJoin.Round))
   }
   val spread=phase(2280,450)
   if(spread>0f){
    val ring=spread*size.maxDimension*.64f
    for(i in 1..8)drawCircle(Color(0xFFA090FF),ring,alpha=.16f*(1-spread),style=Stroke(w*i*.019f),blendMode=BlendMode.Plus)
    drawCircle(Color.Cyan,ring+5.dp.toPx(),alpha=.7f*(1-spread),style=Stroke(2.dp.toPx()))
    drawCircle(Color(0xFFFF6699),ring-4.dp.toPx().coerceAtMost(ring),alpha=.7f*(1-spread),style=Stroke(2.dp.toPx()))
    val edge=phase(2530,160)*(1-phase(2700,300))
    val brush=Brush.sweepGradient(listOf(Color.Cyan,Color(0xFF9356FF),Color.Blue,Color.Cyan))
    repeat(8){drawRoundRect(brush,cornerRadius=CornerRadius(31.dp.toPx()),alpha=.24f*edge,style=Stroke((it*it+2).dp.toPx()))}
   }
  }
  if(ms in 150f..2150f)Text(text.take((text.length*phase(150,550)).toInt()),Modifier.offset(y=(-72).dp)
   .alpha(1-phase(1940,210)),color=lerp(Color(0xFFB098FF),Color.White,phase(150,600)),fontSize=22.sp,fontWeight=Medium)
 }
}

@Composable private fun PreparationMark(active:Boolean){
 val signal=if(active)rememberInfiniteTransition(label="star")
  .animateFloat(0f,1f,infiniteRepeatable(tween(740),RepeatMode.Reverse),label="shine") else remember{mutableFloatStateOf(0f)}
 Box(Modifier.size(30.dp)){
  Icon(painterResource(R.drawable.pocket_logo),null,Modifier.matchParentSize(),tint=Sky)
  if(active)Canvas(Modifier.matchParentSize()){
   val k=signal.value
   val c=Offset(size.width*(104f/256f),size.height*(83f/256f))
   val r=size.width*(.09f+.23f*k)
   drawCircle(Brush.radialGradient(listOf(Color.White.copy(.24f+.76f*k),Color.Transparent),c,r),r,c,blendMode=BlendMode.Plus)
  }
 }
}

// The wave samples the actual chat layer. Canvas still draws the light on older devices.
@androidx.annotation.RequiresApi(33)
private class LaunchRipple {
 private val shader=android.graphics.RuntimeShader("""
  uniform shader screen;
  uniform float2 bounds;
  uniform float phase;
  half4 main(float2 p) {
   float2 delta = p - 0.5 * bounds;
   float d = length(delta);
   float span = length(bounds);
   float band = (d / max(span, 1.0) - 0.64 * phase) * 11.0;
   float amp = exp(-band * band) * (1.0 - phase);
   float2 stepPx = delta / max(1.0, d) * amp * span;
   float2 q = p - stepPx * (0.045 * sin(band * 2.4));
   half4 center = screen.eval(q);
   return half4(screen.eval(q + 0.004 * stepPx).r, center.g, screen.eval(q - 0.004 * stepPx).b, center.a);
  }
 """)
 fun effect(size:Size,phase:Float):RenderEffect {
  shader.setFloatUniform("bounds",size.width,size.height)
  shader.setFloatUniform("phase",phase)
  return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"screen").asComposeRenderEffect()
 }
}
