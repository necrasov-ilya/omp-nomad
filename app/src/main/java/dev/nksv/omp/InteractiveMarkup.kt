package dev.nksv.omp

import org.jsoup.Jsoup

internal const val figureSourceLimit=192*1024

internal sealed interface FigurePage {
 data class Document(val html:String,val aspect:Float?=null):FigurePage
 data class Invalid(val reason:String):FigurePage
 data object DrawOnStart:FigurePage
}

// connect-src and WebView's HTTP interception alone do not control RTCPeerConnection.
// Install before page scripts in *every* frame, including newly created about:blank documents.
internal const val figureGuard="""
(() => {
 const deny = name => {
   if (!Reflect.defineProperty(window, name, {value:undefined, writable:false, configurable:false})) {
     window.stop();
     throw new Error('Unsupported WebView');
   }
 };
 for (const name of Object.getOwnPropertyNames(window)) {
   if (/^(webkit|moz)?RTC/.test(name)) deny(name);
 }
 for (const name of ['WebTransport','WebSocket','WebSocketStream','Worker','SharedWorker','BroadcastChannel','open']) deny(name);
 addEventListener('submit', event => event.preventDefault(), true);
 addEventListener('click', event => {
   if (event.composedPath().some(node => node.localName === 'a' || node.localName === 'area')) event.preventDefault();
 }, true);
 // The untrusted frame can suggest only a bounded layout height. There is no
 // native JS interface, and the host never sends anything back to the frame.
 if (window === top) {
   let pending = 0, timer;
   addEventListener('message', event => {
     if (!Number.isInteger(event.data) || event.data <= 0 ||
         event.source !== document.querySelector('iframe')?.contentWindow) return;
     pending = Math.min(960, event.data);
     if (!timer) timer = setTimeout(() => {
       document.title = 'pocket-height-' + pending;
       timer = 0;
     }, 100);
   });
 } else if (location.href === 'about:srcdoc') {
   addEventListener('DOMContentLoaded', () => {
     const root = document.documentElement;
     let last;
     const measure = () => {
       const height = root.scrollHeight > innerHeight + 1
         ? root.scrollHeight : Math.ceil(root.getBoundingClientRect().height);
       // A 100vh child plus margins grows whenever we honor its previous hint.
       // Do not feed a viewport-only delta back into the host layout.
       if (last && last.width === innerWidth && last.viewport !== innerHeight &&
           Math.abs((height - innerHeight) - (last.height - last.viewport)) <= 1) return;
       last = {height, width: innerWidth, viewport: innerHeight};
       parent.postMessage(height, '*');
     };
     new ResizeObserver(measure).observe(root);
     addEventListener('load', measure);
     addEventListener('resize', measure);
     measure();
   }, {once:true});
 }
})();
"""

// Also bound the height on the Android side, independent of the WebView.
internal fun figureHeight(title:String?):Int?{
 if(title?.startsWith("pocket-height-")!=true)return null
 return title.removePrefix("pocket-height-").toIntOrNull()?.takeIf{it>0}?.coerceIn(88,960)
}

private const val deniedPermissions="camera 'none'; microphone 'none'; geolocation 'none'; fullscreen 'none'; display-capture 'none'; clipboard-read 'none'; clipboard-write 'none'; payment 'none'; web-share 'none'; autoplay 'none'; accelerometer 'none'; gyroscope 'none'; magnetometer 'none'; midi 'none'; usb 'none'"
private val navigationAttrs=setOf("action","formaction","target","formtarget","download","ping","manifest","autofocus","attributionsrc","srcdoc","srcset","poster","background")

private fun head(active:Boolean,frames:String):String{
 val script=if(active)"'unsafe-inline'" else "'none'"
 val csp="default-src 'none'; script-src $script; style-src 'unsafe-inline'; img-src data:; connect-src 'none'; worker-src 'none'; frame-src $frames; object-src 'none'; base-uri 'none'; form-action 'none'"
 return """<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="$csp"><meta http-equiv="x-dns-prefetch-control" content="off"><meta name="referrer" content="no-referrer"><meta name="viewport" content="width=device-width, initial-scale=1">"""
}

// The host has no authored scripts. Nothing inside the model output, including an
// HTML end tag or an already encoded entity, is host markup.
private fun frame(child:String,active:Boolean)=buildString(child.length+1536){
 val sandbox=if(active)"allow-scripts" else ""
 append("""<!doctype html><html><head>${head(active,"about:")}<style>html,body,iframe{border:0;margin:0;width:100%;height:100%;display:block;overflow:hidden}</style></head><body><iframe title=bi("Виджет","Widget") sandbox="$sandbox" referrerpolicy="no-referrer" allow="$deniedPermissions" srcdoc=""")
 append('"')
 for(c in child)when(c){
  '&'->append("&amp;")
  '"'->append("&quot;")
  '<'->append("&lt;")
  '>'->append("&gt;")
  else->append(c)
 }
 append("\"></iframe></body></html>")
}

private fun rgb(color:Int)="#"+(color and 0xffffff).toString(16).padStart(6,'0')

