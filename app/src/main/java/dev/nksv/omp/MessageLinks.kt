package dev.nksv.omp

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import java.net.URI
import java.net.URISyntaxException

private val token=Regex("""`[^`\n]+`|\*\*[^*\n]+\*\*|!?\[([^\[\]\n]{1,512})]\(\s*<?https?://|<?https?://""",RegexOption.IGNORE_CASE)

internal data class MessageLink(val address:String,val host:String)

private fun checkedLink(raw:String):MessageLink?{
 val url=try{URI(raw)}catch(_:URISyntaxException){return null}
 val host=url.host?:return null
 if(url.userInfo!=null||url.port>65535||host.isBlank()||raw.any{it.isISOControl()})return null
 return MessageLink(raw,host.lowercase())
}

private class InlineMarkdown(val text:AnnotatedString.Builder,val link:Color,val surface:Color,val onLink:(MessageLink)->Unit){
 private val styles=TextLinkStyles(
  style=SpanStyle(color=link,textDecoration=TextDecoration.Underline),
  pressedStyle=SpanStyle(background=link.copy(.18f)))

 fun line(s:String){
  var cursor=0
  while(cursor<s.length){
   val match=token.find(s,cursor)?:break
   val start=match.range.first
   val end=match.range.last+1
   text.append(s,cursor,start)
   cursor=end
   when(s[start]){
    '`'->text.withStyle(SpanStyle(fontFamily=Mono,color=link,background=surface,fontSize=14.sp)){append(s,start+1,end-1)}
    '*'->text.withStyle(SpanStyle(fontWeight=Bold)){line(s.substring(start+2,end-2))}
    else->{
     val label=match.groups[1]?.value
     val from=end-if(s[end-4].equals('s',true))8 else 7
     val angled=from>0&&s[from-1]=='<'
     var to=end
     var depth=0
     while(to<s.length){
      val c=s[to]
      if(c.isWhitespace()||c in "<>\"`«»“”"||to-from>8192)break
      if(c=='(')depth++
      if(c==')'){if(depth==0)break;depth--}
      to++
     }
     if(label==null&&!angled)while(to>end&&s[to-1] in ".,:;!?]}*'…")to--
     var after=to
     if(angled&&s.getOrNull(after)=='>')after++
     if(label!=null){
      if(s.getOrNull(after)!=')'){
       text.append(s,start,to);cursor=to;continue
      }
      after++
     }
     val target=if(to-from<=8192)checkedLink(s.substring(from,to)) else null
     if(target==null)text.append(s,start,after) else {
      val title=label?.trim()?.removeSurrounding("**")?.takeUnless{it.isEmpty()||it==target.address}?:target.host.removePrefix("www.")
      text.withLink(LinkAnnotation.Url(target.address,styles){onLink(target)}){append(title)}
     }
     cursor=after
    }
   }
  }
  text.append(s,cursor,s.length)
 }
}

internal fun messageText(source:String,accent:Color,surface:Color,headings:Boolean,onLink:(MessageLink)->Unit)=buildAnnotatedString{
 val inline=InlineMarkdown(this,accent,surface,onLink)
 source.trim().lineSequence().forEachIndexed{i,line->
  if(i>0)append('\n')
  val heading=headings&&line.startsWith('#')
  if(heading)pushStyle(SpanStyle(fontWeight=Bold,fontSize=19.sp))
  inline.line(when{
   heading->line.trimStart('#',' ')
   headings&&line.startsWith("- ")->"• "+line.drop(2)
   else->line
  })
  if(heading)pop()
 }
}

@Composable internal fun linkedText(source:String,headings:Boolean=false):AnnotatedString{
 val accent=Sky;val surface=Panel
 var target by remember{mutableStateOf<MessageLink?>(null)}
 target?.let{LinkDetails(it){target=null}}
 return remember(source,accent,surface,headings){messageText(source,accent,surface,headings){target=it}}
}

@Composable private fun LinkDetails(link:MessageLink,close:()->Unit){
 val ctx=LocalContext.current
 fun unavailable(){Toast.makeText(ctx,bi("Не удалось открыть ссылку. Скопируйте адрес.","Could not open link. Copy the address."),Toast.LENGTH_SHORT).show()}
 AlertDialog(onDismissRequest=close,containerColor=Panel,title={Text(link.host,color=Ink,fontSize=19.sp,fontWeight=Bold)},
  text={SelectionContainer{Text(link.address,Modifier.fillMaxWidth().heightIn(max=160.dp).verticalScroll(rememberScrollState()),color=Muted,fontSize=14.sp,lineHeight=20.sp)}},
  confirmButton={TextButton(onClick=touch{
   try{
    ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link.address)).addCategory(Intent.CATEGORY_BROWSABLE))
    close()
   }catch(_:ActivityNotFoundException){unavailable()}catch(_:SecurityException){unavailable()}
  }){Text(bi("Открыть в браузере","Open in browser"),color=Sky)}},
  dismissButton={TextButton(onClick=touch{copy(ctx,link.address);close()}){Text(bi("Скопировать адрес","Copy address"),color=Sky)}})
}
