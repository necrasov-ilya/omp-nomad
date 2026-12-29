package dev.nksv.omp

// Mask complete expressions before Markdown can consume TeX markup, URLs, or line breaks.
internal const val mathSlot='\uFFFC'
private const val maxFormula=4096
private const val maxFormulas=64
private const val maxMath=12*1024
private const val maxProse=32*1024
private val restricted=Regex("""\\(?:[egx]?def|let|futurelet|global|expandafter|(?:new|renew|provide)command|href|url|includegraphics|html(?:Id|Class|Data|Style))(?![a-zA-Z])""")

internal data class Formula(val raw:String,val edge:Int,val display:Boolean){
 // Reject user macro definitions before expansion, and show the whole source of untrusted commands.
 val renderable get()=!restricted.containsMatchIn(raw)
}
internal data class MathParts(val masked:String,val formulas:List<Formula>)

private enum class Delimiter(val edge:Int,val display:Boolean){
 DOLLAR(1,false),DOUBLE(2,true),ROUND(2,false),SQUARE(2,true)
}

private fun codeEnd(text:String,start:Int):Int{
 val marker=text[start]
 var pos=start+1
 while(text.getOrNull(pos)==marker)pos++
 val width=pos-start
 while(pos<text.length){
  val at=text.indexOf(marker,pos)
  if(at<0)break
  pos=at+1
  while(text.getOrNull(pos)==marker)pos++
  if(pos-at==width)return pos
 }
 return text.length
}

internal fun mathParts(source:String):MathParts?{
 if(source.length>maxProse||('$' !in source&&"\\(" !in source&&"\\[" !in source)||mathSlot in source)return null
 val formulas=mutableListOf<Formula>()
 val masked=StringBuilder()
 var copied=0
 var total=0
 var open:Delimiter?=null
 var start=0
 var i=0
 while(i<source.length){
  val c=source[i]
  if(c=='`'||c=='~'&&source.startsWith("~~~",i)){
   open=null
   i=codeEnd(source,i)
   continue
  }
  if((open==null||open==Delimiter.DOLLAR)&&(c=='h'||c=='H')&&
     (source.startsWith("https://",i,true)||source.startsWith("http://",i,true))){
   while(i<source.length&&!source[i].isWhitespace()&&source[i] !in "<>\"`«»“”{}")i++
   continue
  }
  val next=source.getOrNull(i+1)
  val closing=when(c){
   '\\'->when{
    next==')'&&open==Delimiter.ROUND->Delimiter.ROUND
    next==']'&&open==Delimiter.SQUARE->Delimiter.SQUARE
    else->{
     if((open==null||open==Delimiter.DOLLAR)&&(next=='('||next=='[')){
      open=if(next=='(')Delimiter.ROUND else Delimiter.SQUARE
      start=i
     }
     i+=2 // Also skips escaped dollars, backslashes and backticks.
     continue
    }
   }
   '$'->{
    if(open==Delimiter.ROUND||open==Delimiter.SQUARE){i++;continue}
    var end=i+1
    while(source.getOrNull(end)=='$')end++
    val width=end-i
    if(width>2){open=null;i=end;continue}
    val kind=if(width==2)Delimiter.DOUBLE else Delimiter.DOLLAR
    if(open==Delimiter.DOUBLE&&kind==Delimiter.DOLLAR){i++;continue}
    // A single dollar must hug the math. A following amount is not a closing marker ($5–$10).
    val closes=open==kind&&(kind==Delimiter.DOUBLE||
      !source[i-1].isWhitespace()&&next?.isLetterOrDigit()!=true)
    if(!closes){
     open=kind.takeIf{width==2||next?.isWhitespace()==false}
     start=i
     i=end
     continue
    }
    kind
   }
   else->{i++;continue}
  }
  val end=i+closing.edge
  open=null
  if(end-start>maxFormula+2*closing.edge)return null
  if((start+closing.edge until i).any{!source[it].isWhitespace()}){
   total+=end-start
   if(formulas.size>=maxFormulas||total>maxMath)return null
   masked.append(source,copied,start).append(mathSlot)
   formulas.add(Formula(source.substring(start,end),closing.edge,closing.display))
   copied=end
  }
  i=end
 }
 if(formulas.isEmpty())return null
 return MathParts(masked.append(source,copied,source.length).toString(),formulas)
}

internal fun fencedMath(source:String):MathParts?{
 val raw=source.trim()
 if(raw.isEmpty()||raw.length>maxFormula+4)return null
 val wrapped=mathParts(raw)
 if(wrapped!=null&&wrapped.masked.all{it==mathSlot||it.isWhitespace()}){
  return MathParts(wrapped.masked,wrapped.formulas.map{it.copy(display=true)})
 }
 return MathParts(mathSlot.toString(),listOf(Formula(raw,0,true)))
}
