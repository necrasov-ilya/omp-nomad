package dev.nksv.omp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class WebSearchTest{
 private val chat=Model("oauth-openai-codex","gpt-6-luna","GPT")
 private val api=chat.copy(source="openai")
 private val auto=SearchChoice(SearchService.Auto)
 private fun config(route:SearchRoute?)=Access(true,Approval.Manual,true,false,route).overlay("work",chat.runtimeKey)

 private val connected=setOf(chat.source,api.source,"opencode-go","opencode-zen")
 private val sub=SearchChoice(SearchService.ModelAccount,source=chat.source)

 @Test fun explicitChatGptKeepsOpenCodeForTheChatAndOtherRoles(){
  val restored=SearchChoice.read(sub.encode())
  for(source in listOf("opencode-go","opencode-zen")){
   val model=Model(source,"glm-5.3","GLM")
   val route=checkNotNull(restored.resolve(model,connected))
   check(route.title=="ChatGPT"&&route.selector=="openai-codex/gpt-6-luna")
   check("--offline" !in route.networkArgs&&"--no-judge" in route.networkArgs)
   check(sessionLogin(model,route)==loginBySource.getValue(chat.source))
   check(sessionKeys(vendor(source),route){check(it==source);"go"}==mapOf("OPENCODE_API_KEY" to "go"))
   val access=Access(false,Approval.Manual,false,false,route)
   val cfg=access.overlay("work",model.runtimeKey)
   check("web_search" in access.tools(emptyList())&&"task" !in access.tools(emptyList()))
   val roles=cfg.getJSONObject("modelRoles")
   check(roles.getString("web")==route.selector)
   for(name in listOf("task","smol","slow","judge"))check(roles.getString(name)==model.runtimeKey)
   check(cfg.getJSONObject("retry").getJSONObject("fallbackChains").getJSONArray("web").length()==0)
   check(!cfg.getJSONObject("providers").getBoolean("webKeyless"))
   check(sessionLogin(model,auto.resolve(model,connected))==null)
  }
 }

 @Test fun chatGptCannotBeReplacedByApiBillingOrAnotherLogin(){
  check(sub.resolve(api,connected-chat.source)==null)
  check(sub.resolve(api,connected)?.selector=="openai-codex/gpt-6-luna")
  check(sub.resolve(null,connected)?.selector=="openai-codex/gpt-6-luna")
  val active=checkNotNull(sub.resolve(chat,connected))
  check(active.selector=="web/hosted"&&"--offline" in active.networkArgs)
  check(sessionKeys(vendor(chat.source),active){error("OAuth must not read an API key")}.isEmpty())
  check(auto.resolve(chat,connected)?.selector=="web/hosted")
  val other=checkNotNull(auto.resolve(api,connected))
  check(other.selector=="web/exa"&&other.keyless&&"--offline" !in other.networkArgs)
  check(sessionKeys(vendor("openai"),other){check(it=="openai");"model"}==mapOf("OPENAI_API_KEY" to "model"))
  val claude=Model("oauth-anthropic","claude-haiku-4-5","Claude")
  check(sub.resolve(claude,connected+claude.source)==null)
  check(runCatching{sessionLogin(claude,active)}.isFailure)
  val paid=SearchChoice(SearchService.ModelAccount,source="anthropic")
  check(paid.resolve(claude,setOf(claude.source,paid.source))==null)
  check(sub.copy(source="pocket-local").resolve(api,connected+"pocket-local")==null)
 }

 @Test fun explicitSearchApiIsIndependentOfTheChatKey(){
  val model=Model("opencode-go","deepseek-v4-pro","DeepSeek")
  val choice=SearchChoice(SearchService.ModelAccount,source="deepseek")
  val search=checkNotNull(choice.resolve(model,connected+choice.source))
  check(search.selector=="web/deepseek"&&sessionLogin(model,search)==null)
  val keys=sessionKeys(vendor(model.source),search){it}
  check(keys==mapOf("OPENCODE_API_KEY" to model.source,"DEEPSEEK_API_KEY" to "deepseek"))
  check(choice.resolve(model,connected)==null)
  check(sessionLogin(model,null)==null)
  check(sessionKeys(vendor(model.source),null){it}==mapOf("OPENCODE_API_KEY" to model.source))
 }

 @Test fun exaKeysStayOutOfPublicSearchAndCustomServerAuthorization(){
  val service=SearchService.Exa
  val stored=mapOf(service.vaultId to "exa-secret","openai" to "model-secret")
  val anonymous=SearchChoice(service).resolve(chat,connected)
  check(sessionKeys(vendor(chat.source),anonymous,stored::getValue).isEmpty())
  val readOnly=Access(false,Approval.Full,true,true,anonymous)
  val tools=readOnly.tools(emptyList())
  check("web_search" in tools&&"bash" !in tools&&"write" !in tools)
  check("web_search" !in readOnly.copy(search=null).tools(emptyList()))
  for(full in listOf(false,true)){
   val keyed=SearchChoice.read(SearchChoice(service,true,full).encode()).resolve(chat,connected)
   val cfg=config(keyed)
   check(!cfg.getJSONObject("providers").getBoolean("webKeyless"))
   check(cfg.getJSONObject("exa").getString("searchMode")==if(full)"full" else "lite")
   val env=sessionKeys(customVendor,keyed){stored[it].orEmpty()}
   check(env==mapOf("EXA_API_KEY" to "exa-secret"))
   check(sessionKeys(vendor(chat.source),keyed,stored::getValue)==env)
   check(runCatching{sessionKeys(vendor(chat.source),keyed){""}}.isFailure)
   val both=sessionKeys(vendor(api.source),keyed,stored::getValue)
   val line=Line("agent","exa-secret",listOf(Step("1","bash","model-secret","exa-secret",plan=listOf(PlanPhase("model-secret",listOf(PlanTask("exa-secret","pending")))))),note="model-secret",thoughts=listOf(Thought("exa-secret",0)))
   val history=line.redact(both.values).asJson().toString()
   check("exa-secret" !in history&&"model-secret" !in history)
  }
 }

 @Test fun pickingAServiceExcludesUnrelatedProvidersAndKeepsAgentRoles(){
  for(engine in SearchService.entries.filter{it.env!=null||it.keyless}){
   val picked=SearchChoice(engine,engine.env!=null)
   val route=SearchChoice.read(picked.encode()).resolve(chat,connected)
   val cfg=config(route)
   val roles=cfg.getJSONObject("modelRoles")
   check(roles.getString("task")==chat.runtimeKey&&roles.getString("web")=="web/${engine.id}")
   check(cfg.getJSONObject("retry").getJSONObject("fallbackChains").getJSONArray("web").length()==0)
   val keys=sessionKeys(vendor(chat.source),route){check(it==engine.vaultId);"selected-key"}
   check(keys.keys==setOfNotNull(engine.env))
  }
 }

 @Test fun journalShowsTheActualEngineAndDoesNotReportSearchFailureAsSuccess(){
  for(failed in listOf(true,false)){
   val c=Collector(Line("agent"))
   c.take(json("type" to "tool_execution_start","toolCallId" to "s","args" to json("query" to "android"),"toolName" to "web_search"))
   val details=json("response" to json("provider" to "exa"))
   if(failed)details.put("error","rate limit")
   val content=JSONArray().put(json("text" to if(failed)"Error: rate limit" else "https://developer.android.com/"))
   c.take(json("type" to "tool_execution_end","toolCallId" to "s","isError" to false,"result" to json("content" to content,"details" to details)))
   val step=Line.read(JSONObject(c.line.asJson().toString())).steps.single()
   check(step.phase==if(failed)"error" else "done")
   check("Exa" in summary(step)&&"android" in summary(step))
  }
 }
}
