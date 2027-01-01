package dev.nksv.omp

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory

private val INVALID get()=bi("Документ повреждён или защищён паролем. Сохраните копию без пароля в исходном формате.","The document is damaged or password-protected. Save a copy in its original format without a password.")
private val LARGE get()=bi("Документ слишком большой для просмотра. Сохраните копию и откройте её в офисном приложении.","Document too large to preview. Save a copy and open it in an office app.")
private val UNSAFE get()=bi("Документы с DTD и внешними сущностями не поддерживаются. Пересохраните файл в офисном приложении.","Documents with DTDs or external entities are unsupported. Save the file again in an office app.")
private const val MAX_TEXT=1_000_000
private const val MAX_RUN=65536
private const val MAX_ROWS=10000
private const val MAX_COLS=128
private const val MAX_CELLS=50000
private const val MAX_PAGES=256

private fun limit(ok:Boolean)=check(ok){LARGE}
private fun valid(ok:Boolean)=check(ok){INVALID}

// Count expanded output too: ODT repeats and references to one XLSX string can dwarf the XML.
private class OfficeLimits {
 private var chars=0L
 private var rows=0
 private var cells=0
 private var blocks=0
 fun text(n:Long){chars+=n;limit(chars<=MAX_TEXT)}
 fun rows(n:Int){rows+=n;limit(rows<=MAX_ROWS)}
 fun cells(n:Int){cells+=n;limit(cells<=MAX_CELLS)}
 fun block(){limit(++blocks<=5000)}
}

// SAX closes its input after each part. Only the outer ZIP owner closes the actual stream.
private class PartInput(private val zip:ZipInputStream):InputStream(){
 var xml=false
 private var total=0
 private var markup=0
 private fun count(n:Int){
  total+=n
  if(xml)markup+=n
  limit(total<=64*1024*1024 && markup<=16*1024*1024)
 }
 override fun read():Int=zip.read().also{if(it>=0)count(1)}
 override fun read(b:ByteArray,off:Int,len:Int):Int=zip.read(b,off,len).also{if(it>0)count(it)}
}

private fun Attributes.attr(key:String,qualified:Boolean=false):String?{
 for(i in 0 until length)if(getLocalName(i)==key && (!qualified||!getURI(i).isNullOrEmpty()))return getValue(i)
 return null
}
private fun Attributes.number(key:String,max:Int,default:Int=1):Int{
 val raw=attr(key)?:return default
 val n=raw.toIntOrNull()?:error(INVALID)
 valid(n>0)
 limit(n<=max)
 return n
}

private abstract class OfficePart(private val root:String):DefaultHandler2(){
 protected var depth=0
  private set
 private var ignored=0
 private var elements=0
 protected fun skip(){ignored=depth}
 protected abstract fun open(name:String,a:Attributes)
 protected open fun close(name:String){}
 protected open fun text(ch:CharArray,start:Int,n:Int){}
 final override fun startElement(uri:String,local:String,qName:String,a:Attributes){
  limit(++depth<=96 && ++elements<=500000 && a.length<=256)
  if(depth==1)valid(local==root)
  if(ignored==0)open(local,a)
 }
 final override fun endElement(uri:String,local:String,qName:String){
  if(ignored==0)close(local)
  if(ignored==depth)ignored=0
  depth--
 }
 final override fun characters(ch:CharArray,start:Int,length:Int){if(ignored==0)text(ch,start,length)}
 // Android's Expat and the JVM's SAX reader both expose this callback before the internal subset.
 final override fun startDTD(name:String?,publicId:String?,systemId:String?){error(UNSAFE)}
 final override fun resolveEntity(publicId:String?,systemId:String?):InputSource=error(UNSAFE)
 final override fun resolveEntity(name:String?,publicId:String?,baseURI:String?,systemId:String?):InputSource=error(UNSAFE)
}

private fun StringBuilder.add(ch:CharArray,start:Int,n:Int){
 limit(length+n<=MAX_RUN)
 appendRange(ch,start,start+n)
}

