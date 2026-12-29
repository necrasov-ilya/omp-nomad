package dev.nksv.omp

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfficeXmlTest {
 private fun archive(vararg entries:Pair<String,String>,extra:(ZipOutputStream)->Unit={})=ByteArrayOutputStream().apply{
  ZipOutputStream(this).use{zip->
   for((path,xml) in entries){
    zip.putNextEntry(ZipEntry(path))
    zip.write(xml.trimIndent().toByteArray())
    zip.closeEntry()
   }
   extra(zip)
  }
 }.toByteArray().inputStream()

 private val rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
 private val packageRel="http://schemas.openxmlformats.org/package/2006/relationships"
 private val xls="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
 private val odt="""xmlns:o="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:t="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:g="urn:oasis:names:tc:opendocument:xmlns:table:1.0""""
 private fun word(body:String)="""<d:document xmlns:d="http://purl.oclc.org/ooxml/wordprocessingml/main"><d:body>$body</d:body></d:document>"""
 private fun sheet(body:String)="""<worksheet xmlns="$xls"><sheetData>$body</sheetData></worksheet>"""
 private fun slide(body:String)="""<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree>$body</p:spTree></p:cSld></p:sld>"""

 @Test fun strictWordKeepsRunsBreaksAndGridInBodyOrder(){
  val xml=word("""
   <d:p><d:pPr><d:pStyle d:val="Heading1"/></d:pPr><d:r><d:t>Сводка</d:t></d:r></d:p>
   <d:p><d:r><d:t xml:space="preserve">Чай </d:t></d:r><d:hyperlink><d:r><d:t>&amp; кофе</d:t><d:br/><d:t>Цена</d:t><d:tab/><d:t>42</d:t></d:r></d:hyperlink></d:p>
   <d:tbl>
    <d:tr><d:tc><d:tcPr><d:gridSpan d:val="2"/></d:tcPr><d:p><d:r><d:t>Склад</d:t></d:r></d:p></d:tc><d:tc><d:p/></d:tc></d:tr>
    <d:tr><d:tc><d:p/></d:tc><d:tc><d:p><d:r><d:t>А</d:t></d:r></d:p><d:p><d:r><d:t>Б</d:t></d:r></d:p></d:tc><d:tc><d:p/></d:tc></d:tr>
   </d:tbl>
   <d:p><d:del><d:r><d:delText>Старое</d:delText></d:r></d:del><d:r><d:t>Итого</d:t></d:r></d:p>
  """)
  assertEquals(listOf(
   DocBlock.Paragraph("Сводка",true),DocBlock.Paragraph("Чай & кофе\nЦена\t42"),
   DocBlock.Table(listOf(listOf("Склад","",""),listOf("","А\nБ",""))),DocBlock.Paragraph("Итого")
  ),readOfficeXml("docx",archive("word/header1.xml" to "not body", "word/document.xml" to xml)))
 }

 @Test fun openDocumentKeepsInlineWhitespaceListsAndRepeatedRows(){
  val xml="""
   <o:document-content $odt>
    <o:automatic-styles><t:p>Служебное</t:p></o:automatic-styles>
    <o:body><o:text>
     <t:h t:outline-level="1">Заявка</t:h>
     <t:list><t:list-item><t:p>Май<t:s t:c="2"/><t:span>2026</t:span><t:line-break/>Товар<t:tab/>А</t:p></t:list-item></t:list>
     <g:table><g:table-row g:number-rows-repeated="2"><g:table-cell g:number-columns-repeated="2"/><g:table-cell><t:p>Сыр</t:p></g:table-cell><g:covered-table-cell/></g:table-row></g:table>
     <t:p>Подпись</t:p>
    </o:text></o:body>
   </o:document-content>
  """
  val row=listOf("","","Сыр","")
  assertEquals(listOf(DocBlock.Paragraph("Заявка",true),DocBlock.Paragraph("Май  2026\nТовар\tА"),
   DocBlock.Table(listOf(row,row)),DocBlock.Paragraph("Подпись")),readOfficeXml("odt",archive("content.xml" to xml)))
 }

 @Test fun slideOrderComesFromQualifiedRelationshipsNotFilenamesOrZipOrder(){
  val deck=archive(
   "ppt/slides/slide2.xml" to slide("""<p:sp><p:txBody><a:p><a:r><a:t>Конец</a:t></a:r></a:p></p:txBody></p:sp>"""),
   "ppt/slides/slide3.xml" to slide("""<p:sp><p:txBody><a:p><a:r><a:t>Не включён</a:t></a:r></a:p></p:txBody></p:sp>"""),
   "ppt/presentation.xml" to """<presentation xmlns="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:link="$rel"><sldIdLst><sldId id="256" link:id="rId9"/><sldId id="257" link:id="rId1"/></sldIdLst></presentation>""",
   "ppt/slides/slide10.xml" to slide("""
    <p:sp><p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>План</a:t></a:r></a:p></p:txBody></p:sp>
    <p:graphicFrame><a:graphic><a:graphicData><a:tbl><a:tr><a:tc><a:txBody><a:p><a:r><a:t>Шаг</a:t></a:r><a:br/><a:r><a:t>1</a:t></a:r></a:p></a:txBody></a:tc><a:tc><a:txBody><a:p/></a:txBody></a:tc></a:tr></a:tbl></a:graphicData></a:graphic></p:graphicFrame>
   """),
   "ppt/_rels/presentation.xml.rels" to """<Relationships xmlns="$packageRel"><Relationship Id="rId1" Type="$rel/slide" Target="slides/slide2.xml"/><Relationship Id="rId9" Type="$rel/slide" Target="/ppt/slides/slide10.xml"/></Relationships>"""
  )
  assertEquals(listOf(DocBlock.Paragraph("Слайд 1",true),DocBlock.Paragraph("План",true),
   DocBlock.Table(listOf(listOf("Шаг\n1",""))),DocBlock.Paragraph("Слайд 2",true),DocBlock.Paragraph("Конец")),readOfficeXml("pptx",deck))
 }

 @Test fun workbookResolvesLateRichStringsAndKeepsSparseCoordinates(){
  val book=archive(
   "xl/worksheets/sheet1.xml" to sheet("""<row><c t="b"><v>1</v></c><c><f>3+4</f><v>7</v></c><c><f>SUM(A1:B1)</f></c></row>"""),
   "xl/worksheets/sheet7.xml" to sheet("""
    <row r="1"><c r="B1" t="s"><v>1</v></c><c r="D1" t="inlineStr"><is><r><t>В</t></r><r><t>ес</t></r></is></c><c r="E1"/></row>
    <row r="3"><c r="A3" t="s"><v>0</v></c><c r="C3"><v>4.5</v></c></row>
   """),
   "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="$packageRel"><Relationship Type="$rel/worksheet" Id="rId3" Target="worksheets/sheet1.xml"/><Relationship Type="$rel/worksheet" Id="rId5" Target="/xl/worksheets/sheet7.xml"/></Relationships>""",
   "xl/workbook.xml" to """<x:workbook xmlns:x="$xls" xmlns:q="$rel"><x:sheets><x:sheet name="План" sheetId="2" q:id="rId5"/><x:sheet name="Суммы" sheetId="1" q:id="rId3"/></x:sheets></x:workbook>""",
   "xl/sharedStrings.xml" to """<m:sst xmlns:m="$xls"><m:si><m:t>Итог</m:t></m:si><m:si><m:r><m:t xml:space="preserve">Набор </m:t></m:r><m:r><m:t>№1</m:t></m:r><m:rPh sb="0" eb="1"><m:t>hide</m:t></m:rPh></m:si></m:sst>"""
  )
  assertEquals(listOf(DocBlock.Paragraph("План",true),DocBlock.Table(listOf(
   listOf("","Набор №1","","Вес",""),emptyList(),listOf("Итог","","4.5")
  )),DocBlock.Paragraph("Суммы",true),DocBlock.Table(listOf(listOf("TRUE","7","=SUM(A1:B1)")))),readOfficeXml("xlsx",book))
 }

 @Test fun numericFallbackOrdersSheet2BeforeSheet10AndDecodesAA(){
  val book=archive("xl/worksheets/sheet10.xml" to sheet("<row><c><v>10</v></c></row>"),
   "xl/worksheets/sheet2.xml" to sheet("""<row><c r="AA1"><v>2</v></c></row>"""))
  assertEquals(listOf(DocBlock.Paragraph("Лист 1",true),DocBlock.Table(listOf(List(26){""}+"2")),
   DocBlock.Paragraph("Лист 2",true),DocBlock.Table(listOf(listOf("10")))),readOfficeXml("xlsx",book))
 }

 @Test fun rejectsMalformedEncryptedAndUnreadableInputs(){
  fun reject(kind:String,path:String,xml:String)=assertThrows(IllegalStateException::class.java){readOfficeXml(kind,archive(path to xml))}
  reject("docx","word/document.xml",word("<d:p><d:r></d:p>"))
  reject("odt","content.xml","<not-a-document/>")
  reject("docx","word/document.xml",word("<d:tbl><d:tr><d:tc/></d:tr><d:tc><d:p><d:r><d:t>Extra</d:t></d:r></d:p></d:tc></d:tbl>"))
  reject("xlsx","xl/worksheets/sheet1.xml",sheet("""<row><c t="s"><v>10</v></c></row>"""))
  reject("xlsx","xl/worksheets/sheet1.xml",sheet("""<row><c r="B1"><v>4</v></c><c r="A1"><v>2</v></c></row>"""))
  reject("pptx","ppt/slides/slide1.xml",slide("<p:pic/>"))
  reject("xlsx","xl/worksheets/sheet1.xml",sheet("<row><c/></row>"))
  reject("docx","word/document.xml",word("<d:p/>"))
  reject("docm","word/document.xml",word("<d:p><d:r><d:t>Text</d:t></d:r></d:p>"))
  val ole=byteArrayOf(0xd0.toByte(),0xcf.toByte(),0x11,0xe0.toByte(),0xa1.toByte(),0xb1.toByte(),0x1a,0xe1.toByte())
  val error=assertThrows(IllegalStateException::class.java){readOfficeXml("docx",ole.inputStream())}
  assertTrue(error.message.orEmpty().contains("парол"))
 }

 @Test fun rejectsDoctypeEvenWithoutEntityUse(){
  for(dtd in listOf("<!DOCTYPE d:document>","<!DOCTYPE d:document [<!ENTITY hi 'hello'>]>",
   "<!DOCTYPE d:document [<!ENTITY xxe SYSTEM 'file:///not-a-document'>]>")){
   val xml=dtd+word("<d:p><d:r><d:t>Text</d:t></d:r></d:p>")
   val error=assertThrows(IllegalStateException::class.java){readOfficeXml("docx",archive("word/document.xml" to xml))}
   assertTrue(error.message.orEmpty().contains("DTD"))
  }
 }

 @Test fun boundsDepthCoordinatesAndOutputAmplification(){
  val deep=word("<d:p>"+"<d:r>".repeat(150)+"<d:t>text</d:t>"+"</d:r>".repeat(150)+"</d:p>")
  assertThrows(IllegalStateException::class.java){readOfficeXml("docx",archive("word/document.xml" to deep))}
  val huge=sheet("""<row><c r="XFD1"><v>42</v></c></row>""")
  assertThrows(IllegalStateException::class.java){readOfficeXml("xlsx",archive("xl/worksheets/sheet1.xml" to huge))}
  val repeated="""<o:document-content $odt><o:body><o:text><g:table><g:table-row g:number-rows-repeated="5000"><g:table-cell><t:p>А<t:s t:c="5000"/></t:p></g:table-cell></g:table-row></g:table></o:text></o:body></o:document-content>"""
  assertThrows(IllegalStateException::class.java){readOfficeXml("odt",archive("content.xml" to repeated))}
  val references=sheet("<row>"+"""<c t="s"><v>0</v></c>""".repeat(100)+"</row>")
  val text="<sst><si><t>"+"x".repeat(30000)+"</t></si></sst>"
  assertThrows(IllegalStateException::class.java){readOfficeXml("xlsx",archive("xl/sharedStrings.xml" to text,"xl/worksheets/sheet1.xml" to references))}
 }

 @Test fun countsSkippedZipMediaAgainstExpansionLimit(){
  val doc=archive("word/document.xml" to word("<d:p><d:r><d:t>Text</d:t></d:r></d:p>")){zip->
   zip.setLevel(Deflater.BEST_SPEED)
   zip.putNextEntry(ZipEntry("word/media/image1.png"))
   val chunk=ByteArray(65536)
   repeat(1025){zip.write(chunk)}
   zip.closeEntry()
  }
  val error=assertThrows(IllegalStateException::class.java){readOfficeXml("docx",doc)}
  assertTrue(error.message.orEmpty().contains("большой"))
 }
}
