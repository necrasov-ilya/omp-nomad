package dev.nksv.omp

import org.json.JSONException
import org.json.JSONObject
import java.net.URLDecoder

internal const val VisualInstructions="""OMP Pocket renders visuals inline. Choose the form that best explains this specific question. Use real data; label illustrative values. No file or tool is needed.
For a custom interactive visual, put one self-contained HTML fragment or document inside a Markdown fence labelled interactive. Use responsive CSS, touch-friendly controls and inline vanilla JavaScript. The user starts it locally; redraw in place as inputs change. No external resources, network, storage, navigation or native APIs.
For static content use Markdown, fenced svg with viewBox and currentColor, or fenced html with inline CSS. Static previews have no scripts. Write LaTeX as \(inline\) or \[display\] outside code. To open a project file, put [title](relative/path.ext) on its own line."""

internal sealed interface ReplyBlock {
 data class Prose(val text:String):ReplyBlock
 data class Fence(val language:String,val source:String,val closed:Boolean):ReplyBlock
 data class Table(val rows:List<List<String>>):ReplyBlock
 data class FileLink(val title:String,val path:String):ReplyBlock
}

private val projectLink=Regex("""!?\[([^\[\]]{1,160})]\((.{1,640})\)""")
private val cellBar=Regex("""(?<!\\)\|""")
private val separator=Regex(":?-{1,}:?")

// Only link to files inside the current /work mount. Physical links are checked at open time.
private fun link(line:String):ReplyBlock.FileLink?{
 val match=projectLink.matchEntire(line)?:return null
 val raw=match.groupValues[2].trim().removeSurrounding("<",">")
 val path=try{URLDecoder.decode(raw.replace("+","%2B"),"UTF-8")}catch(_:IllegalArgumentException){return null}
 val relative=path.removePrefix("/work/").removePrefix("./")
 if(relative.any{it.isISOControl()||it in "\\:?#"}||relative.split('/').any{it.isBlank()||it==".."||it=="."})return null
 return ReplyBlock.FileLink(match.groupValues[1],relative)
}

private fun cells(line:String):List<String>?{
 if('|' !in line||line.length>8192)return null
 val row=line.trim().removePrefix("|").removeSuffix("|").split(cellBar,limit=33)
 if(row.size !in 2..32)return null
 return row.map{it.trim().replace("\\|","|")}
}

// Recognize fences only at line boundaries; a literal ``` in generated source is not an ending.
internal fun replyBlocks(text:String):List<ReplyBlock>{
 if("```" !in text&&"~~~" !in text&&'|' !in text&&"](" !in text)return listOf(ReplyBlock.Prose(text))
 val result=mutableListOf<ReplyBlock>()
 val lines=text.lines()
 var start=0
 var i=0
 fun flush(){if(start<i){val part=lines.subList(start,i).joinToString("\n");if(part.isNotBlank())result.add(ReplyBlock.Prose(part))}}
 while(i<lines.size){
  val line=lines[i].trim()
  if(result.size>=128){i=lines.size;break}
  if(line.startsWith("```")||line.startsWith("~~~")){
   flush()
   val marker=line.takeWhile{it==line[0]}
   val language=line.drop(marker.length).trim().take(40)
   val from=++i
   while(i<lines.size){
    val tail=lines[i].trim()
    if(tail.startsWith(marker)&&tail.all{it==marker[0]})break
    i++
   }
   result.add(ReplyBlock.Fence(language,lines.subList(from,i).joinToString("\n"),i<lines.size))
   if(i<lines.size)i++
  }else if(line.endsWith(')')&&"](" in line){
   val file=link(line)
   if(file==null){i++;continue}
   flush();result.add(file);i++
  }else if('|' in line&&i+1<lines.size&&'-' in lines[i+1]){
   val head=cells(line)
   val rule=cells(lines[i+1])
   if(head==null||rule==null||head.size!=rule.size||!rule.all(separator::matches)){i++;continue}
   flush()
   val rows=mutableListOf(head)
   i+=2
   while(i<lines.size){
    val row=cells(lines[i])?:break
    if(row.size!=head.size)break
    rows.add(row);i++
   }
   result.add(ReplyBlock.Table(rows))
  }else{i++;continue}
  start=i
 }
 flush()
 return result
}

internal data class ChartData(val type:String,val title:String,val unit:String,val labels:List<String>,val values:List<Double>)

// Reject unknown shapes rather than inventing missing points or silently coercing text to zero.
internal fun readChart(source:String):ChartData?{
 if(source.length>16384||source.count{it=='['||it=='{'}>40)return null
 val json=try{JSONObject(source)}catch(_:JSONException){return null}
 val type=json.optString("type")
 if(type !in listOf("bar","line","donut"))return null
 val labels=json.optJSONArray("labels")?:return null
 val values=json.optJSONArray("values")?:return null
 val count=values.length()
 if(count!=labels.length()||count !in 1..48||type=="line"&&count<2||type=="donut"&&count>12)return null
 val names=List(count){(labels.opt(it) as? String)?.trim()?.takeIf{it.length in 1..100}?:return null}
 val numbers=List(count){(values.opt(it) as? Number)?.toDouble()?.takeIf{it.isFinite()&&kotlin.math.abs(it)<=1e15}?:return null}
 if(type=="donut"&&(numbers.any{it<0}||numbers.none{it>0}))return null
 return ChartData(type,json.optString("title").trim().take(160),json.optString("unit").trim().take(24),names,numbers)
}
