package dev.nksv.omp

import android.graphics.Color.TRANSPARENT
import android.view.ViewGroup.LayoutParams
import android.webkit.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream

private const val pagePolicy="default-src 'none'; script-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'; frame-src 'none'; object-src 'none'; connect-src 'none'"
private val unsafeAttributes=setOf("srcset","formaction","action","poster","ping","target","download","background","srcdoc","autofocus")

// Always create our own head before any supplied markup. CSP also covers URLs inside CSS.
internal fun staticMarkup(source:String,svg:Boolean,ink:String,accent:String):String?{
 if(source.isBlank()||source.length>2*1024*1024||source.count{it=='<'}>32000)return null
 val doc=Jsoup.parse(source)
 doc.outputSettings().prettyPrint(false)
 doc.select("script,noscript,meta,link,base,iframe,frame,frameset,object,embed,applet,video,audio,source,track,foreignObject,animate,animateMotion,animateTransform,set,template").remove()
 doc.select("form").unwrap()
 doc.select("input,button,select,textarea").attr("disabled","")
 for(element in doc.allElements){
  val attrs=element.attributes().iterator()
  while(attrs.hasNext()){
   val attr=attrs.next()
   val key=attr.key.lowercase()
   val value=attr.value.trim()
   if(key.startsWith("on")||key in unsafeAttributes||
    ((key=="href"||key=="xlink:href")&&!value.startsWith('#'))||
    (key=="src"&&!value.startsWith("data:image/",true)))attrs.remove()
  }
 }
 val style=if(svg){
  val root=doc.body().children().firstOrNull{it.normalName()=="svg"}?:return null
  if(!root.hasAttr("viewBox")){
   val w=root.attr("width").removeSuffix("px").toFloatOrNull()
   val h=root.attr("height").removeSuffix("px").toFloatOrNull()
   if(w!=null&&h!=null&&w>0&&h>0)root.attr("viewBox","0 0 $w $h")
  }
  "html,body{margin:0;height:100%;color:$ink}body>svg{display:block;width:100%;height:100%}"
 }else "html{color:#202124;background:white}body{overflow-wrap:anywhere}img,svg,video{max-width:100%;height:auto}pre,table{display:block;overflow:auto}"
 doc.head().prepend("""<meta http-equiv="Content-Security-Policy" content="$pagePolicy"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><style>:root{--accent:$accent;--fg:$ink}body{font-family:system-ui,sans-serif;line-height:1.55}$style</style>""")
 return "<!doctype html>"+doc.selectFirst("html")!!.outerHtml()
}

private fun Color.css()="#"+(toArgb() and 0xffffff).toString(16).padStart(6,'0')

@Composable internal fun StaticPage(source:String,svg:Boolean,inline:Boolean,modifier:Modifier){
 val ink=Ink;val accent=Sky
 var failed by remember(source){mutableStateOf(WebView.getCurrentWebViewPackage()==null)}
 val html by produceState<String?>(null,source,svg,ink,accent){
  value=withContext(Dispatchers.Default){staticMarkup(source,svg,ink.css(),accent.css())}
  if(value==null)failed=true
 }
 Box(modifier,contentAlignment=Alignment.Center){
  val page=html
  when{
   failed->Message(bi("Предпросмотр недоступен","Preview unavailable"),bi("Откройте исходный код.","Open the source code."))
   page==null->CircularProgressIndicator(color=Sky)
   else->key(page){
    AndroidView(modifier=Modifier.fillMaxSize(),factory={ctx->
     WebView(ctx).apply{
      // WRAP_CONTENT makes Chromium measure viewport-relative SVGs against a zero-height page.
      layoutParams=LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT)
      setBackgroundColor(TRANSPARENT)
      isFocusable=!inline
      isVerticalScrollBarEnabled=!inline
      isHorizontalScrollBarEnabled=!inline
      importantForAutofill=android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
      settings.apply{
       javaScriptEnabled=false
       domStorageEnabled=false
       allowFileAccess=false
       allowContentAccess=false
       blockNetworkLoads=true
       cacheMode=WebSettings.LOAD_NO_CACHE
       mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
       setSupportZoom(!inline)
       builtInZoomControls=!inline
       displayZoomControls=false
      }
      webViewClient=object:WebViewClient(){
       override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
       override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse?{
        if(request.url.scheme=="data")return null
        return WebResourceResponse("text/plain","utf-8",ByteArrayInputStream(ByteArray(0)))
       }
       override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{failed=true;return true}
      }
      setDownloadListener{_,_,_,_,_->}
      loadDataWithBaseURL(null,page,"text/html","UTF-8",null)
     }
    },onRelease={it.destroy()})
   }
  }
 }
}
