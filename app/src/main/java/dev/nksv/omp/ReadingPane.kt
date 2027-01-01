package dev.nksv.omp

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

@Composable internal fun ReaderWindow(title:String,close:()->Unit,action:@Composable ()->Unit={},content:@Composable ColumnScope.()->Unit){
 Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
  // On Android 15 the screen size includes the bars, but floating windows still fit inside them.
  if(Build.VERSION.SDK_INT>=35){
   val window=(LocalView.current.parent as DialogWindowProvider).window
   LaunchedEffect(window){
    window.attributes=window.attributes.apply{
     setFitInsetsTypes(0)
     layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
   }
  }
  CompositionLocalProvider(LocalFrost provides null){
   Column(Modifier.fillMaxSize().background(Ground).safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally){
    Head(title,onBack=close,right=action)
    content()
   }
  }
 }
}

// Keep one horizontal offset and stable column bounds across lazily composed rows.
private class Grid(val rows:List<List<String>>,width:Dp,scale:Float,val markdown:Boolean){
 val scroll=ScrollState(0)
 val widths:List<Dp>
 init{
  val lengths=IntArray(rows.maxOfOrNull{it.size}?:0)
  for(i in 0 until minOf(100,rows.size))rows[i].forEachIndexed{j,text->lengths[j]=maxOf(lengths[j],text.length)}
  val natural=lengths.map{(24f+it.coerceIn(7,23)*8f*scale).dp}
  val extra=maxOf(0.dp,width-natural.fold(0.dp){a,b->a+b})/natural.size.coerceAtLeast(1)
  widths=natural.map{it+extra}
 }
}

@Composable private fun Grid.RowAt(i:Int,compact:Boolean){
 val row=rows[i]
 val head=i==0
 val bg=when{head->Surface2;i%2==0->Ink.copy(.035f);else->androidx.compose.ui.graphics.Color.Transparent}
 Row(Modifier.fillMaxWidth().background(bg).horizontalScroll(scroll)){
  for(j in widths.indices){
   val value=row.getOrNull(j).orEmpty()
   val label=if(markdown)linkedText(value) else androidx.compose.ui.text.AnnotatedString(value)
   Text(label,Modifier.width(widths[j]).padding(horizontal=12.dp,vertical=10.dp),
    color=Ink,fontSize=14.sp,lineHeight=20.sp,fontWeight=if(head)Bold else null,
    maxLines=if(compact)3 else Int.MAX_VALUE,overflow=TextOverflow.Ellipsis)
  }
 }
}

@Composable internal fun BookView(blocks:List<DocBlock>,markdown:Boolean=false){
 BoxWithConstraints(Modifier.widthIn(max=920.dp).fillMaxSize()){
  val width=maxWidth-32.dp
  val scale=LocalDensity.current.fontScale
  val tables=remember(blocks,width,scale,markdown){blocks.map{if(it is DocBlock.Table)Grid(it.rows,width,scale,markdown) else null}}
  SelectionContainer{
   LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp,8.dp,16.dp,30.dp)){
    blocks.forEachIndexed{i,block->when(block){
     is DocBlock.Paragraph->item{
      val heading=block.heading
      Text(block.text,Modifier.fillMaxWidth().then(if(heading)Modifier.semantics{heading()} else Modifier)
       .padding(top=if(heading&&i>0)18.dp else 4.dp,bottom=8.dp),color=Ink,
       fontSize=if(heading)21.sp else 16.sp,lineHeight=if(heading)28.sp else 25.sp,fontWeight=if(heading)Bold else null)
     }
     is DocBlock.Table->{
      val grid=tables[i]!!
      items(block.rows.size){row->grid.RowAt(row,false)}
      item{Spacer(Modifier.height(12.dp))}
     }
    }}
   }
  }
 }
}

@Composable internal fun InlineTable(rows:List<List<String>>){
 var full by remember{mutableStateOf(false)}
 Group{
  BoxWithConstraints(Modifier.fillMaxWidth()){
   val width=maxWidth
   val scale=LocalDensity.current.fontScale
   val grid=remember(rows,width,scale){Grid(rows,width,scale,true)}
   SelectionContainer{Column{repeat(minOf(7,rows.size)){grid.RowAt(it,true)}}}
  }
  TextButton(onClick=touch{full=true},modifier=Modifier.fillMaxWidth()){
   Text(if(rows.size>7)bi("Все строки (${rows.size-1})","All rows (${rows.size-1})") else bi("Развернуть таблицу","Expand table"),color=Sky)
  }
 }
 if(full)ReaderWindow(bi("Таблица","Table"),{full=false}){BookView(remember(rows){listOf(DocBlock.Table(rows))},markdown=true)}
}

@Composable internal fun SourceText(text:String,mono:Boolean){
 // A minified file can be a single multi-megabyte line. Split at character boundaries, not bytes.
 val pieces=remember(text){
  buildList{
   var start=0
   while(start<text.length){
    var end=minOf(start+4096,text.length)
    if(end<text.length){
     var split=end
     while(split>start+2048&&text[split-1]!='\n')split--
     if(split>start+2048)end=split else if(text[end].isLowSurrogate())end--
    }
    add(text.substring(start,end).removeSuffix("\n"));start=end
   }
  }
 }
 SelectionContainer{
  LazyColumn(Modifier.widthIn(max=920.dp).fillMaxSize(),contentPadding=PaddingValues(16.dp,10.dp)){
   itemsIndexed(pieces){_,piece->Text(piece,Modifier.fillMaxWidth(),color=Ink,
    fontSize=if(mono)14.sp else 16.sp,lineHeight=if(mono)21.sp else 25.sp,fontFamily=if(mono)Mono else null)}
  }
 }
}
