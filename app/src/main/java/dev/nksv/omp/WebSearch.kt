package dev.nksv.omp

import org.json.JSONArray
import org.json.JSONObject

internal enum class SearchService(val id:String,val title:String,val keyless:Boolean=false,val env:String?=null){
 Off("off","Выключен"), Auto("auto","Авто"), ModelAccount("account","С моделью"),
 Exa("exa","Exa",true,"EXA_API_KEY"), Duck("duckduckgo","DuckDuckGo",true),
 Parallel("parallel","Parallel",true,"PARALLEL_API_KEY"), Firecrawl("firecrawl","Firecrawl",true,"FIRECRAWL_API_KEY"),
 Brave("brave","Brave Search",env="BRAVE_API_KEY"), Tavily("tavily","Tavily",env="TAVILY_API_KEY"),
 Kagi("kagi","Kagi",env="KAGI_API_KEY");
 val vaultId get()="search.$id"
}

// web/hosted expands inside the active connection. Do not mount a different OAuth store for search.
internal data class AccountSearch(val title:String,val selector:String="web/hosted",val plan:Boolean=false)
internal fun Model.accountSearch():AccountSearch?=when(source){
 "oauth-openai-codex","oauth-anthropic","oauth-google-ai-ultra","oauth-xai-oauth"->AccountSearch(vendor(source).name,plan=true)
 "oauth-kimi-code-global","oauth-kimi-code"->AccountSearch(vendor(source).name,"web/kimi",true)
 "openai"->if(id.startsWith("gpt-5")||id.startsWith("gpt-6"))AccountSearch("OpenAI API") else null
 "anthropic","google","xai","openrouter","oauth-openrouter"->AccountSearch(vendor(source).name)
 "deepseek","zai"->AccountSearch(vendor(source).name,"web/$source")
 else->null
}

internal data class SearchChoice(val service:SearchService=SearchService.Off,val useKey:Boolean=false,val full:Boolean=false,val source:String=""){
 fun encode()=json("engine" to service.id,"key" to useKey,"full" to full,"source" to source).toString()
 companion object{
  fun read(value:String?):SearchChoice{
   if(value==null)return SearchChoice()
   val j=JSONObject(value)
   val service=SearchService.entries.find{it.id==j.optString("engine")}?:return SearchChoice()
   return SearchChoice(service,j.optBoolean("key"),j.optBoolean("full"),j.optString("source"))
  }
 }
 fun resolve(model:Model?):SearchRoute?{
  val account=model?.accountSearch()
  return when(service){
   SearchService.Off->null
   SearchService.Auto->if(account?.plan==true)SearchRoute(account.title,account.selector)
    else SearchRoute("Exa","web/exa",keyless=true)
   SearchService.ModelAccount->if(account!=null&&model.source==source)SearchRoute(account.title,account.selector) else null
   else->{
    val keyed=useKey||!service.keyless
    SearchRoute(service.title,"web/${service.id}",keyless=!keyed,key=service.takeIf{keyed},full=keyed&&service==SearchService.Exa&&full)
   }
  }
 }
 fun summary(model:Model?):String{
  val route=resolve(model)
  return when(service){
   SearchService.Off->service.title
   SearchService.Auto->"Авто · ${route!!.title}"
   SearchService.ModelAccount->route?.title?:"На паузе"
   else->if(route?.key!=null)"${service.title} · API" else service.title
  }
 }
}

class SearchRoute internal constructor(val title:String,val selector:String,val keyless:Boolean=false,internal val key:SearchService?=null,val full:Boolean=false){
 // In OMP 19.8 --offline only permits hosted grounding on this model's provider.
 val networkArgs get()=if(selector=="web/hosted")offlineArgs else externalArgs
 internal fun configure(config:JSONObject){
  val roles=config.optJSONObject("modelRoles")?:JSONObject()
  config.put("modelRoles",roles.put("web",selector))
  // An absent chain enables OMP's default cross-provider fallbacks, including paid services.
  config.put("retry",json("fallbackChains" to json("web" to JSONArray())))
  config.put("providers",json("webKeyless" to keyless,"webSearchProviderChoice" to false))
  if(selector=="web/exa")config.put("exa",json("enabled" to true,"searchMode" to if(full)"full" else "lite"))
 }
 companion object{
  val offlineArgs=listOf("--offline")
  private val externalArgs=listOf("--no-judge","--no-spotlight")
 }
}

internal fun sessionKeys(v:Vendor,search:SearchRoute?,read:(String)->String):Map<String,String> = buildMap{
 if(v.id !in loginBySource){
  val secret=read(v.id)
  if(secret.isNotEmpty())put(v.env,secret) else check(v==customVendor){"Укажите ключ провайдера"}
 }
 search?.key?.let{service->
  val secret=read(service.vaultId)
  check(secret.isNotBlank()){"Укажите ключ ${service.title} в настройках поиска"}
  put(checkNotNull(service.env),secret)
 }
}

internal fun searchName(provider:String):String=when(provider){
 "codex"->"ChatGPT";"openai"->"OpenAI API";"gemini"->"Gemini";"anthropic"->"Claude";"xai"->"xAI"
 "openrouter"->"OpenRouter";"kimi"->"Kimi Code";"zai"->"Z.ai";"deepseek"->"DeepSeek";"hackernews"->"Hacker News"
 else->SearchService.entries.find{it.id==provider}?.title.orEmpty()
}
