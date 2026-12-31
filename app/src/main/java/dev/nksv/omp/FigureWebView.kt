package dev.nksv.omp

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color.TRANSPARENT
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.*
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

internal fun supportsFigures()=WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)&&
 WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROCESS)&&WebViewCompat.isMultiProcessEnabled()

// The dialog owns the entire surface. Retain the host so a dead or backgrounded
// renderer can be detached immediately, even while Compose is not drawing frames.
internal class FigureSession(private val page:FigurePage.Document,private val active:Boolean){
 private var web:WebView?=null
 var error by mutableStateOf<String?>(null)
  private set

 fun mount(context:Context):FrameLayout{
  val host=FrameLayout(context)
  try{
   val view=WebView(context)
   web=view
   configure(view)
   host.addView(view,MATCH_PARENT,MATCH_PARENT)
  }catch(_:RuntimeException){
   close()
   error="Не удалось запустить Android System WebView."
  }
  return host
 }

 fun close(){
  val view=web?:return
  web=null
  (view.parent as? ViewGroup)?.removeView(view)
  view.destroy()
 }

 @SuppressLint("SetJavaScriptEnabled")
 @Suppress("DEPRECATION")
 private fun configure(view:WebView)=with(view){
  setBackgroundColor(TRANSPARENT)
  isSaveEnabled=false
  isSaveFromParentEnabled=false
  importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
  importantForContentCapture=View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
  setOnLongClickListener{true}
  setOnDragListener{_,_->true}
  removeJavascriptInterface("searchBoxJavaBridge_")
  removeJavascriptInterface("accessibility")
  removeJavascriptInterface("accessibilityTraversal")
  CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
  settings.apply{
   allowContentAccess=false
   allowFileAccess=false
   allowFileAccessFromFileURLs=false
   allowUniversalAccessFromFileURLs=false
   blockNetworkLoads=true
   blockNetworkImage=true
   mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
   cacheMode=WebSettings.LOAD_NO_CACHE
   domStorageEnabled=false
   databaseEnabled=false
   mediaPlaybackRequiresUserGesture=true
   setGeolocationEnabled(false)
   setSupportMultipleWindows(true) // Refuse new windows instead of replacing this one.
   javaScriptCanOpenWindowsAutomatically=false
   disabledActionModeMenuItems=WebSettings.MENU_ITEM_PROCESS_TEXT or WebSettings.MENU_ITEM_SHARE or WebSettings.MENU_ITEM_WEB_SEARCH
   setSupportZoom(true)
   builtInZoomControls=true
   displayZoomControls=false
  }
  webViewClient=object:WebViewClient(){
   private fun isFrameDocument(request:WebResourceRequest)=!request.isForMainFrame&&request.url.toString()=="about:srcdoc"
   override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=!isFrameDocument(request)
   override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse?{
    if(request.url.scheme=="data"||isFrameDocument(request))return null
    return WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),null)
   }
   override fun onReceivedError(view:WebView,request:WebResourceRequest,problem:WebResourceError){
    if(request.isForMainFrame)error="Не удалось открыть виджет."
   }
   override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{
    if(error==null)error="WebView завершил работу."
    return true
   }
  }
  webChromeClient=object:WebChromeClient(){
   override fun onPermissionRequest(request:PermissionRequest)=request.deny()
   override fun onGeolocationPermissionsShowPrompt(origin:String,callback:GeolocationPermissions.Callback)=callback.invoke(origin,false,false)
   override fun onShowFileChooser(view:WebView,callback:ValueCallback<Array<Uri>>,params:FileChooserParams):Boolean{
    callback.onReceiveValue(null)
    return true
   }
   override fun onConsoleMessage(message:ConsoleMessage):Boolean{
    if(message.messageLevel()==ConsoleMessage.MessageLevel.ERROR&&message.message().startsWith("Uncaught "))error="Ошибка в JavaScript. Проверьте исходник."
    return true
   }
  }
  setDownloadListener{_,_,_,_,_->}
  if(active){
   settings.javaScriptEnabled=true
   WebViewCompat.addDocumentStartJavaScript(this,figureGuard,setOf("*"))
   webViewRenderProcessClient=object:WebViewRenderProcessClient(){
    override fun onRenderProcessResponsive(view:WebView,renderer:WebViewRenderProcess?)=Unit
    override fun onRenderProcessUnresponsive(view:WebView,renderer:WebViewRenderProcess?){
     error="Сценарий не отвечает."
     renderer?.terminate()
    }
   }
  }
  loadDataWithBaseURL(null,page.html,"text/html","UTF-8",null)
 }
}
