package dev.nksv.omp

import org.json.JSONArray
import org.junit.Test
import java.io.File

class ProviderCatalogTest {
 private val env=mapOf("nanogpt" to "NANO_GPT_API_KEY","chutes" to "CHUTES_API_KEY","venice" to "VENICE_API_KEY",
  "deepinfra" to "DEEPINFRA_API_KEY","together" to "TOGETHER_API_KEY")

 @Test fun nativeConnectionsKeepSeparateKeysEvenWithChatGptSearch(){
  val profile="oauth-openai-codex"
  val choice=SearchChoice(SearchService.ModelAccount,source=profile)
  for((source,key) in env){
   val v=vendor(source)
   check(v.id==source&&v.keyPage?.startsWith("https://")==true)
   val m=Model(source,"owner/model","Model")
   val web=checkNotNull(choice.resolve(m,env.keys+profile))
   check(sessionKeys(v,web){check(it==source);"key-$source"}==mapOf(key to "key-$source"))
   check(sessionLogin(m,web)==loginBySource.getValue(profile))
   check(runCatching{sessionKeys(v,null){""}}.isFailure)
   check(m.runtimeKey=="$source/owner/model")
   check(!m.copy(id="gpt-example").supportsFast)
  }
 }

 @Test fun endpointsPreserveNativeModelsAndNeverIncludeKeys(){
  fun config(v:Vendor,authenticated:Boolean=true)=Connection(v,Model(v.id,"id","Example"),"inherit",
   if(authenticated)mapOf(v.env to "secret") else emptyMap(),Access(false,Approval.Manual,false,false),
   "https://local.example/v1",listOf("id"),AgentOptions(emptyList(),emptyList())).providerConfig()
  for((id,url) in mapOf("nanogpt" to "https://api.nano-gpt.com/api/v1","together" to "https://api.together.ai/v1")){
   val cfg=checkNotNull(config(vendor(id)))
   check(cfg.length()==1&&cfg.getString("baseUrl")==url)
  }
  for(id in listOf("venice","deepinfra","chutes","openai"))check(config(vendor(id))==null)
  val local=checkNotNull(config(customVendor))
  check(local.getString("apiKey")==customVendor.env&&local.getBoolean("authHeader"))
  check(local.getJSONArray("models").getJSONObject(0).getString("id")=="id")
  check(!local.toString().contains("secret"))
  check(config(customVendor,false)?.getString("auth")=="none")
 }

 @Test fun bundledChatCatalogIsUnambiguousAndPreservesCapabilities(){
  val rows=JSONArray(File("src/main/assets/catalog.json").readText()).readModels()
  check(rows.distinctBy{it.key}.size==rows.size)
  for(source in env.keys){
   val entries=rows.filter{it.source==source}
   check(entries.isNotEmpty())
   check(entries.distinctBy{it.id.lowercase()}.size==entries.size)
   check(entries.distinctBy{it.name.lowercase()}.size==entries.size)
   check(entries.all{it.context>0&&it.name.isNotBlank()&&':' !in it.id&&it.thinking.all{level->level in levels}})
   check(entries.none{it.id.startsWith("e2ee-")})
  }
  val glm=rows.single{it.key=="nanogpt/z-ai/glm-5.3"}
  check("high" in glm.efforts&&glm.context>=128000)
  check(rows.single{it.key=="nanogpt/minimax/minimax-m3.1-flash"}.vision)
 }

 @Test fun proFiltersOnlyKnownNanoModelsAndNeverImportsSelectors(){
  val keep=Model("nanogpt","org/free","Test")
  val paid=Model("nanogpt","org/paid","Paid")
  val other=paid.copy(source="openrouter")
  val all=listOf(keep,paid,other)
  val ids=readNanoProIds("""{"data":[{"id":"org/free"},{"id":"org/free"},{"id":"org/paid","available":false},
   {"id":"unknown/model"},{"id":null},null,{"id":42}]}""".byteInputStream())
  check(ids==setOf("org/free","unknown/model"))
  check(all.withNanoFilter(ids)==listOf(keep,other))
  check(all.withNanoFilter(null)===all)
  check(all.withNanoFilter(emptySet())==listOf(other))
  check(runCatching{readNanoProIds("{}".byteInputStream())}.isFailure)
  check(runCatching{readNanoProIds(ByteArray(4*1024*1024+1).inputStream())}.exceptionOrNull() is IllegalStateException)
 }
}
