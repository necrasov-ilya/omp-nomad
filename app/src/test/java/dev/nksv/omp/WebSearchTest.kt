package dev.nksv.omp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class WebSearchTest{
 private val chat=Model("oauth-openai-codex","gpt-6-luna","GPT")
 private val api=chat.copy(source="openai")
 private val auto=SearchChoice(SearchService.Auto)
 private fun config(route:SearchRoute?)=Access(true,Approval.Manual,true,false,route).overlay("work",chat.runtimeKey)

 @Test fun changingAccountsCannotBillAnApiForSubscriptionSearch(){
  val sub=SearchChoice(SearchService.ModelAccount,source=chat.source)
  val restored=SearchChoice.read(sub.encode())
  check(restored.resolve(api)==null&&restored.resolve(null)==null)
  val active=checkNotNull(restored.resolve(chat))
  check(active.selector=="web/hosted"&&"--offline" in active.networkArgs)
  check(sessionKeys(vendor(chat.source),active){error("OAuth must not read an API key")}.isEmpty())
  check(auto.resolve(chat)?.selector=="web/hosted")
  val other=checkNotNull(auto.resolve(api))
  check(other.selector=="web/exa"&&other.keyless&&"--offline" !in other.networkArgs)
  check(sessionKeys(vendor("openai"),other){check(it=="openai");"model"}==mapOf("OPENAI_API_KEY" to "model"))
  check(SearchChoice(SearchService.ModelAccount,source="openai").resolve(api.copy(id="gpt-4o"))==null)
 }

 @Test fun exaKeysStayOutOfPublicSearchAndCustomServerAuthorization(){
  val service=SearchService.Exa
  val stored=mapOf(service.vaultId to "exa-secret","openai" to "model-secret")
  val anonymous=SearchChoice(service).resolve(chat)
  check(sessionKeys(vendor(chat.source),anonymous,stored::getValue).isEmpty())
  val readOnly=Access(false,Approval.Full,true,true,anonymous)
  val tools=readOnly.tools(emptyList())
  check("web_search" in tools&&"bash" !in tools&&"write" !in tools)
  check("web_search" !in readOnly.copy(search=null).tools(emptyList()))
  for(full in listOf(false,true)){
   val keyed=SearchChoice.read(SearchChoice(service,true,full).encode()).resolve(chat)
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
   val route=SearchChoice.read(picked.encode()).resolve(chat)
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