// WordprocessingML, DrawingML and ODF all carry paragraphs inside or between table cells.
private class FlowPart(private val kind:String,private val out:MutableList<DocBlock>,private val limits:OfficeLimits):
 OfficePart(when(kind){"docx"->"document";"odt"->"document-content";else->"sld"}){
 private val odt=kind=="odt"
 private val tableName=if(odt)"table" else "tbl"
 private val rowName=if(odt)"table-row" else "tr"
 private val cellName=if(odt)"table-cell" else "tc"
 private var body=kind=="pptx"
 private var paragraph=0
 private var heading=false
 private var title=false
 private var run=false
 private val content=StringBuilder()
 private var tables=0
 private var rows=mutableListOf<List<String>>()
 private var row:MutableList<String>?=null
 private var cell:StringBuilder?=null
 private var rowCount=1
 private var colCount=1
 private var span=1

 private fun headingStyle(style:String?)=style!=null && (style.startsWith("Heading",true)||
  style.startsWith("Title",true)||style.startsWith("Заголовок",true))
 override fun open(name:String,a:Attributes){
  if(!body){if(name=="body")body=true;return}
  when(name){
   "del","moveFrom","annotation","tracked-changes","tabs","extLst","Fallback"->skip()
   "ph"->title=a.attr("type")=="title"||a.attr("type")=="ctrTitle"
   "p","h"->if(paragraph==0){
    paragraph=depth
    heading=title||name=="h"||(odt && headingStyle(a.attr("style-name")))
    content.setLength(0)
   }
   "pStyle"->if(headingStyle(a.attr("val")))heading=true
   "outlineLvl"->if((a.attr("val")?.toIntOrNull()?:-1) in 0..8)heading=true
   "t"->run=true
   "tab","br","cr","line-break","noBreakHyphen"->if(paragraph!=0){
    limit(content.length<MAX_RUN)
    content.append(when(name){"tab"->'\t';"noBreakHyphen"->'‑';else->'\n'})
   }
   "s"->if(odt && paragraph!=0){
    val n=a.number("c",MAX_RUN)
    limit(content.length+n<=MAX_RUN)
    repeat(n){content.append(' ')}
   }
   tableName->tables++
   rowName->if(tables==1){
    valid(row==null)
    row=mutableListOf()
    rowCount=a.number("number-rows-repeated",MAX_ROWS)
   }
   cellName,"covered-table-cell"->if(tables==1){
    valid(row!=null && cell==null)
    cell=StringBuilder()
    colCount=a.number("number-columns-repeated",MAX_COLS)
    span=1
   }
   "gridSpan"->if(tables==1 && cell!=null)span=a.number("val",MAX_COLS)
  }
 }
 override fun text(ch:CharArray,start:Int,n:Int){if(paragraph!=0 && (odt||run))content.add(ch,start,n)}
 override fun close(name:String){
  if(!body)return
  when(name){
   "body"->body=false
   "sp"->title=false
   "t"->run=false
   "p","h"->if(paragraph==depth){
    paragraph=0
    limits.text(content.length.toLong())
    if(content.isBlank())return
    val dest=cell
    if(dest==null){
     limits.block()
     out+=DocBlock.Paragraph(content.toString(),heading)
    }else{
     if(dest.isNotEmpty()){dest.append('\n');limits.text(1)}
     limit(dest.length+content.length<=MAX_RUN)
     dest.append(content)
    }
   }
   cellName,"covered-table-cell"->if(tables==1){
    val dest=checkNotNull(row){INVALID}
    val value=checkNotNull(cell){INVALID}.toString()
    limit(dest.size+colCount+span-1<=MAX_COLS)
    limits.text(value.length.toLong()*(colCount-1))
    repeat(colCount){dest.add(value)}
    repeat(span-1){dest.add("")}
    cell=null
   }
   rowName->if(tables==1){
    val current=checkNotNull(row){INVALID}
    limits.rows(rowCount)
    limits.cells(rowCount*current.size)
    if(rowCount>1)limits.text(current.sumOf{it.length.toLong()}*(rowCount-1))
    repeat(rowCount){rows.add(current)}
    row=null
   }
   tableName->if(--tables==0){
    valid(row==null)
    if(rows.readable()){
     limits.block()
     out+=DocBlock.Table(rows)
    }
    rows=mutableListOf()
   }
  }
 }
}

private fun List<List<String>>.readable()=any{row->row.any{it.isNotBlank()}}

// Shared strings may be the last ZIP entry. Keep just the unresolved cell positions, not the XML.
private class SharedStrings {
 private data class Ref(val row:MutableList<String>,val col:Int,val index:Int)
 private val strings=mutableListOf<String>()
 private val refs=mutableListOf<Ref>()
 private var chars=0
 fun add(value:String){
  chars+=value.length
  limit(chars<=MAX_TEXT && strings.size<MAX_CELLS)
  strings.add(value)
 }
 fun reference(row:MutableList<String>,index:Int){refs.add(Ref(row,row.size,index))}
 fun resolve(limits:OfficeLimits){
  for(ref in refs){
   val value=strings.getOrNull(ref.index)?:error(INVALID)
   limits.text(value.length.toLong())
   ref.row[ref.col]=value
  }
 }
}

