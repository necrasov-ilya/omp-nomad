package dev.nksv.omp

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

private fun ChartData.value(i:Int)=values[i].toString().removeSuffix(".0").replace('.',',')+if(unit.isBlank())"" else " $unit"

@Composable internal fun ChartView(data:ChartData){
 var full by remember(data){mutableStateOf(false)}
 var scenario by remember(data){mutableIntStateOf(0)}
 val chart=remember(data,scenario){data.copy(index=scenario)}
 val title=chart.title.ifBlank{when(chart.type){"line"->"График";"donut"->"Доли";else->"Сравнение"}}
 val selected=remember(data){mutableIntStateOf(if(chart.type=="line")chart.labels.lastIndex else chart.values.indexOf(chart.values.max()))}
 val i=selected.intValue
 FigureCard(title,R.drawable.ic_activity,open={full=true},openLabel="Развернуть график"){
  Row(Modifier.semantics{contentDescription="${chart.labels[i]}: ${chart.value(i)}"},
   horizontalArrangement=Arrangement.spacedBy(5.dp)){
   val name=chart.series[scenario].name
   val prefix=if(name.isEmpty())"" else "$name · "
   Text(prefix+chart.labels[i],Modifier.weight(1f,fill=false),color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
   Text(chart.value(i),color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
  }
 }
 if(full)ReaderWindow(title,{full=false}){
  Column(Modifier.widthIn(max=760.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=12.dp)){
   if(chart.series.size>1){
    ChoiceBar(chart.series.map{it.name},scenario){scenario=it}
    Spacer(Modifier.height(16.dp))
   }
   when(chart.type){
    "line"->{
     LinePlot(chart,selected)
     HorizontalDivider(Modifier.padding(top=12.dp),color=LineColor)
     chart.labels.indices.forEach{n->Datum(chart,n,selected,if(n==selected.intValue)Sky else Quiet)}
    }
    "donut"->RingPlot(chart,selected)
    else->Bars(chart)
   }
  }
 }
}

@Composable private fun Bars(chart:ChartData){
 // Keep the scale fixed when a user compares scenarios.
 val low=minOf(0.0,chart.series.minOf{it.points.min()})
 val high=maxOf(0.0,chart.series.maxOf{it.points.max()})
 val range=if(high==low)1.0 else high-low
 val zero=(-low/range).toFloat()
 val track=LineColor
 chart.labels.indices.forEach{i->
  val v=chart.values[i]
  val color=if(v<0)Violet else Sky
  Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){}.padding(top=8.dp,bottom=5.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
   Text(chart.labels[i],Modifier.weight(1f),color=Ink,fontSize=14.sp)
   Text(chart.value(i),Modifier.widthIn(max=140.dp),textAlign=TextAlign.End,fontSize=14.sp,fontWeight=Bold,color=Ink)
  }
  Canvas(Modifier.fillMaxWidth().height(8.dp)){
   val x=zero*size.width
   val end=((v-low)/range).toFloat()*size.width
   val r=CornerRadius(size.height/2)
   drawRoundRect(track,cornerRadius=r)
   if(x!=end)drawRoundRect(color,Offset(min(x,end),0f),Size(abs(x-end),size.height),r)
   if(zero>0f&&zero<1f)drawLine(color,Offset(x,0f),Offset(x,size.height),1.dp.toPx())
  }
  Spacer(Modifier.height(6.dp))
 }
}

@Composable private fun LinePlot(chart:ChartData,selected:MutableIntState){
 val i=selected.intValue
 val values=chart.values
 val last=values.lastIndex
 val low=chart.series.minOf{it.points.min()}
 val high=chart.series.maxOf{it.points.max()}
 val sky=Sky;val line=LineColor;val background=Panel
 val pulse=rememberPulse()
 fun pick(x:Float,width:Int){
  if(width==0)return
  val next=(x/width*last).roundToInt().coerceIn(0,last)
  if(next!=selected.intValue){selected.intValue=next;pulse(Pulse.Tick)}
 }
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
  Text(chart.value(i),Modifier.weight(1f,false),fontSize=23.sp,lineHeight=28.sp,fontWeight=Bold,color=Ink)
  Text(chart.labels[i],Modifier.weight(1f),color=Muted,fontSize=14.sp)
 }
 Canvas(Modifier.fillMaxWidth().padding(vertical=10.dp,horizontal=6.dp).height(234.dp)
  .semantics{
   contentDescription="${chart.labels[i]}: ${chart.value(i)}"
   progressBarRangeInfo=ProgressBarRangeInfo(i.toFloat(),0f..last.toFloat(),last-1)
   setProgress{selected.intValue=it.roundToInt().coerceIn(0,last);true}
  }.pointerInput(last,selected,pulse){detectTapGestures{pick(it.x,size.width)}}
  .pointerInput(last,selected,pulse){detectHorizontalDragGestures{change,_->pick(change.position.x,size.width)}}){
  val pad=7.dp.toPx()
  fun pos(index:Int):Offset{
   val fraction=if(low==high).5f else ((high-values[index])/(high-low)).toFloat()
   return Offset(size.width*index/last,pad+fraction*(size.height-2*pad))
  }
  for(j in 0..3){
   val y=pad+(size.height-2*pad)*j/3
   drawLine(line,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
  }
  val path=Path()
  for(j in values.indices){val p=pos(j);if(j==0)path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)}
  drawPath(path,sky,style=Stroke(2.5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
  path.lineTo(size.width,size.height);path.lineTo(0f,size.height);path.close()
  drawPath(path,Brush.verticalGradient(listOf(sky.copy(.22f),sky.copy(.01f))))
  val mark=pos(i)
  drawLine(sky.copy(.6f),Offset(mark.x,0f),Offset(mark.x,size.height),1.dp.toPx())
  drawCircle(background,7.dp.toPx(),mark);drawCircle(sky,5.dp.toPx(),mark)
 }
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
  Text(chart.labels.first(),Modifier.weight(1f),fontSize=12.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
  Text(chart.labels.last(),Modifier.weight(1f),fontSize=12.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.End)
 }
}

@Composable private fun ColumnScope.RingPlot(chart:ChartData,selected:MutableIntState){
 val sum=chart.values.sum()
 val colors=listOf(Sky,Mint,Violet,Alarm)
 val tones=chart.values.indices.map{i->lerp(colors[i%4],Ink,(i/4)*.26f)}
 val index=selected.intValue
 Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical=10.dp).size(148.dp),contentAlignment=Alignment.Center){
  Canvas(Modifier.fillMaxSize()){
   var start=-90f
   val inset=12.dp.toPx()
   chart.values.forEachIndexed{i,v->
    val sweep=(v/sum*360).toFloat()
    drawArc(tones[i],start,sweep,false,Offset(inset,inset),Size(size.width-2*inset,size.height-2*inset),
     style=Stroke(if(i==index)22.dp.toPx() else 14.dp.toPx()))
    start+=sweep
   }
  }
  Text("${(chart.values[index]/sum*100).roundToInt()}%",fontWeight=Bold,fontSize=21.sp,color=Ink)
 }
 chart.labels.indices.forEach{i->Datum(chart,i,selected,tones[i])}
}

@Composable private fun Datum(chart:ChartData,i:Int,selected:MutableIntState,color:Color){
 val active=i==selected.intValue
 Row(Modifier.fillMaxWidth().background(if(active)Sky.copy(.09f) else Color.Transparent,rounded(12))
  .clickable(role=Role.Button,onClick=touch{selected.intValue=i}).heightIn(min=48.dp).padding(horizontal=10.dp),
  horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
  Dot(color,9)
  Text(chart.labels[i],Modifier.weight(1f),fontSize=14.sp,color=Ink)
  Text(chart.value(i),Modifier.widthIn(max=140.dp),textAlign=TextAlign.End,fontSize=14.sp,color=if(active)Sky else Ink,fontWeight=Medium)
 }
}
