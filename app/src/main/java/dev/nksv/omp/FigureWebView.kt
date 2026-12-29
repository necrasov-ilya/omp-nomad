package dev.nksv.omp

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color.TRANSPARENT
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.*
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlin.math.abs

internal fun supportsFigures()=WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)&&
 WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROCESS)&&WebViewCompat.isMultiProcessEnabled()

// Claim DOWN before Compose's drawer sees the drag. Release vertical gestures
// to the chat at touch slop; in the reader the page owns both axes.
private class FigureHost(context:Context,val expanded:Boolean):FrameLayout(context){
 private val slop=ViewConfiguration.get(context).scaledTouchSlop
 private var x0=0f
 private var y0=0f
 private var deciding=false
 override fun requestDisallowInterceptTouchEvent(disallow:Boolean){
  if(expanded)super.requestDisallowInterceptTouchEvent(disallow)
 }
 override fun dispatchTouchEvent(event:MotionEvent):Boolean{
  if(!expanded)when(event.actionMasked){
   MotionEvent.ACTION_DOWN->{
    x0=event.x;y0=event.y;deciding=true
    super.requestDisallowInterceptTouchEvent(true)
   }
   MotionEvent.ACTION_MOVE->if(deciding){
    val dx=abs(event.x-x0);val dy=abs(event.y-y0)
    if(maxOf(dx,dy)>slop){
     deciding=false
     if(dy>dx)super.requestDisallowInterceptTouchEvent(false)
    }
   }
   MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->super.requestDisallowInterceptTouchEvent(false)
  }
  return super.dispatchTouchEvent(event)
 }
}

// A single instance follows the widget between the chat and ReaderWindow without
// serializing the DOM, replaying scripts, or leaving a second instance running.
internal class FigureSession(private val page:FigurePage.Document,private val active:Boolean){
 private var web:WebView?=null
 var error by mutableStateOf<String?>(null)
  private set

 fun mount(context:Context,expanded:Boolean):FrameLayout{
  val host=FigureHost(context,expanded)
  val view=web?:makeView(context).also{web=it}
  (view.parent as? ViewGroup)?.removeView(view)
  view.settings.setSupportZoom(expanded)
  view.settings.builtInZoomControls=expanded
  view.isVerticalScrollBarEnabled=expanded
  view.isHorizontalScrollBarEnabled=expanded
  view.importantForAccessibility=if(active||expanded)View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
  host.addView(view,MATCH_PARENT,MATCH_PARENT)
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
 private fun makeView(context:Context)=WebView(context).apply{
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
