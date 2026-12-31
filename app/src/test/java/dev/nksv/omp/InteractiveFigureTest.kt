package dev.nksv.omp

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.*
import org.junit.Test

class InteractiveFigureTest {
 private fun page(source:String,active:Boolean=true)=figurePage(source,active,0xfefefe,0x151721,0x0accee,true)
 private fun host(source:String,active:Boolean=true)=Jsoup.parse((page(source,active) as FigurePage.Document).html)
 private fun child(doc:Document)=Jsoup.parse(doc.select("iframe").single().attr("srcdoc"))
 private fun policy(doc:Document)=doc.select("meta[http-equiv=Content-Security-Policy]").single().attr("content").split("; ").toSet()

 @Test fun onlyChatMarkupOffersExecution(){
  for(kind in FigureKind.entries){
   val fence=replyBlocks("```${kind.name.uppercase()}\n<p>Test</p>\n```").single() as ReplyBlock.Fence
   assertEquals(kind,fence.figureKind(inChat=true))
   assertNull(fence.figureKind(inChat=false))
  }
  assertNull(ReplyBlock.Fence("js","test()",true).figureKind(inChat=true))
  assertEquals("A & B",figureTitle("<title>A &amp; B</title><h1>Title</h1>",FigureKind.Html))
  assertEquals("Карта",figureTitle("<h1>Ка\u202eрта</h1>",FigureKind.Interactive))
  assertEquals("Схема SVG",figureTitle("<svg/>",FigureKind.Svg))
 }

 @Test fun fullScreenSvgRetainsItsAspectRatioAndEvents(){
  val markup="""<svg width="640px" height="360" onload="start()"><title>Орбита</title><circle cx="45" cy="50" r="20"/></svg>"""
  val result=figurePage(markup,true,0,1,2,false,svg=true) as FigurePage.Document
  assertEquals(640f/360f,result.aspect)
  val svg=child(Jsoup.parse(result.html)).select("svg").single()
  assertEquals("0 0 640.0 360.0",svg.attr("viewBox"))
  assertEquals("start()",svg.attr("onload"))
  assertEquals("Орбита",figureTitle(markup,FigureKind.Svg))
  assertTrue(figurePage("<p>Test</p>",true,0,1,2,false,svg=true) is FigurePage.Invalid)
 }

 @Test fun modelInstructionsAndSwitchableScenariosMatchTheRenderer(){
  val example=replyBlocks(VisualInstructions).filterIsInstance<ReplyBlock.Fence>().single()
  assertTrue(example.closed&&example.language=="chart")
  assertEquals(listOf(5.0,8.0),readChart(example.source)!!.values)
  val data="""{"type":"line","labels":["A","B"],"series":[{"name":"До","values":[5,8]},{"name":"После","values":[3,6]}]}"""
  val chart=readChart(data)!!
  assertEquals(listOf("До","После"),chart.series.map{it.name})
  assertEquals(listOf(3.0,6.0),chart.copy(index=1).values)
  assertNull(readChart(data.replace("3,6","3")))
  assertNull(readChart(data.replace("3,6","3,\"6\"")))
  assertNull(readChart(data.replace("После","До")))
  assertNull(readChart(data.replace("После","  ")))
  assertNull(readChart(data.replace("line","donut").replace("3,6","0,0")))
  assertNull(readChart(data.replaceFirst("{","{\"values\":[1,2],")))
 }

 @Test fun htmlCannotCloseTheFrameOrInjectAttributesIntoItsHost(){
  val code="""const label = '" onload="bad()"></iframe><img src=x>&quot; &#34; & < >';"""
  val doc=host("""<!doctype html><button onclick="this.textContent=label">Ещё</button><script>$code</script>""")
  val iframe=doc.select("iframe").single()
  assertEquals("allow-scripts",iframe.attr("sandbox"))
  assertTrue(doc.select("[onload],script,img,button,[src]").isEmpty())
  assertTrue(iframe.attr("allow").contains("clipboard-read 'none'"))
  val widget=child(doc)
  assertEquals(code,widget.select("script").single().data())
  assertEquals("this.textContent=label",widget.select("button").single().attr("onclick"))
  for(d in listOf(doc,widget)){
   assertTrue(policy(d).containsAll(listOf("default-src 'none'","script-src 'unsafe-inline'","worker-src 'none'","connect-src 'none'","object-src 'none'","base-uri 'none'","form-action 'none'")))
  }
  assertTrue(policy(widget).contains("frame-src 'none'"))
 }