// Only inspect a short heading for the card. Do not construct WebViews or parse
// an entire document while scrolling through the transcript.
internal fun figureTitle(source:String,kind:FigureKind):String{
 val prefix=source.take(4096)
 if(!prefix.contains("<title",true)&&!prefix.contains("<h1",true))return kind.title
 val doc=Jsoup.parse(prefix)
 val label=(doc.selectFirst("title")?:doc.selectFirst("h1"))?.text().orEmpty()
 return label.filterNot{it.isISOControl()||it in '\u202a'..'\u202e'||it in '\u2066'..'\u2069'}
  .trim().take(96).ifBlank{kind.title}
}

internal fun figurePage(source:String,active:Boolean,ink:Int,panel:Int,accent:Int,dark:Boolean,svg:Boolean=false):FigurePage{
 if(source.length>figureSourceLimit||source.count{it=='<'}>8192)return FigurePage.Invalid(bi("Слишком большой объём HTML для запуска.","HTML is too large to run."))
 if(source.isBlank()||'\u0000' in source)return FigurePage.Invalid(bi("Нужен HTML-код виджета.","Widget HTML is missing."))
 val doc=Jsoup.parse(source)
 doc.outputSettings().prettyPrint(false)
 if(doc.selectFirst("script[src],link[rel*=stylesheet]")!=null)return FigurePage.Invalid(bi("Вставьте стили и скрипты прямо в HTML.","Include styles and scripts directly in the HTML."))
 doc.select("meta,link,base,iframe,frame,frameset,object,embed,applet,video,audio,source,track,input[type=file]").remove()
 doc.select("form").unwrap()
 val body=doc.body()
 var aspect:Float?=null
 if(svg){
  val root=body.children().firstOrNull{it.normalName()=="svg"}?:return FigurePage.Invalid(bi("Нужна схема в теге <svg>.","Wrap the diagram in an <svg> element."))
  if(!root.hasAttr("viewBox")){
   fun dimension(name:String)=root.attr(name).removeSuffix("px").toFloatOrNull()?.takeIf{it.isFinite()&&it>0}
   val w=dimension("width")
   val h=dimension("height")
   if(w!=null&&h!=null)root.attr("viewBox","0 0 $w $h")
  }
  val bounds=root.attr("viewBox").take(150).trim().split(Regex("""[ ,\s]+"""))
  if(bounds.size==4){
   val width=bounds[2].toFloatOrNull()?:0f
   val height=bounds[3].toFloatOrNull()?:0f
   if(width>0f&&height>0f)aspect=(width/height).takeIf{it.isFinite()&&it>0}
  }
 }
 val scripted=doc.select("script").any{it.data().isNotBlank()}||body.hasAttr("onload")
 if(!scripted&&body.children().isEmpty())return FigurePage.Invalid(bi("Добавьте разметку HTML, а не только текст или код JavaScript.","Include HTML markup alongside any text or JavaScript."))
 if(!active){
  doc.select("script,noscript,animate,animateMotion,animateTransform,set").remove()
  if(!body.hasText()&&body.selectFirst("input,button,select,textarea,svg,img,progress,meter")==null&&(scripted||body.selectFirst("canvas")!=null))return FigurePage.DrawOnStart
  doc.select("input,button,select,textarea").attr("disabled","")
 }
 // Strip navigation and external references for a useful offline rendering. Runtime
 // restrictions are enforced separately: scripts can always create new elements.
 for(element in doc.allElements){
  val attrs=element.attributes().iterator()
  while(attrs.hasNext()){
   val attr=attrs.next()
   val key=attr.key.lowercase()
   if(key in navigationAttrs||(!active&&key.startsWith("on"))||
    ((key=="href"||key=="xlink:href")&&(!attr.value.startsWith('#')||element.normalName()=="a"||element.normalName()=="area"))||
    (key=="src"&&(element.normalName()!="img"||!attr.value.startsWith("data:image/",true))))attrs.remove()
  }
 }
 val mode=if(dark)"dark" else "light"
 val fit=if(svg)"html,body{height:100%;margin:0}body>svg{display:block;width:100%;height:100%}" else
  ":where(img,svg,canvas):not([height]){height:auto}:where(pre,table){display:block;overflow-x:auto}"
 val freeze=if(active)"" else "*,*::before,*::after{animation-play-state:paused!important;transition:none!important}"
 val style="""
 :root{color-scheme:$mode;--bg:${rgb(panel)};--fg:${rgb(ink)};--accent:${rgb(accent)};accent-color:var(--accent);caret-color:var(--accent)}
 :where(html){color:var(--fg);background:var(--bg);font:16px/1.45 system-ui,sans-serif;overflow-wrap:anywhere}
 :where(body){margin:14px}
 :where(canvas,svg,img,button,input,textarea,select){max-width:100%;box-sizing:border-box}
 :where(button,select,input,textarea){font:inherit}
 :where(button,input[type=range],select){min-height:44px}
 :where(input[type=range],[role=slider],[role=switch]){touch-action:none}
 :where(canvas,[draggable=true]){touch-action:pan-y pinch-zoom}
 :where(button){color:var(--accent);background:transparent;border:1px solid currentColor;border-radius:12px;padding:6px 14px}
 :where(:focus-visible){outline-color:var(--accent)}
 $fit
 $freeze
 """
 doc.head().prepend(head(active,"'none'")+"<style>$style</style>")
 return FigurePage.Document(frame("<!doctype html>"+doc.selectFirst("html")!!.outerHtml(),active),aspect)
}
