package dev.nksv.omp

import org.json.JSONException
import org.json.JSONObject
import java.net.URLDecoder

internal const val VisualInstructions="""OMP Bivak renders a complete visual fence offline inside the reply as soon as its closing fence arrives. The reader can interact immediately or expand it. When a visual makes the answer clearer, state a short takeaway in the user's language and follow it with one complete Markdown fence. Use real data or label examples. For code samples use text or code instead of interactive, html or svg. Pick the simplest format:
- chart for comparisons (bar), a trend (line, 2+ points) or parts of a whole (donut, <=12 nonnegative items). Supply JSON with matching labels and numeric values, up to 48 points. Example:
```chart
{"type":"bar","title":"Time by task","unit":"min","labels":["A","B"],"values":[5,8]}
```
For switchable scenarios replace values with "series":[{"name":"Before","values":[5,8]},{"name":"After","values":[3,6]}] (2–4 series, same labels and unit).
- svg with viewBox and currentColor for diagrams. Use plain Markdown for tables.
- interactive for a simulation, calculator or custom plot. Use self-contained HTML, inline CSS and vanilla JavaScript with a short <title> (shown by Bivak). Put the result first, then labelled controls with units. Show real output on load and update it on input. Prefer native range inputs. For custom sliders and switches support taps and drag with Pointer Events, pointer capture and the slider or switch role. For example, show a pendulum, period and length slider linked by one render() function. Fit a 280px column through landscape: fluid widths, SVG viewBox or responsive canvas, natural document height (no vh), 44px touch targets. Use CSS var(--bg), var(--fg), var(--accent) supplied by Bivak. No external resources, imports, network, storage, navigation or native APIs.
Write LaTeX as \(inline\) or \[display\] outside code. To open a project file, put [title](relative/path.ext) on its own line."""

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

// An HTML example in a project README is a document, never a request to execute it.
internal enum class FigureKind{
 Interactive,Html,Svg;
 val title get()=when(this){Interactive->bi("Интерактив","Interactive");Html->bi("Страница HTML","HTML page");Svg->bi("Схема SVG","SVG diagram")}
}
internal fun ReplyBlock.Fence.figureKind(inChat:Boolean):FigureKind?=if(!inChat)null else when(language.lowercase()){
 "interactive"->FigureKind.Interactive
 "html"->FigureKind.Html
 "svg"->FigureKind.Svg
 else->null
}

internal data class ChartSeries(val name:String,val points:List<Double>)
internal data class ChartData(val type:String,val title:String,val unit:String,val labels:List<String>,val series:List<ChartSeries>,val index:Int=0){
 val values get()=series[index].points
}

// Reject unknown shapes rather than inventing missing points or silently coercing text to zero.
internal fun readChart(source:String):ChartData?{
 if(source.length>16384||source.count{it=='['||it=='{'}>40)return null
 val json=try{JSONObject(source)}catch(_:JSONException){return null}
 val type=json.optString("type")
 if(type !in listOf("bar","line","donut"))return null
 val labels=json.optJSONArray("labels")?:return null
 val count=labels.length()
 if(count !in 1..48||type=="line"&&count<2||type=="donut"&&count>12)return null
 val names=List(count){(labels.opt(it) as? String)?.trim()?.takeIf{it.length in 1..100}?:return null}
 fun points(data:JSONObject):List<Double>?{
  val values=data.optJSONArray("values")?.takeIf{it.length()==count}?:return null
  val numbers=List(count){(values.opt(it) as? Number)?.toDouble()?.takeIf{it.isFinite()&&kotlin.math.abs(it)<=1e15}?:return null}
  if(type=="donut"&&(numbers.any{it<0}||numbers.none{it>0}))return null
  return numbers
 }
 val series=if(json.has("series")){
  if(json.has("values"))return null
  val sets=json.optJSONArray("series")?.takeIf{it.length() in 2..4}?:return null
  List(sets.length()){
   val data=sets.optJSONObject(it)?:return null
   val name=(data.opt("name") as? String)?.trim()?.takeIf{it.length in 1..40}?:return null
   ChartSeries(name,points(data)?:return null)
  }.also{if(it.distinctBy{set->set.name}.size!=it.size)return null}
 }else listOf(ChartSeries("",points(json)?:return null))
 return ChartData(type,json.optString("title").trim().take(160),json.optString("unit").trim().take(24),names,series)
}
