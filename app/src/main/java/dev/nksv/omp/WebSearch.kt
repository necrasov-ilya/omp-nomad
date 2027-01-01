package dev.nksv.omp

import org.json.JSONArray
import org.json.JSONObject

internal enum class SearchService(val id:String,private val titleEn:String,val keyless:Boolean=false,val env:String?=null){
 Off("off","Off"), Auto("auto","Auto"), ModelAccount("account","Connections"),
 Exa("exa","Exa",true,"EXA_API_KEY"), Duck("duckduckgo","DuckDuckGo",true),
 Parallel("parallel","Parallel",true,"PARALLEL_API_KEY"), Firecrawl("firecrawl","Firecrawl",true,"FIRECRAWL_API_KEY"),
 Brave("brave","Brave Search",env="BRAVE_API_KEY"), Tavily("tavily","Tavily",env="TAVILY_API_KEY"),
 Kagi("kagi","Kagi",env="KAGI_API_KEY");
 val title get()=when(this){
  Off->bi("Выключен",titleEn)
  Auto->bi("Авто",titleEn)
  ModelAccount->bi("Подключения",titleEn)
  else->titleEn
 }
 val vaultId get()="search.$id"
}

// OMP 19.8 expands web/hosted only on the active provider. For an independent
// connection use the catalog's grounding target, never a selector from prefs.
internal data class AccountSearch(val source:String,val selector:String,val plan:Boolean=false){
 val title get()=when(source){
  "openai"->"OpenAI API"
  "oauth-xai-oauth"->"SuperGrok"
  else->vendor(source).name
 }
 fun availableFor(model:Model?):Boolean{
  if(model==null||model.source==source)return true
  val chat=loginBySource[model.source]
  val search=loginBySource[source]
  // Each browser login has an isolated OMP profile. A single process can mount
  // one, and cannot distinguish two billing routes for the same provider ID.
  return (chat==null||search==null)&&(chat?.providerId?:model.source)!=(search?.providerId?:source)
 }
 fun route(model:Model?):SearchRoute{
  val hosted=model?.source==source&&!selector.startsWith("web/")&&
   (source!="openai"||model.id.startsWith("gpt-5")||model.id.startsWith("gpt-6"))
  return SearchRoute(title,if(hosted)"web/hosted" else selector,account=source)
 }
}

internal val searchProfiles=listOf(
 AccountSearch("oauth-openai-codex","openai-codex/gpt-6-luna",true),
 AccountSearch("oauth-anthropic","anthropic/claude-haiku-4-5",true),
 AccountSearch("oauth-google-ai-ultra","google-ai-ultra/gemini-3.5-flash-lite",true),
 AccountSearch("oauth-xai-oauth","xai-oauth/grok-4.5",true),
 AccountSearch("oauth-kimi-code-global","web/kimi",true),
 AccountSearch("oauth-kimi-code","web/kimi",true),
 AccountSearch("openai","openai/gpt-6-luna"),
 AccountSearch("anthropic","anthropic/claude-haiku-4-5"),
 AccountSearch("google","google/gemini-2.5-flash"),
 AccountSearch("xai","xai/grok-4.5"),
 AccountSearch("openrouter","openrouter/openai/gpt-5.4-mini"),
 AccountSearch("oauth-openrouter","openrouter/openai/gpt-5.4-mini"),
 AccountSearch("deepseek","web/deepseek"),
 AccountSearch("zai","web/zai")
)

internal data class SearchChoice(val service:SearchService=SearchService.Off,val useKey:Boolean=false,val full:Boolean=false,val source:String=""){
 fun encode()=json("engine" to service.id,"key" to useKey,"full" to full,"source" to source).toString()
 companion object{
  fun read(value:String?):SearchChoice{
   if(value==null)return SearchChoice()
   val j=runCatching{JSONObject(value)}.getOrNull()?:return SearchChoice()
   val service=SearchService.entries.find{it.id==j.optString("engine")}?:return SearchChoice()
   return SearchChoice(service,j.optBoolean("key"),j.optBoolean("full"),j.optString("source"))
  }
 }
 fun resolve(model:Model?,accounts:Set<String>):SearchRoute?{
  return when(service){
   SearchService.Off->null
   SearchService.Auto->searchProfiles.firstOrNull{it.plan&&it.source==model?.source&&it.source in accounts}?.route(model)
    ?:SearchRoute("Exa","web/exa",keyless=true)
   SearchService.ModelAccount->searchProfiles.firstOrNull{it.source==source&&source in accounts&&it.availableFor(model)}?.route(model)
   else->{
    val keyed=useKey||!service.keyless
    SearchRoute(service.title,"web/${service.id}",keyless=!keyed,key=service.takeIf{keyed},full=keyed&&service==SearchService.Exa&&full)
   }
  }
 }
 fun summary(model:Model?,accounts:Set<String>):String{
  val route=resolve(model,accounts)
  return when(service){
   SearchService.Off->service.title
   SearchService.Auto->bi("Авто · ${route!!.title}","Auto · ${route!!.title}")
   SearchService.ModelAccount->route?.title?:bi("Недоступно","Unavailable")
   else->if(route?.key!=null)"${service.title} · API" else service.title
  }
 }
}

class SearchRoute internal constructor(val title:String,val selector:String,val keyless:Boolean=false,internal val key:SearchService?=null,val full:Boolean=false,internal val account:String?=null){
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

// OAuth stays inside OMP. An API-key chat (including OpenCode) can use
// a single, independently selected OAuth profile for web_search.
internal fun sessionLogin(model:Model,search:SearchRoute?):LoginRoute?{
 val chat=loginBySource[model.source]
 val web=search?.account?.let{loginBySource[it]}
 check(chat==null||web==null||chat==web){bi("Выберите один профиль входа для этой задачи","Choose a single sign-in profile for this task")}
 return chat?:web
}

internal fun sessionKeys(v:Vendor,search:SearchRoute?,read:(String)->String):Map<String,String> = buildMap{
 for(id in setOfNotNull(v.id,search?.account)){
  if(id in loginBySource)continue
  val provider=vendors.first{it.id==id}
  val secret=read(id)
  if(secret.isNotEmpty())put(provider.env,secret) else check(provider==customVendor){bi("Укажите ключ ${provider.name}","Enter your ${provider.name} key")}
 }
 search?.key?.let{service->
  val secret=read(service.vaultId)
  check(secret.isNotBlank()){bi("Укажите ключ ${service.title} в настройках поиска","Add your ${service.title} key in search settings")}
  put(checkNotNull(service.env),secret)
 }
}

internal fun searchName(provider:String):String=when(provider){
 "codex"->"ChatGPT";"openai"->"OpenAI API";"gemini"->"Gemini";"anthropic"->"Claude";"xai"->"xAI"
 "openrouter"->"OpenRouter";"kimi"->"Kimi Code";"zai"->"Z.ai";"deepseek"->"DeepSeek";"hackernews"->"Hacker News"
 else->SearchService.entries.find{it.id==provider}?.title.orEmpty()
}
