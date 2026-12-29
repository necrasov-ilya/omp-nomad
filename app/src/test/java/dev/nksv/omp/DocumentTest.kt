package dev.nksv.omp

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class DocumentTest {
 @get:Rule val folder=TemporaryFolder()

 @Test fun closedVisualsStayBetweenTextAndAProjectFile(){
  val content="""Готово

```chart
{"type":"line","title":"Время","labels":["Пн","Вт"],"values":[3,7]}
```

[Данные](/work/план%20этапа.xlsx)

| Имя | Цена |
| :--- | ---: |
| А\|Б | 42 |

Итог"""
  val streamed=replyBlocks(content.substringBefore("\n```\n")).last() as ReplyBlock.Fence
  assertFalse(streamed.closed)
  val parts=replyBlocks(Line.read(Line("agent",content).asJson()).body)
  val fence=parts[1] as ReplyBlock.Fence
  assertTrue(fence.closed)
  assertEquals(listOf(3.0,7.0),readChart(fence.source)!!.values)
  assertEquals(ReplyBlock.FileLink("Данные","план этапа.xlsx"),parts[2])
  assertEquals(listOf("А|Б","42"),(parts[3] as ReplyBlock.Table).rows.last())
  assertEquals("Итог",(parts[4] as ReplyBlock.Prose).text.trim())
  val nested=replyBlocks("````html\n<p>```</p>\n```\n````").single() as ReplyBlock.Fence
  assertEquals("<p>```</p>\n```",nested.source)
 }

 @Test fun chartDoesNotInventValues(){
  fun chart(type:String,data:String)=readChart("""{"type":"$type","labels":["А","Б"],"values":[$data]}""")
  assertEquals(listOf(-5.0,0.0),chart("bar","-5,0")!!.values)
  assertEquals(listOf(1.0,1.0),chart("line","1,1")!!.values)
  assertEquals(listOf(0.0,4.0),chart("donut","0,4")!!.values)
  for(v in listOf("-1,4","0,0","1","1,null","1,\"2\"","1,1e500"))assertNull(chart("donut",v))
  assertNull(readChart("{\"type\":\"line\""))
 }

 @Test fun staticPagesKeepStylesButHaveNoDynamicOrRemoteEntryPoints(){
  val markup="""<!doctype html><meta http-equiv=refresh content='0;url=https://invalid.example'><base href='file:///'><style>body{color:teal}</style>
   <body onload='start()'><script>start()</script><iframe srcdoc='<i>doc</i>'></iframe><form action='/file'><button>Кнопка</button></form>
   <h1>План</h1><a href='intent://bad'>Ссылка</a><img src='content://provider/a' srcset='http://invalid.example/x'><img src='data:image/png;base64,AA==' onerror='bad()'>"""
  val doc=Jsoup.parse(checkNotNull(staticMarkup(markup,false,"#000000","#123456")))
  assertEquals("План",doc.selectFirst("h1")!!.text())
  assertTrue(doc.select("style").last()!!.data().contains("teal"))
  assertTrue(doc.select("script,iframe,meta[http-equiv=refresh],base,form,[href],[srcset],[onload],[onerror]").isEmpty())
  assertTrue(doc.head().child(0).attr("content").contains("default-src 'none'"))
  assertEquals("data:image/png;base64,AA==",doc.select("[src]").single().attr("src"))
  val svg=Jsoup.parse(checkNotNull(staticMarkup("""<svg width="240" height="80"><use href="#shape"/><use href="file:///private"/><text>Склад</text></svg>""",true,"#111","#abc")))
  assertEquals("#shape",svg.select("use[href]").single().attr("href"))
  assertEquals("0 0 240.0 80.0",svg.selectFirst("svg")!!.attr("viewBox"))
  assertNull(staticMarkup("<script>1</script>",true,"#111","#abc"))
 }

 @Test fun citationsPreserveOnlyTheLabelAndKeepBalancedParenthesesInTheTarget(){
  val first="https://h2o.media.mit.edu/about.html"
  val second="https://www.media.mit.edu/events/human-(2026)/"
  val raw="См. ([h2.0, MIT Media Lab]($first); [Hugh Herr, MIT Media Lab]($second))."
  fun formatted(value:String)=messageText(value,androidx.compose.ui.graphics.Color.Blue,androidx.compose.ui.graphics.Color.White,true){}
  val text=formatted(raw)
  assertEquals("См. (h2.0, MIT Media Lab; Hugh Herr, MIT Media Lab).",text.text)
  fun targets(s:androidx.compose.ui.text.AnnotatedString)=s.getLinkAnnotations(0,s.length).map{(it.item as androidx.compose.ui.text.LinkAnnotation.Url).url}
  assertEquals(listOf(first,second),targets(text))
  val bare=formatted("**Источник** ($second), `$first`.")
  assertEquals("Источник (media.mit.edu), $first.",bare.text)
  assertEquals(listOf(second),targets(bare))
  assertTrue(targets(formatted("[a](javascript:void(0)) [b](file:///tmp/b) https://abc@other.example")).isEmpty())
 }

 @Test fun separatorsAndQuotedLinesBelongToTheirCells(){
  assertEquals(listOf(listOf("Город","Комментарий",""),listOf("Омск","а, \"б\"\nв","5")),
   readDelimited("Город;Комментарий;\r\nОмск;\"а, \"\"б\"\"\nв\";5\n",false))
  assertEquals(listOf(listOf("А","Б","")),readDelimited("А\tБ\t",true))
  assertThrows(IllegalStateException::class.java){readDelimited("1,\"два",false)}
  assertThrows(IllegalStateException::class.java){readDelimited(",".repeat(128),false)}
 }

 @Test fun linksCannotEscapeTheWorkspaceEvenWhenEncodedOrSymlinked(){
  for(path in listOf("../../a.pdf","/work/../data","%2e%2e%2fother.pdf","file:///etc/hosts","https://example.org/a","%00","/tmp/a","a%2Fb/../../c")){
   assertTrue(replyBlocks("[Документ]($path)").single() is ReplyBlock.Prose)
  }
  val root=folder.newFolder()
  val outside=folder.newFile().apply{writeText("private")}
  val f=File(root,"план.MD").apply{writeText("\uFEFF# Текст")}
  assertEquals(ProjectDocument.Source("# Текст","markdown"),readDocument(root,f))
  val link=Files.createSymbolicLink(File(root,"черновик.pdf").toPath(),outside.toPath())
  assertThrows(IllegalStateException::class.java){readDocument(root,link.toFile())}
  assertThrows(IllegalStateException::class.java){readDocument(root,outside)}
  val binary=File(root,"unknown").apply{writeBytes(byteArrayOf(2,0,1))}
  assertThrows(IllegalStateException::class.java){readDocument(root,binary)}
 }
}