private fun column(ref:String):Int{
 var n=0
 var i=0
 while(i<ref.length){
  val c=ref[i].uppercaseChar()
  if(c !in 'A'..'Z')break
  n=n*26+(c-'A')+1
  limit(n<=MAX_COLS)
  i++
 }
 valid(n>0 && i<ref.length && ref[i] in '1'..'9')
 var row=0
 while(i<ref.length){
  val c=ref[i++]
  valid(c in '0'..'9')
  row=row*10+(c-'0')
  limit(row<=MAX_ROWS)
 }
 return n
}

private class GridPart(private val shared:SharedStrings,private val limits:OfficeLimits,private val rows:MutableList<List<String>>?=null):
 OfficePart(if(rows==null)"sst" else "worksheet"){
 private val record=if(rows==null)"si" else "c"
 private val value=StringBuilder()
 private val formula=StringBuilder()
 private var row:MutableList<String>?=null
 private var type:String?=null
 private var inside=false
 private var reading:String?=null

 override fun open(name:String,a:Attributes){
  when(name){
   "rPh","extLst"->skip()
   "row"->if(rows!=null){
    valid(row==null)
    val index=a.number("r",MAX_ROWS,rows.size+1)
    valid(index>rows.size)
    limits.rows(index-rows.size)
    while(rows.size<index-1)rows.add(emptyList())
    val next=mutableListOf<String>()
    rows.add(next)
    row=next
   }
   record->{
    valid(!inside)
    inside=true
    value.setLength(0)
    formula.setLength(0)
    if(rows!=null){
     val dest=checkNotNull(row){INVALID}
     val col=a.attr("r")?.let(::column)?:dest.size+1
     limit(col<=MAX_COLS)
     valid(col>dest.size)
     limits.cells(col-dest.size)
     while(dest.size<col-1)dest.add("")
     type=a.attr("t")
    }
   }
   "t","v","f"->if(inside)reading=name
  }
 }
 override fun text(ch:CharArray,start:Int,n:Int){
  when(reading){"f"->formula.add(ch,start,n);"v","t"->value.add(ch,start,n)}
 }
 override fun close(name:String){
  when(name){
   "row"->row=null
   reading->reading=null
   record->{
    inside=false
    if(rows==null){shared.add(value.toString());return}
    val dest=checkNotNull(row){INVALID}
    val cell=when{
     value.isEmpty() && formula.isNotEmpty()->"=$formula"
     type=="s" && value.isNotEmpty()->{
      shared.reference(dest,value.toString().trim().toIntOrNull()?:error(INVALID))
      ""
     }
     type=="b" && value.isNotEmpty()->when(value.toString().trim()){
      "1","true"->"TRUE"
      "0","false"->"FALSE"
      else->error(INVALID)
     }
     else->value.toString()
    }
    limits.text(cell.length.toLong())
    dest.add(cell)
   }
  }
 }
}

private class OfficeDocument(private val kind:String){
 private val limits=OfficeLimits()
 private val output=mutableListOf<DocBlock>()
 private val shared=SharedStrings()
 private val slides=kind=="pptx"
 private val folder=if(slides)"ppt" else "xl"
 private val index=if(slides)"presentation" else "workbook"
 private val pagePrefix=if(slides)"ppt/slides/slide" else "xl/worksheets/sheet"
 private val indexPath="$folder/$index.xml"
 private val relsPath="$folder/_rels/$index.xml.rels"
 private val pages=sortedMapOf<Int,List<DocBlock>>()
 private data class Page(val id:String?,val title:String?)
 private val order=mutableListOf<Page>()
 private val links=mutableMapOf<String,Int>()
 private var relationships=false
 private var indexed=false
 private fun pageNumber(path:String):Int?{
  if(!path.startsWith(pagePrefix)||!path.endsWith(".xml"))return null
  return path.substring(pagePrefix.length,path.length-4).toIntOrNull()?.takeIf{it>0}
 }

