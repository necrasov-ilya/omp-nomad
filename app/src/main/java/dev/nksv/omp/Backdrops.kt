package dev.nksv.omp

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*
import kotlin.random.Random

internal enum class Backdrop(val title:String){
 NONE("Без фона"),AURORA("Сияние"),TOPO("Рельеф"),SILK("Шёлк"),STARS("Созвездия"),MESH("Переливы"),
 AURORA_IMAGE("Север"),DOT_RIPPLE("Рябь"),FLOW_THREADS("Нити"),GLOW_SPILL("Зарево"),
 LIGHT_RAYS("Лучи"),LIQUID_BLOBS("Капли"),MATRIX_RAIN("Матрица"),OSCILLOSCOPE("Сигнал"),
 RADAR("Радар"),CAUSTICS("Блики"),BOKEH("Боке"),ECLIPSE("Затмение"),TIDES("Прибой"),
 CURRENT("Течение"),DUSK("Сумерки")
}

@Composable internal fun BackdropArt(look:Backdrop,accent:Color,partner:Color,dark:Boolean,
 strength:Float,animate:Boolean,modifier:Modifier=Modifier){
 if(look==Backdrop.NONE){Spacer(modifier);return}
 val phase=remember{mutableFloatStateOf(0f)}
 if(animate)LaunchedEffect(Unit){
  var last=withFrameNanos{it}
  while(true){
   val now=withInfiniteAnimationFrameNanos{it}
   if(now-last<30_000_000L)continue
   val dt=min((now-last)*1e-9f,.06f)
   last=now
   phase.floatValue=(phase.floatValue+dt/26f)%1f
  }
 }
 Spacer(modifier.fillMaxSize().drawWithCache{
  if(size.isEmpty())return@drawWithCache onDrawBehind{}
  val art=BackdropDrawing(size,density,accent,partner,strength*(if(dark).91f else 1f),look)
  // Read time only in the draw pass: neither the composition nor the paths change per frame.
  onDrawBehind{clipRect{art.draw(this,phase.floatValue)}}
 })
}

private const val TURN=6.2831855f

