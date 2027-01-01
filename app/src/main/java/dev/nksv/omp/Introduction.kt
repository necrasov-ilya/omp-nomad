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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
 fun move(next:Stage,log:String="",connected:Boolean=remote){
  remote=connected
  transcript=log.takeLast(8192)
  stage=next
  prefs.edit().putString("intro.step",stage.name).putString("intro.log",transcript).putBoolean("intro.remote",remote).apply()
 }
 fun restart()=move(Stage.Hello,connected=false)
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
 var voiceError by remember{mutableStateOf(false)}
 var modal by rememberSaveable{mutableStateOf("")}
 val scope=rememberCoroutineScope()
 val scroll=rememberScrollState()
 val pulse=rememberPulse()
 LaunchedEffect(Unit){
  installed=withContext(Dispatchers.IO){asr.installed()}
  if(step !in listOf(Stage.Hello,Stage.Device,Stage.Finished)&&!flow.remote&&!vm.setup.ready&&!vm.setup.active)vm.prepare()
 }
 var prompt=""
 fun advance(target:Stage,reply:String="",remote:Boolean=flow.remote){
  if(flow.stage!=step||!enabled)return
  val old=if(scroll.maxValue>0&&scroll.maxValue<Int.MAX_VALUE)"" else flow.transcript
  val log=if(target==Stage.Launch)"" else listOf(old,prompt,if(reply.isBlank())"" else "✓  $reply").filter{it.isNotBlank()}.joinToString("\n\n")
  flow.move(target,log,remote)
  pulse(Pulse.Tick)
 }
 val notify=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){advance(Stage.Launch)}
 val later=bi("Позже","Later")
 val next=bi("Дальше","Continue")
 val scenes=linkedMapOf(
  Stage.Device to Scene(bi(", я Bivak ${BuildConfig.VERSION_NAME}.\n\nДавайте настроим ваше рабочее окружение. Где будем работать?",", I’m Bivak ${BuildConfig.VERSION_NAME}.\n\nLet’s set up your workspace. Where should we work?"), listOf(
   Choice(if(vm.setup.ready)bi("На телефоне","On this phone") else bi("Скачать среду · 190–400 МБ","Download runtime · 190–400 MB")){
    if(!vm.setup.ready)vm.prepare()
    advance(Stage.Tools,bi("На телефоне","On this phone"),false)
   },
   Choice(bi("Подключить компьютер","Connect a computer")){modal="remote"})),
  Stage.Tools to Scene(bi("Чем будем заниматься? Инструменты можно поменять позже.","What will we do? You can change the tools later."),listOf(
   "basic" to bi("Повседневные задачи","Everyday tasks"),"dev" to bi("Разработка","Development"),
   "advanced" to bi("Расширенный набор · Python, Node.js, FFmpeg","Advanced · Python, Node.js, FFmpeg")
  ).map{(profile,label)->Choice(label){vm.selectToolProfile(profile);advance(Stage.Providers,label)}}),
  Stage.Providers to Scene(bi("Давайте подключим первого провайдера.","Let’s connect a model provider."),listOf(
   Choice(bi("Добавить","Add")){modal="providers"},Choice(later){advance(Stage.Search,later)})),
  Stage.Search to Scene(bi("Как мне искать информацию в интернете?","How should I search the web?"),buildList{
   add(Choice("Exa MCP"){vm.chooseSearch(SearchChoice(SearchService.Exa));advance(Stage.Agent,"Exa MCP")})
   vm.searchAccounts.forEach{account->
    add(Choice(account.title){vm.chooseSearch(SearchChoice(SearchService.ModelAccount,source=account.source));advance(Stage.Agent,account.title)})
   }
   add(Choice(bi("Другой сервис","Other service")){vm.sheet=PocketSheet.Search;modal="search"})
   add(Choice(later){advance(Stage.Agent,later)})
  }),
  Stage.Agent to Scene(bi("С вашим подтверждением могу выполнять команды и JavaScript, подключать субагентов для параллельной работы. Это может увеличить расход токенов. Включим?",
   "With your approval I can run commands and JavaScript and delegate work to parallel agents. This can use more tokens. Enable both?"),listOf(
   Choice(bi("Включить","Enable")){vm.toggle("editing",true);vm.toggle("advanced",true);advance(Stage.Voice,"JavaScript + "+bi("субагенты","subagents"))},
   Choice(later){advance(Stage.Voice,later)})),
  Stage.Voice to Scene(bi("О, а ещё я могу расшифровывать ваш голос прямо на телефоне. Скачать голосовой пакет?",
   "I can also transcribe your voice on this phone. Download the voice pack?"),listOf(
   Choice(bi("Скачать · ${TinyAsr.downloadMb} МБ","Download · ${TinyAsr.downloadMb} MB")){
    if(downloading<0){
     downloading=0;voiceError=false
     scope.launch{
      try{asr.install{downloading=it};installed=true;advance(Stage.Style,"TinyASR")}
      catch(e:CancellationException){throw e}
      catch(_:Exception){voiceError=true}
      finally{downloading=-1}
     }
    }
   },Choice(later){advance(Stage.Style,later)})){!installed},
  Stage.Style to Scene(bi("Добавим фоновую пиксельную подсветку?","Would you like pixel lighting in the background?"),listOf(
   Choice(bi("Включить Ambient","Enable Ambient")){vm.appearance.update{copy(ambient=true)};advance(Stage.Notify,"Ambient")},
   Choice(bi("Без подсветки","Keep it off")){vm.appearance.update{copy(ambient=false)};advance(Stage.Notify)})),
  Stage.Notify to Scene(bi("Сообщать о завершении задач?","Notify you when tasks finish?"),listOf(
   Choice(bi("Разрешить","Allow")){vm.prefs.edit().putBoolean("askedNotifications",true).apply();notify.launch(android.Manifest.permission.POST_NOTIFICATIONS)},
   Choice(later){advance(Stage.Launch,later)})){Build.VERSION.SDK_INT>=33&&!flow.remote&&
    vm.ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED},
  Stage.Launch to Scene(bi("Ну вот и всё.\n\nЧто-нибудь соберём?","All set.\n\nShall we build something?"),emptyList())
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
    "remote"->CollabPanel(vm,done={close();advance(Stage.Voice,"Collab",true)})
    "providers"->Providers(vm,{close();advance(Stage.Search,vm.accounts.joinToString{vendor(it).name})},true)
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
 var shown by remember(step){mutableIntStateOf(if(motion)0 else prompt.length)}
 LaunchedEffect(step,prompt){
  if(motion)while(shown<prompt.length){delay(14);shown++}
  else shown=prompt.length
 }
 LaunchedEffect(shown,step,scroll.maxValue){if(scroll.maxValue in 1 until Int.MAX_VALUE)scroll.scrollTo(scroll.maxValue)}
 BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)){
  if(step==Stage.Hello){
   Greeting(hello,opening.value,motion)
  }else if(scene!=null&&visible){
   Column(Modifier.fillMaxSize()){
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(18.dp)){
     if(flow.transcript.isNotEmpty())Text(hello+flow.transcript.let{if(it.startsWith(","))it else "\n\n$it"},color=Muted,fontSize=17.sp,lineHeight=24.sp)
     Text((if(start)hello else "")+prompt.take(shown),color=Color.White,fontWeight=FontWeight.Medium,fontSize=21.sp,lineHeight=29.sp)
     if(shown<prompt.length||vm.setup.active)Row{ThinkingLabel(true,false,Color.Black,"")}
     if(shown>=prompt.length&&downloading<0)scene.choices.forEachIndexed{i,item->
      Text(item.text,Modifier.clip(CircleShape).background(if(i==0)Color.White else Color(0xFF1E1E23))
       .clickable(enabled=enabled,onClick=item.select).padding(18.dp,13.dp),
       color=if(i==0)Color.Black else Color.White,fontWeight=Medium,fontSize=15.sp)
     }
     if(downloading>=0)Text("TinyASR · $downloading%",color=Ink)
     if(voiceError)Text(androidx.compose.ui.res.stringResource(R.string.voice_download_error),color=Alarm)
    }
    if(!flow.remote&&step!=Stage.Device&&!vm.setup.ready){
     Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
      PreparationMark(vm.setup.active&&motion)
      Text(vm.setup.error.ifEmpty{vm.setup.label+" · "+vm.setup.percent+"%"},Modifier.weight(1f).padding(10.dp),color=Muted,fontSize=13.sp,maxLines=3)
      if(!vm.setup.active)TextButton(onClick={vm.prepare()}){Text(bi("Повторить","Retry"))}
     }
    }
    if(!flow.remote&&vm.setup.error.isNotEmpty()){
     TextButton(onClick={modal="remote"}){Text(bi("Подключить компьютер","Connect a computer"))}
    }
    if(!flow.remote&&vm.engine.packagesBusy)Text(bi("Устанавливаю инструменты…","Installing tools…"),color=Muted)
    if(!flow.remote&&vm.engine.packageError.isNotBlank()){
     Text(vm.engine.packageError,color=Alarm,maxLines=2)
     TextButton(onClick={vm.selectToolProfile(vm.prefs.getString("tool.profile","basic")?:"basic")}){Text(bi("Повторить","Retry"))}
    }
    if(step==Stage.Launch&&(flow.remote||vm.setup.ready&&!vm.engine.packagesBusy)&&shown==prompt.length)LaunchButton(enabled,launch)
   }
  }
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
 Box(Modifier.fillMaxWidth().height(150.dp),contentAlignment=Alignment.BottomCenter){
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
