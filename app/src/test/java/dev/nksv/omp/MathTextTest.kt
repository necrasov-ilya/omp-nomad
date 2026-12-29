package dev.nksv.omp

import androidx.compose.ui.graphics.Color
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class MathTextTest {
 private fun page(parts:MathParts,tap:(MessageLink)->Unit={}):MathPage{
  val text=messageText(parts.masked,Color.Blue,Color.White,true,tap)
  return checkNotNull(mathPage(parts,text,Color.Black,Color.Blue,Color.White,Lettering.SYSTEM,16f))
 }

 @Test fun inlineAndDisplayMathStayInReadingOrder(){
  val x="\$x^2\$"
  val fraction="""\(\frac{a}{b}\)"""
  val sum="\$\$\n\\sum_{k=1}^n k\n\$\$"
  val matrix="""\[
   \begin{pmatrix}1&2\\3&4\end{pmatrix}
  \]"""
  val parts=checkNotNull(mathParts("Для $x и $fraction:\n$sum\n$matrix\nГотово."))
  assertEquals(listOf(x,fraction,sum,matrix),parts.formulas.map{it.raw})
  val doc=Jsoup.parse(page(parts).html)
  assertEquals(listOf(x,fraction),doc.select(".formula:not(.display)").eachText())
  assertEquals(listOf(sum,matrix),doc.select(".formula.display").map{it.wholeText()})
  assertEquals("Для $x и $fraction:",doc.body().wholeText().substringBefore('\n'))
  assertTrue(doc.body().wholeText().endsWith("Готово."))
 }

 @Test fun codeEscapesPricesAndUnfinishedDelimitersStayLiteral(){
  val x="\$x\$"
  for(literal in listOf("Цена \$5 и \$10", "\$1.25–\$9.50", "\\\$x\\\$", """\\(x\\)""", "`$x`", "``a ` $x``",
     "~~~latex\n$x\n~~~", "https://example.org/api/$x", "\$x", "\$\$\nx", """\(x""", """\[x""", "\$ x \$")){
   assertNull(literal,mathParts(literal))
  }
  val mixed="Было \$4, теперь \$9. В коде `$x`, а здесь $x и ещё \\[y"
  val parts=checkNotNull(mathParts(mixed))
  assertEquals(x,parts.formulas.single().raw)
  assertEquals(mixed.replace("здесь $x","здесь $mathSlot"),parts.masked)
 }

 @Test fun fencedEquationsAcceptBareAndAlreadyDelimitedTeX(){
  val tex="""\begin{aligned}a&=b+c\\d&=e\end{aligned}"""
  for(source in listOf(tex,"\$$tex\$","\$\$$tex\$\$","\\($tex\\)","\\[$tex\\]")){
   val equation=checkNotNull(fencedMath(source)).formulas.single()
   assertTrue(equation.display)
   assertEquals(tex,equation.raw.drop(equation.edge).dropLast(equation.edge))
  }
  assertNull(fencedMath(" \n "))
 }

 @Test fun linkedProseRetainsItsNativeConfirmationTarget(){
  val target="https://example.org/notes?a=1&b=2"
  val source="# **Теорема**\n- [Доказательство]($target): `код` и \$x\$"
  var selected:MessageLink?=null
  val result=page(checkNotNull(mathParts(source))){selected=it}
  val doc=Jsoup.parse(result.html)
  assertEquals("Теорема",doc.selectFirst(".heading strong")!!.text())
  assertEquals("код",doc.selectFirst("code")!!.text())
  assertEquals("Доказательство",doc.selectFirst("a")!!.text())
  assertFalse(result.html.contains("example.org"))
  val link=result.links.single()
  link.linkInteractionListener!!.onClick(link)
  assertEquals(target,selected?.address)
 }

 @Test fun untrustedMarkupIsOnlyTextAndCannotSupplyResources(){
  val attack="""</span><img src="file:///data/app"><script>bad()</script>&"""
  val raw="\\(\\text{$attack}\\)"
  val doc=Jsoup.parse(page(checkNotNull(mathParts("$attack $raw"))).html)
  assertEquals(raw,doc.selectFirst(".formula")!!.wholeText())
  assertEquals("$attack $raw",doc.body().wholeText())
  assertTrue(doc.select("img,iframe,script:not([src]),[onclick]").isEmpty())
  assertTrue(doc.selectFirst("meta[http-equiv]")!!.attr("content").contains("script-src 'self';"))
  val origin="https://math.omp.invalid/"
  for(resource in doc.select("[src],link[href]")){
   val path=resource.attr(if(resource.hasAttr("src"))"src" else "href")
   assertNotNull(mathAsset(origin+path))
  }
  assertNotNull(mathAsset(origin+"fonts/KaTeX_Main-Regular.woff2"))
  for(url in listOf("file:///android_asset/catalog.json","content://app/katex.min.js","https://evil.invalid/render.js",
     origin+"../catalog.json",origin+"fonts/../../a.woff2",origin+"render.js?u=https://example.org")){
   assertNull(url,mathAsset(url))
  }
 }

 @Test fun unsupportedCommandsRemainReadableBesideValidMathAndLargeInputsFallBack(){
  val bad="\$\\href{https://example.org}{текст}\$"
  val recursive="""\[\gdef\loop{\loop}\loop\]"""
  val parts=checkNotNull(mathParts("$bad и $recursive, но \$a+b\$"))
  val doc=Jsoup.parse(page(parts).html)
  assertEquals(listOf(bad,recursive),doc.select(".formula:not([data-edge])").eachText())
  assertEquals("\$a+b\$",doc.select(".formula[data-edge]").single().text())
  assertNull(mathParts("\$"+"a".repeat(5000)+"\$"))
  assertNull(fencedMath("x".repeat(5000)))
  assertNull(mathParts("\$x\$ ".repeat(1000)))
  assertNull(mathParts("$mathSlot \$x\$"))
 }
}