private class BackdropDrawing(size:Size,density:Float,private val a:Color,private val b:Color,
 private val strength:Float,look:Backdrop){
 private val w=size.width
 private val h=size.height
 private val d=size.minDimension
 private val hair=max(.78f*density,d/400f)
 private val pen=Stroke(hair,cap=StrokeCap.Round,join=StrokeJoin.Round)
 private val layers=ArrayList<DrawScope.()->Unit>()
 private var phase=0f
 private var dx=0f
 private var dy=0f

 init{
  when(look){
   Backdrop.NONE->Unit
   Backdrop.AURORA->aurora()
   Backdrop.TOPO->relief()
   Backdrop.SILK->silk()
   Backdrop.STARS->stars()
   Backdrop.MESH->{
    wash(.08f,.18f,.76f,.58f,a,.23f,2f)
    wash(.88f,.28f,.67f,.48f,b,.25f,-2f)
    wash(.31f,.8f,.63f,.51f,b,.22f)
    wash(.94f,.94f,.61f,.5f,a,.24f,-1f)
   }
   Backdrop.AURORA_IMAGE->north()
   Backdrop.DOT_RIPPLE->ripples()
   Backdrop.FLOW_THREADS->threads()
   Backdrop.GLOW_SPILL->{
    wash(.86f,-.05f,.89f,.55f,b,.19f)
    wash(.72f,-.02f,.53f,.21f,a,.29f,-1.7f)
    wash(-.05f,.88f,.36f,.42f,a,.23f,1.3f)
   }
   Backdrop.LIGHT_RAYS->rays()
   Backdrop.LIQUID_BLOBS->droplets()
   Backdrop.MATRIX_RAIN->rain()
   Backdrop.OSCILLOSCOPE->signal()
   Backdrop.RADAR->radar()
   Backdrop.CAUSTICS->water()
   Backdrop.BOKEH->bokeh()
   Backdrop.ECLIPSE->eclipse()
   Backdrop.TIDES->tides()
   Backdrop.CURRENT->current()
   Backdrop.DUSK->dusk()
  }
 }

 fun draw(scope:DrawScope,time:Float){
  phase=time
  dx=sin(time*TURN)*w*.028f
  dy=sin(time*TURN*2)*h*.018f
  for(i in layers.indices)layers[i](scope)
 }
 private fun layer(block:DrawScope.()->Unit){layers.add(block)}
 private fun ink(c:Color,alpha:Float)=c.copy(alpha=(alpha*strength).coerceIn(0f,1f))
 private fun at(x:Float,y:Float)=Offset(x*w,y*h)
 private fun path(vararg xy:Float)=Path().apply{
  moveTo(xy[0]*w,xy[1]*h)
  for(i in 2 until xy.size step 2)lineTo(xy[i]*w,xy[i+1]*h)
 }
 private fun Path.bend(x1:Float,y1:Float,x2:Float,y2:Float,x3:Float,y3:Float)=
  cubicTo(x1*w,y1*h,x2*w,y2*h,x3*w,y3*h)

 private fun wash(x:Float,y:Float,rx:Float,ry:Float,c:Color,opacity:Float,drift:Float=1f){
  val p=at(x,y)
  val r=w*rx
  val light=Brush.radialGradient(0f to ink(c,opacity),.43f to ink(c,opacity*.62f),1f to ink(c,0f),center=p,radius=r)
  layer{withTransform({translate(dx*drift,dy*drift);scale(1f,h*ry/r,p)}){drawCircle(light,r,p)}}
 }

 private fun aurora(){
  wash(.23f,.27f,.77f,.54f,b,.13f)
  wash(.86f,.55f,.52f,.47f,a,.11f,-1f)
  val light=Brush.verticalGradient(0f to ink(b,0f),.51f to ink(b,.1f),.88f to ink(a,.27f),1f to ink(a,0f),
   startY=-.58f*h,endY=0f)
  val pitch=w/104f
  val height=.58f*h
  val crest=FloatArray(114){i->h*(.58f+.14f*sin(i*.065f)+.05f*sin(i*.13f+1.2f))}
  val sway=FloatArray(crest.size){i->cos(i*.08f)}
  val glow=FloatArray(crest.size){i->.75f+.14f*cos(i*.39f)+.11f*sin(i*1.72f)}
  layer{
   // Snap adjoining edges together instead of overlapping translucent strips as they drift.
   var left=round(-5*pitch+dx)
   for(i in crest.indices){
    val right=round((i-4)*pitch+dx)
    translate(left,crest[i]+dy*sway[i]){drawRect(light,Offset(0f,-height),Size(right-left,height),alpha=glow[i])}
    left=right
   }
  }
 }

 private fun north(){
  wash(.37f,.51f,.82f,.42f,b,.23f)
  val sky=path(-.1f,.49f).apply{bend(.38f,.34f,.27f,.57f,1.1f,.06f);bend(.55f,.65f,.31f,.41f,-.1f,.69f)}
  val veil=Brush.verticalGradient(listOf(ink(a,0f),ink(a,.22f),ink(b,0f)),endY=h*.72f)
  layer{translate(-dx,dy){drawPath(sky,veil)}}
  dust(.4f)
  val far=path(0f,.68f,.19f,.52f,.28f,.59f,.42f,.48f,.65f,.67f,.78f,.6f,1f,.76f,1f,1f,0f,1f)
  val near=path(0f,.58f,.32f,.78f,.49f,.69f,.57f,.72f,.81f,.5f,.88f,.58f,1f,.53f,1f,1f,0f,1f)
  val ridge=Brush.verticalGradient(listOf(ink(a,.2f),ink(a,0f)),startY=.5f*h,endY=h)
  layer{drawPath(far,ink(b,.11f));drawPath(near,ridge)}
 }

 private fun relief(){
  fun hill(x:Float,y:Float,dir:Float,c:Color){
   val minor=Path()
   val major=Path()
   for(i in 1..13){
    val rx=w*(.04f+.051f*i)*dir
    val ry=h*(.02f+.034f*i)*dir
    val cx=w*x+rx*.21f
    val cy=h*y
    with(if(i%4==0)major else minor){
     moveTo(cx-rx,cy)
     cubicTo(cx-rx,cy-ry*.59f,cx-rx*.2f,cy-ry*1.35f,cx+rx*.6f,cy-ry)
     cubicTo(cx+rx*1.55f,cy-ry*.55f,cx+rx*.51f,cy-ry*.1f,cx+rx*.6f,cy+ry*.55f)
     cubicTo(cx+rx*.74f,cy+ry*1.39f,cx-rx*.3f,cy+ry*.56f,cx-rx*.63f,cy+ry*.49f)
     cubicTo(cx-rx*.94f,cy+ry*.43f,cx-rx,cy+ry*.35f,cx-rx,cy)
    }
   }
   layer{translate(dx*dir,dy*dir){drawPath(minor,ink(c,.135f),style=pen);drawPath(major,ink(c,.24f),style=pen)}}
  }
  hill(.72f,.18f,1f,a);hill(.21f,.81f,-1f,b)
 }

 private fun silk(){
  val fold=path(-.34f,1.12f).apply{
   bend(1.05f,.59f,-.21f,.28f,1.16f,-.12f)
   bend(.37f,.38f,1.01f,.71f,-.34f,1.12f)
  }
  val sheen=Brush.linearGradient(0f to ink(a,0f),.29f to ink(a,.17f),.49f to ink(b,.035f),
   .76f to ink(b,.2f),1f to ink(a,0f),start=at(.92f,0f),end=at(.1f,1f))
  layer{
   for(i in -2..2)translate((w+dx*3f)*i*.22f,dy){drawPath(fold,sheen)}
  }
 }

 private fun dust(height:Float){
  val random=Random(76)
  val specks=List(96){at(random.nextFloat(),random.nextFloat()*height)}
  layer{drawPoints(specks,PointMode.Points,ink(a,.25f),hair*1.5f,StrokeCap.Round)}
 }
 private fun stars(){
  dust(1f)
  fun figure(c:Color,vararg xy:Float){
   val joins=path(xy=xy)
   val dots=List(xy.size/2){i->at(xy[i*2],xy[i*2+1])}
   val core=dots[1]
   val r=max(hair*1.7f,d*.006f)
   layer{
    drawPath(joins,ink(c,.17f),style=pen)
    drawPoints(dots,PointMode.Points,ink(c,.37f),2*r,StrokeCap.Round)
    drawCircle(ink(c,.09f),r*(3f+dx/w*18f),core)
    drawCircle(ink(c,.33f),r*1.32f,core)
   }
  }
  figure(a,.03f,.25f,.19f,.12f,.29f,.31f,.4f,.21f,.52f,.36f)
  figure(b,.99f,.13f,.78f,.27f,.65f,.54f,.87f,.62f,.92f,.44f,.78f,.27f)
  figure(a,.03f,.83f,.24f,.65f,.37f,.75f,.49f,.68f,.61f,.87f)
 }

 private fun ripples(){
  val step=max(hair*6.6f,max(w,h)/35f)
  val groups=Array(14){ArrayList<Offset>()}
  val origin=at(.36f,.44f)
  for(j in 0..(h/step).toInt())for(i in 0..(w/step).toInt()){
   val p=Offset((i+.5f*(j%2))*step,j*step)
   groups[((p-origin).getDistance()*2f/step).toInt()%groups.size].add(p)
  }
  layer{
   for(i in groups.indices){
    val pulse=.5f+.5f*cos(TURN*(i.toFloat()/groups.size-2*phase))
    drawPoints(groups[i],PointMode.Points,ink(if(i<7)a else b,.1f+.17f*pulse),step*(.14f+.32f*pulse),StrokeCap.Round)
   }
  }
 }

 private fun threads(){
  for(dir in intArrayOf(-1,1)){
   val strands=Path()
   repeat(10){i->
    val y=(i-4.5f)*.033f
    strands.moveTo(-.1f*w,(.5f+dir*.2f+y)*h)
    strands.bend(.33f,.5f+dir*.42f-y,.6f,.5f-dir*.58f+y,1.1f,.5f-dir*.12f+y)
   }
   val dye=Brush.horizontalGradient(listOf(ink(a,.21f),ink(b,.065f),ink(if(dir>0)b else a,.23f)))
   layer{translate(dx*dir,dy*dir){drawPath(strands,dye,style=pen)}}
  }
 }

 private fun rays(){
  wash(.83f,.01f,.64f,.51f,b,.15f)
  val source=at(.84f,-.16f)
  val shafts=Path()
  for(x in floatArrayOf(-1.6f,-.85f,-.31f,.22f,.62f)){
   shafts.moveTo(source.x,source.y)
   shafts.lineTo(x*w,1.2f*h);shafts.lineTo((x+.08f+(1-x)*.12f)*w,1.2f*h);shafts.close()
  }
  val sun=Brush.verticalGradient(listOf(ink(a,.22f),ink(a,0f)),endY=h)
  layer{rotate(2f*dx/(.028f*w),source){drawPath(shafts,sun)}}
 }

 private fun droplets(){
  val pool=path(-.09f,.12f).apply{
   bend(.03f,-.09f,.4f,.03f,.37f,.21f);bend(.34f,.4f,.68f,.26f,.64f,.46f)
   bend(.59f,.66f,.38f,.45f,.25f,.47f);bend(.03f,.53f,-.17f,.38f,-.09f,.12f)
  }
  val paint=Brush.linearGradient(listOf(ink(a,.23f),ink(b,.07f),ink(b,.18f)),at(0f,.04f),at(.57f,.48f))
  layer{translate(dx,dy){drawPath(pool,paint);drawCircle(ink(b,.15f),d*.065f,at(.72f,.23f))}}
  layer{rotate(180f){translate(dx,-dy){drawPath(pool,paint);drawCircle(ink(a,.11f),d*.1f,at(.79f,.35f))}}}
 }

 private fun rain(){
  val random=Random(18)
  val pitch=max(max(w,h)/38f,hair*8.6f)
  val r=pitch*.18f
  repeat((w/pitch).toInt()){i->
   val count=max(3,(h/pitch*(.31f+.46f*random.nextFloat())).toInt())
   val stream=Path()
   repeat(count){j->
    val y=-j*pitch
    if(random.nextBoolean())stream.addOval(Rect(-r,y-3*r,r,y))
    else{stream.moveTo(-r,y-2*r);stream.lineTo(0f,y-3*r);stream.lineTo(0f,y)}
   }
   val c=if(i%3==0)b else a
   val tail=Brush.verticalGradient(0f to ink(c,0f),.75f to ink(c,.13f),1f to ink(c,.31f),startY=-count*pitch,endY=0f)
   val start=random.nextFloat()
   val speed=1+i%3
   layer{
    val y=h*((start+phase*speed)%1f)
    translate((i+.55f)*pitch,y){
     drawPath(stream,tail,style=pen)
     if(y<count*pitch)translate(0f,h){drawPath(stream,tail,style=pen)}
    }
   }
  }
 }

 private fun signal(){
  val ticks=Path()
  for(i in 0..40){
   val len=if(i%5==0).024f else .008f
   ticks.moveTo(i*w/40f,h*(.5f-len));ticks.lineTo(i*w/40f,h*(.5f+len))
  }
  layer{drawPath(ticks,ink(b,.12f),style=pen)}
  repeat(3){i->
   val trace=Path()
   for(j in -16..336){
    val x=j/320f
    val envelope=.035f+.26f*exp(-((x-.37f)*6).pow(2))+.12f*exp(-((x-.78f)*8).pow(2))
    val y=.5f+envelope*sin(54f*x+i*.65f)*(.95f-i*.22f)
    if(j==-16)trace.moveTo(x*w,y*h) else trace.lineTo(x*w,y*h)
   }
   layer{translate(dx*(1f-i*.7f),0f){drawPath(trace,ink(if(i==0)a else b,.25f-.07f*i),style=pen)}}
  }
 }

 private fun radar(){
  val p=at(.56f,.44f)
  val r=d*.59f
  val sweep=Brush.sweepGradient(0f to ink(a,0f),.79f to ink(a,0f),1f to ink(a,.21f),center=p)
  val contacts=listOf(p+Offset(-.38f*r,-.34f*r),p+Offset(.29f*r,-.23f*r),p+Offset(.18f*r,.63f*r))
  layer{
   for(i in 1..4)drawCircle(ink(b,.15f),i*r/4,p,style=pen)
   drawLine(ink(b,.11f),Offset(0f,p.y),Offset(w,p.y),hair)
   drawLine(ink(b,.11f),Offset(p.x,0f),Offset(p.x,h),hair)
   rotate(phase*360f-22f,p){drawCircle(sweep,r,p);drawLine(ink(a,.23f),p,p+Offset(r,0f),hair)}
   drawPoints(contacts,PointMode.Points,ink(a,.36f),hair*4.5f,StrokeCap.Round)
  }
 }

 private fun water(){
  wash(.81f,.22f,.75f,.48f,b,.15f)
  val cell=max(w,h)/6f
  val glints=Path()
  fun knot(i:Int,j:Int)=Offset((i+.3f*sin(i*3.1f+j*1.8f))*cell,(j+.28f*cos(i*1.7f-j*2.9f))*cell)
  fun arc(p:Offset,q:Offset){
   val v=q-p
   val n=Offset(-v.y,v.x)
   val s=.23f*sin(p.x/cell+q.y*2/cell)
   val m=p+v*.5f+n*s
   glints.moveTo(p.x,p.y)
   glints.cubicTo(m.x,m.y,m.x,m.y,q.x,q.y)
   glints.cubicTo(m.x+n.x*.1f,m.y+n.y*.1f,m.x-n.x*.1f,m.y-n.y*.1f,p.x,p.y)
  }
  for(i in -1..ceil(w/cell).toInt())for(j in -1..ceil(h/cell).toInt()){
   val p=knot(i,j)
   arc(p,knot(i+1,j));arc(p,knot(i,j+1))
  }
  val foam=Brush.linearGradient(listOf(ink(a,.23f),ink(b,.08f),ink(a,.19f)),at(0f,0f),at(1f,.8f))
  layer{translate(dx,-dy){drawPath(glints,foam);drawPath(glints,foam,alpha=.67f,style=pen)}}
 }

 private fun eclipse(){
  dust(1f)
  val p=at(.65f,.34f)
  val r=d*.25f
  val halo=Brush.radialGradient(0f to ink(b,0f),.49f to ink(b,.025f),.59f to ink(a,.24f),1f to ink(b,0f),
   center=p,radius=r*1.7f)
  val disc=Path().apply{addOval(Rect(p,r))}
  val moon=Path().apply{addOval(Rect(p+Offset(.23f*r,.13f*r),r*1.03f))}
  val rim=Path.combine(PathOperation.Difference,disc,moon)
  val light=Brush.linearGradient(listOf(ink(a,.36f),ink(b,.11f)),p-Offset(r,0f),p+Offset(r,0f))
  layer{
   translate(dx,dy){
    drawCircle(halo,r*1.7f,p)
    rotate(24f*sin(phase*TURN),p){drawPath(rim,light)}
   }
  }
 }

 private fun tides(){
  repeat(4){i->
   val y=.39f+i*.145f
   val drift=if(i%2==0)1f else -1f
   val wave=path(-.14f,y).apply{
    bend(.13f,y-.19f*drift,.32f,y+.18f*drift,.55f,y-.03f)
    bend(.83f,y-.22f*drift,.95f,y+.17f*drift,1.14f,y-.04f)
    lineTo(w*1.14f,h*1.16f);lineTo(-w*.14f,h*1.16f);close()
   }
   val c=if(i%2==0)a else b
   val tint=Brush.verticalGradient(listOf(ink(c,.22f),ink(c,0f)),startY=h*(y-.11f),endY=h*(y+.18f))
   layer{translate(dx*drift*(1.4f+i*.45f),dy*drift){
    drawPath(wave,tint);drawPath(wave,ink(c,.18f),style=pen)
   }}
  }
 }

 private fun current(){
  val cobalt=lerp(a,Color(0xFF4347F5),.69f)
  val sea=lerp(b,Color(0xFF17CFDD),.63f)
  wash(.12f,.14f,.93f,.34f,cobalt,.49f)
  wash(.92f,.86f,.86f,.36f,sea,.33f,-1f)
  fun ribbon(y:Float,drift:Float,left:Color,right:Color){
   val crest=path(-.22f,y+.06f).apply{
    bend(.28f,y+.17f,.29f,y-.08f,.73f,y-.04f)
    bend(.91f,y-.02f,1.08f,y-.07f,1.22f,y-.15f)
   }
   val veil=Path().apply{
    addPath(crest)
    bend(.74f,y+.23f,.35f,y-.06f,-.22f,y+.26f)
    close()
   }
   val body=Brush.linearGradient(0f to ink(left,.08f),.34f to ink(left,.47f),.64f to ink(right,.27f),
    1f to ink(right,0f),start=at(.07f,y-.095f),end=at(.81f,y+.19f))
   val light=Brush.horizontalGradient(0f to ink(left,0f),.2f to ink(left,.55f),.39f to ink(a,.14f),
    .73f to ink(right,.68f),1f to ink(right,0f))
   layer{translate(dx*drift,dy*drift*.75f){
    drawPath(veil,body)
    drawPath(crest,light,style=pen)
   }}
  }
  ribbon(.105f,1.3f,sea,cobalt)
  ribbon(.235f,-1.6f,cobalt,sea)
  ribbon(.76f,-1.4f,sea,cobalt)
  ribbon(.87f,1.85f,cobalt,sea)
 }

 private fun dusk(){
  val sun=at(.72f,.215f)
  val amber=lerp(a,Color(0xFFFFB069),.68f)
  val dusk=lerp(b,Color(0xFFE6686D),.66f)
  wash(.68f,.24f,.88f,.32f,dusk,.25f,.6f)
  wash(.74f,.22f,.43f,.25f,amber,.32f,-.45f)
  val disc=Brush.verticalGradient(listOf(ink(amber,.91f),ink(dusk,.48f)),sun.y-d*.095f,sun.y+d*.095f)
  layer{drawCircle(disc,d*.095f,sun)}
  fun ridge(y:Float,drift:Float,c:Color,opacity:Float,points:FloatArray){
   val ridge=path(-.14f,y).apply{
    for(i in points.indices step 6)bend(points[i],points[i+1],points[i+2],points[i+3],points[i+4],points[i+5])
    lineTo(w*1.14f,h*1.14f);lineTo(-.14f*w,h*1.14f);close()
   }
   val air=Brush.verticalGradient(listOf(ink(c,opacity),ink(c,0f)),h*(y-.1f),h*(y+.17f))
   layer{translate(dx*drift,0f){drawPath(ridge,air)}}
  }
  ridge(.35f, .4f,dusk,.48f,floatArrayOf(.21f,.1f,.5f,.39f,.76f,.246f,.94f,.18f,1.02f,.23f,1.14f,.13f))
  ridge(.25f,-.7f,Color(0xFF733750),.7f,floatArrayOf(.18f,.18f,.28f,.47f,.67f,.33f,.92f,.26f,1f,.36f,1.14f,.34f))
  ridge(.46f, .8f,b,.18f,floatArrayOf(.16f,.48f,.36f,.25f,.59f,.38f,.76f,.46f,1.03f,.25f,1.14f,.21f))
  ridge(.72f,-1f,dusk,.22f,floatArrayOf(.12f,.54f,.34f,.85f,.67f,.74f,.93f,.65f,.95f,.71f,1.14f,.6f))
  ridge(.84f,1.1f,amber,.19f,floatArrayOf(.34f,.9f,.61f,.54f,.74f,.73f,.86f,.85f,.97f,.71f,1.14f,.8f))
 }

 private fun bokeh(){
  fun lens(x:Float,y:Float,r:Float,c:Color){
   val p=at(x,y)
   val radius=d*r
   val glow=Brush.radialGradient(0f to ink(c,.06f),.69f to ink(c,.11f),.83f to ink(c,.17f),1f to ink(c,0f),
    center=p,radius=radius)
   layer{translate(dx*(1f-8*r),dy*(1f+3*r)){drawCircle(glow,radius,p)}}
  }
  lens(.05f,.19f,.29f,a);lens(.16f,.32f,.17f,b);lens(.35f,.2f,.07f,a)
  lens(.8f,.12f,.1f,b);lens(.94f,.49f,.27f,b);lens(.72f,.55f,.11f,a)
  lens(.49f,.79f,.24f,a);lens(.59f,.89f,.16f,b);lens(.16f,.71f,.08f,b)
 }
}
