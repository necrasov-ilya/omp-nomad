package dev.nksv.omp

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.graphics.Color.TRANSPARENT
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.jsoup.nodes.Entities
import java.io.IOException

private const val origin="https://math.omp.invalid/"
private const val policy="default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self'; connect-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'"
private val fontAsset=Regex("""fonts/KaTeX_[a-zA-Z0-9-]+\.woff2""")

internal fun mathAsset(url:String):String?{
 if(!url.startsWith(origin))return null
 val path=url.substring(origin.length)
 return path.takeIf{it=="katex.min.js"||it=="katex.min.css"||it=="render.js"||fontAsset.matches(it)}
}

private fun AssetManager.response(url:String):WebResourceResponse{
 val file=mathAsset(url)
 if(file!=null){
  val type=when(file.substringAfterLast('.')){"css"->"text/css";"js"->"text/javascript";else->"font/woff2"}
  try{return WebResourceResponse(type,if(type.startsWith("text/"))"UTF-8" else null,open("katex/$file"))}
  catch(_:IOException){/* Missing local resources must not fall through to the network. */}
 }
 return WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),null)
}

internal data class MathPage(val html:String,val links:List<LinkAnnotation>)

private fun Color.rgb()="#"+(toArgb() and 0xffffff).toString(16).padStart(6,'0')

// Keep the app's Markdown parser and link confirmation dialog. Only local indices go into hrefs;
// neither link targets nor any text supplied by a message become HTML attributes or JavaScript.
internal fun mathPage(parts:MathParts,text:AnnotatedString,ink:Color,accent:Color,panel:Color,font:Lettering,size:Float):MathPage?{
 if(text.count{it==mathSlot}!=parts.formulas.size)return null
 val tags=mutableMapOf<Int,StringBuilder>()
 fun wrap(start:Int,end:Int,left:String,right:String){
  if(start>=end)return
  tags.getOrPut(start){StringBuilder()}.append(left)
  tags.getOrPut(end){StringBuilder()}.insert(0,right)
 }
 for((style,start,end) in text.spanStyles){
  when{
   style.fontFamily==Mono->wrap(start,end,"<code>","</code>")
   style.fontSize==19.sp->wrap(start,end,"<strong class=heading>","</strong>")
   style.fontWeight==Bold->wrap(start,end,"<strong>","</strong>")
  }
 }
 val links=text.getLinkAnnotations(0,text.length).mapIndexed{index,range->
  wrap(range.start,range.end,"<a href=\"link/$index\">","</a>")
  range.item
 }
 val face=when(font){Lettering.SERIF->"serif";Lettering.MONO->"monospace";Lettering.SYSTEM->"system-ui,sans-serif"}
 val html=buildString{
  append("""<!doctype html><html lang="ru"><head>
<meta http-equiv="Content-Security-Policy" content="$policy"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="katex.min.css">
<style>
html{font-size:${size}px;color:${ink.rgb()};-webkit-text-size-adjust:none}
body{margin:0;font:1rem/1.5 $face;white-space:pre-wrap;overflow-wrap:anywhere}
::selection{background:${accent.rgb()}44}a,code{color:${accent.rgb()}}a{text-underline-offset:.14em}
strong{font-weight:600}.heading{font-size:1.1875rem}code,.source{font:.875rem/1.5 monospace}code{background:${panel.rgb()}}
.formula:not(.source){white-space:normal;overflow-wrap:normal}
.formula:not(.display)>.katex{font-size:1.12em}
.display{display:block;overflow-x:auto;padding:.45rem 0}
.display>.katex-display{margin:0;width:max-content;min-width:100%}
</style>
<script defer src="katex.min.js"></script><script defer src="render.js"></script></head><body>""")
  var part=0
  for(i in 0..text.length){
   tags[i]?.let{append(it)}
   if(i==text.length)break
   when(val c=text[i]){
    mathSlot->{
     val formula=parts.formulas[part++]
     append("<span class=\"formula source")
     if(formula.display)append(" display")
     append('"')
     if(formula.renderable)append(" data-edge=\"").append(formula.edge).append('"')
     append('>').append(Entities.escape(formula.raw)).append("</span>")
    }
    '<'->append("&lt;")
    '>'->append("&gt;")
    '&'->append("&amp;")
    else->append(c)
   }
  }
  append("</body></html>")
 }
 return MathPage(html,links)
}