 private inner class IndexPart(val rels:Boolean):OfficePart(if(rels)"Relationships" else index){
  override fun open(name:String,a:Attributes){
   if(name=="extLst"){skip();return}
   if(rels){
    if(name!="Relationship"||a.attr("TargetMode")=="External")return
    val raw=a.attr("Target")?:return
    val path=if(raw.startsWith('/'))raw.drop(1) else "$folder/${raw.removePrefix("./")}"
    val number=pageNumber(path)?:return
    val id=a.attr("Id")?:error(INVALID)
    limit(links.size<MAX_PAGES && id.length<=512)
    valid(links.put(id,number)==null)
   }else if(name==if(slides)"sldId" else "sheet"){
    // A PowerPoint sldId has both a numeric id and a relationship-qualified r:id.
    val id=a.attr("id",qualified=true)
    val title=if(slides)null else a.attr("name")
    limit(order.size<MAX_PAGES && id.orEmpty().length<=512 && title.orEmpty().length<=256)
    order.add(Page(id,title))
   }
  }
 }

 fun part(path:String):OfficePart?{
  if(kind=="docx"||kind=="odt"){
   val main=if(kind=="odt")"content.xml" else "word/document.xml"
   return if(path==main)FlowPart(kind,output,limits) else null
  }
  if(path==indexPath){indexed=true;return IndexPart(false)}
  if(path==relsPath){relationships=true;return IndexPart(true)}
  if(!slides && path=="xl/sharedStrings.xml")return GridPart(shared,limits)
  val number=pageNumber(path)?:return null
  limit(pages.size<MAX_PAGES)
  valid(number !in pages)
  if(slides){
   val blocks=mutableListOf<DocBlock>()
   pages[number]=blocks
   return FlowPart(kind,blocks,limits)
  }
  val rows=mutableListOf<List<String>>()
  pages[number]=listOf(DocBlock.Table(rows))
  return GridPart(shared,limits,rows)
 }
 fun result():List<DocBlock>{
  shared.resolve(limits)
  val numbers=if(indexed && relationships)emptyList() else pages.keys.toList()
  for(i in 0 until (if(indexed)order.size else numbers.size)){
   val item=order.getOrNull(i)
   val number=if(relationships && item!=null)item.id?.let(links::get) else numbers.getOrNull(i)
   val blocks=pages.remove(number?:continue)?:continue
   if(blocks.isEmpty()||(!slides && !(blocks.single() as DocBlock.Table).rows.readable()))continue
   val title=if(slides)bi("Слайд ${i+1}","Slide ${i+1}") else item?.title?.takeIf{it.isNotBlank()}?:bi("Лист ${i+1}","Sheet ${i+1}")
   limits.text(title.length.toLong())
   limits.block()
   if(!slides)limits.block()
   output.add(DocBlock.Paragraph(title,true))
   output.addAll(blocks)
  }
  check(output.isNotEmpty()){bi("В документе нет текста или таблиц для просмотра. Сохраните копию и откройте её в офисном приложении.","No text or tables to preview. Save a copy and open it in an office app.")}
  return output
 }
}

internal fun readOfficeXml(extension:String,input:InputStream):List<DocBlock>{
 check(extension=="docx"||extension=="odt"||extension=="pptx"||extension=="xlsx"){bi("Формат документа не поддерживается.","Unsupported document format.")}
 val doc=OfficeDocument(extension)
 try{
  val reader=SAXParserFactory.newInstance().apply{isNamespaceAware=true}.newSAXParser().xmlReader
  reader.setFeature("http://xml.org/sax/features/external-general-entities",false)
  reader.setFeature("http://xml.org/sax/features/external-parameter-entities",false)
  ZipInputStream(input).use{zip->
   val source=PartInput(zip)
   val buffer=ByteArray(16384)
   val seen=mutableSetOf<String>()
   var count=0
   while(true){
    val entry=try{zip.nextEntry}catch(e:IllegalArgumentException){throw IllegalStateException(INVALID,e)}?:break
    limit(++count<=4096 && entry.name.length<=1024)
    val part=doc.part(entry.name)
    source.xml=part!=null
    if(part!=null){
     valid(seen.add(entry.name))
     reader.contentHandler=part
     reader.errorHandler=part
     reader.entityResolver=part
     reader.setProperty("http://xml.org/sax/properties/lexical-handler",part)
     reader.parse(InputSource(source))
    }
    // nextEntry/closeEntry would otherwise inflate skipped media outside our byte budget.
    while(source.read(buffer)>0)continue
   }
   valid(seen.isNotEmpty())
  }
 }catch(e:IOException){throw IllegalStateException(INVALID,e)}
 catch(e:SAXException){throw IllegalStateException(INVALID,e)}
 catch(e:ParserConfigurationException){throw IllegalStateException(bi("Не удалось запустить безопасное чтение XML.","Could not start the secure XML reader."),e)}
 return doc.result()
}