 @Test fun previewIsInertButLaunchRetainsLocalControlsAndStyles(){
  val source="""<meta http-equiv='Content-Security-Policy' content="default-src *">
   <style>output{color:var(--accent)}</style><body onload='start()'>
   <input type=range value=7 oninput='n.value=this.value'><output id=n>7</output>
   <button onclick='start()'>Сброс</button><script>function start(){n.value=7}</script></body>"""
  val preview=host(source,false)
  val iframe=preview.select("iframe").single()
  assertTrue(iframe.hasAttr("sandbox"))
  assertEquals("",iframe.attr("sandbox"))
  val still=child(preview)
  assertTrue(policy(still).contains("script-src 'none'"))
  assertTrue(still.select("script,[onload],[oninput],[onclick]").isEmpty())
  assertEquals(2,still.select("[disabled]").size)
  assertEquals("7",still.select("output").single().text())
  assertTrue(still.select("style").first()!!.data().contains("--bg:#151721"))
  val live=child(host(source))
  assertTrue(live.select("[disabled]").isEmpty())
  assertEquals("n.value=this.value",live.select("input").single().attr("oninput"))
  assertEquals("output{color:var(--accent)}",live.select("style").last()!!.data())
  assertEquals("start()",live.body().attr("onload"))
 }

 @Test fun removesNavigationFormTargetsAndUploadsButKeepsInlineGraphics(){
  val html="""<meta http-equiv=refresh content='0;url=https://invalid.example'><base href='file:///'>
   <iframe srcdoc='<script>bad()</script>'></iframe><form action='/secret'><input type=file>
   <button formaction='intent://bad' autofocus>Подсчёт</button></form>
   <a href='javascript:bad()' target=_blank ping='/hit' download>Выход</a>
   <img src='content://provider/a' srcset='http://invalid.example/a'><img src='data:image/png;base64,AA=='>
   <svg><use href='#arc'></use><use href='file:///secret'></use></svg>"""
  val widget=child(host(html))
  assertTrue(widget.select("meta[http-equiv=refresh],iframe,base,form,input,[action],[formaction],[autofocus],[ping],[target],[download],[srcset],a[href]").isEmpty())
  assertEquals("Подсчёт",widget.select("button").single().text())
  assertEquals("#arc",widget.select("use[href]").single().attr("href"))
  assertEquals("data:image/png;base64,AA==",widget.select("[src]").single().attr("src"))
 }

 @Test fun canvasOnlyWaitsForActivationInsteadOfDisplayingAnEmptyPage(){
  val snippet="""<canvas id=c></canvas><script>c.getContext('2d').fillRect(0,0,20,20)</script>"""
  assertEquals(FigurePage.DrawOnStart,page(snippet,false))
  assertEquals("c",child(host(snippet)).select("canvas").single().id())
 }

 @Test fun rejectsUnsupportedAndExcessiveInputWithoutExecutingATruncatedDocument(){
  for(input in listOf(" ","document.write('text')","<button>\u0000</button>","<script src='app.js'></script>","<link rel='stylesheet' href='a.css'><button>Тест</button>","<br>".repeat(8193))){
   assertTrue(page(input) is FigurePage.Invalid)
   assertTrue(page(input,false) is FigurePage.Invalid)
  }
  val exact="<p>"+"я".repeat(figureSourceLimit-7)+"</p>"
  assertTrue(page(exact) is FigurePage.Document)
  assertTrue(page(exact+"!") is FigurePage.Invalid)
 }

 @Test fun frameMeasurementsStayBounded(){
  for(text in listOf(null,"","640","pocket-height-NaN","pocket-height-0","pocket-height--44","pocket-height-640px","pocket-height-999999999999")){
   assertNull(figureHeight(text))
  }
  assertEquals(88,figureHeight("pocket-height-5"))
  assertEquals(420,figureHeight("pocket-height-420"))
  assertEquals(960,figureHeight("pocket-height-50000"))
 }

 @Test fun svgUsesViewBoxForInlineHeight(){
  fun ratio(box:String)=(figurePage("<svg viewBox='$box'></svg>",true,0,1,2,false,true) as FigurePage.Document).aspect
  assertEquals(2f,ratio("-5 -5 200 100"))
  assertEquals(0.5f,ratio("0,0,100,200"))
  assertNull(ratio("0 0 100 0"))
  assertNull(ratio("0 0 100 NaN"))
  assertNull(ratio("0 0 Infinity 40"))
 }
}