@Composable internal fun MathProse(source:String,live:Boolean){
 // The final prose part changes on every token. Keep its native streaming and selection until
 // it is sealed by the next block or the end of the run, then typeset all expressions at once.
 val parts=remember(source,live){if(live)null else mathParts(source)}
 if(parts==null){
  SelectionContainer{StreamText(linkedText(source,true),live,Ink,15.sp,22.sp)}
 }else MathView(source,parts,linkedText(parts.masked,true),false)
}

@Composable internal fun MathBlock(source:String){
 val parts=remember(source){fencedMath(source)}
 if(parts==null)CodeBox(source,"LaTeX")
 else MathView(source,parts,remember(parts){AnnotatedString(parts.masked)},true)
}

@Composable private fun MathView(source:String,parts:MathParts,text:AnnotatedString,block:Boolean){
 val ink=Ink;val accent=Sky;val panel=Panel;val font=LocalLook.current.font
 val size=with(LocalDensity.current){15.sp.toDp().value}
 if(!LocalWebContentReady.current){
  val preview=if(block)remember(source){AnnotatedString(source)} else linkedText(source,true)
  StreamText(preview,false,Ink,15.sp,22.sp)
  return
 }
 var failed by remember(source){mutableStateOf(WebView.getCurrentWebViewPackage()==null)}
 val page=remember(parts,text,ink,accent,panel,font,size){mathPage(parts,text,ink,accent,panel,font,size)}
 if(page==null||failed){
  if(block)CodeBox(source,"LaTeX")
  else SelectionContainer{StreamText(remember(source){AnnotatedString(source)},false,Ink,15.sp,22.sp)}
  return
 }
 val ctx=LocalContext.current
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
  key(page){
   var ready by remember{mutableStateOf(false)}
   Box(Modifier.weight(1f)){
    // Reserve the outgoing text's height while Chromium loads the local fonts. Otherwise a
    // long reply collapses to one line, scrolls the chat, then jumps again on first layout.
    if(!ready){
     val preview=if(block)remember(source){AnnotatedString(source)} else linkedText(source,true)
     StreamText(preview,false,Ink,15.sp,22.sp)
    }
    AndroidView(modifier=Modifier.fillMaxWidth().heightIn(min=24.dp,max=2048.dp).alpha(if(ready)1f else 0f),factory={context->
     WebView(context).apply{showMath(page,{ready=true}){failed=true}}
    },onRelease={it.destroy()})
   }
  }
  if(block)Round(R.drawable.ic_copy,bi("Скопировать LaTeX","Copy LaTeX"),Color.Transparent,Muted,48,18){copy(ctx,source)}
 }
}

@SuppressLint("SetJavaScriptEnabled") // Only two APK scripts; no JavaScript interface or remote URLs.
private fun WebView.showMath(page:MathPage,ready:()->Unit,failed:()->Unit){
 layoutParams=LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT)
 setBackgroundColor(TRANSPARENT)
 importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
 settings.apply{
  javaScriptEnabled=true
  domStorageEnabled=false
  allowFileAccess=false
  allowContentAccess=false
  blockNetworkLoads=true
  cacheMode=WebSettings.LOAD_NO_CACHE
  mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
  textZoom=100
  setSupportZoom(false)
 }
 val assets=context.assets
 webViewClient=object:WebViewClient(){
  override fun onPageFinished(view:WebView,url:String?){view.postOnAnimation{ready()}}
  override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse?{
   // loadDataWithBaseURL uses a data: main document even with a synthetic HTTPS origin.
   if(request.isForMainFrame&&request.url.scheme=="data")return null
   return assets.response(request.url.toString())
  }
  override fun onReceivedError(view:WebView,request:WebResourceRequest,problem:WebResourceError){
   if(request.isForMainFrame)failed()
  }
  override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
   val url=request.url.toString()
   val prefix=origin+"link/"
   if(request.isForMainFrame&&request.hasGesture()&&url.startsWith(prefix)){
    val link=url.substring(prefix.length).toIntOrNull()?.let(page.links::getOrNull)
    if(link!=null)link.linkInteractionListener?.onClick(link)
   }
   return true
  }
  override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{failed();return true}
 }
 setDownloadListener{_,_,_,_,_->}
 loadDataWithBaseURL(origin,page.html,"text/html","UTF-8",null)
}
