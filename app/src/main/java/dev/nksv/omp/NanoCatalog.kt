package dev.nksv.omp

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val NanoProKey="nanogpt.proModels"
private const val NanoListLimit=4*1024*1024

// The public Pro inventory is a selection filter. Billing is controlled by the key
// in NanoGPT. Never send it here, and never turn the response into an OMP selector.
internal fun List<Model>.withNanoFilter(allowed:Set<String>?):List<Model> =
 if(allowed==null)this else filter{it.source!="nanogpt"||it.id in allowed}

internal fun readNanoProIds(input:InputStream):Set<String>{
 val buffer=ByteArray(8192)
 val bytes=ByteArrayOutputStream()
 val start=System.nanoTime()
 while(true){
  val size=input.read(buffer)
  if(size<0)break
  check(bytes.size()+size<=NanoListLimit&&System.nanoTime()-start<15_000_000_000L)
  bytes.write(buffer,0,size)
 }
 val data=JSONObject(bytes.toString("UTF-8")).getJSONArray("data")
 return buildSet{
  for(i in 0 until data.length()){
   val row=data.optJSONObject(i)?:continue
   val id=row.opt("id") as? String?:continue
   if(id.isNotBlank()&&row.optBoolean("available",true))add(id)
  }
 }
}

internal fun loadNanoProIds(catalog:List<Model>):Set<String>{
 val ids=try{
  val connection=URL("https://api.nano-gpt.com/api/subscription/v1/models").openConnection() as HttpsURLConnection
  try{
   connection.instanceFollowRedirects=false
   connection.useCaches=false
   connection.connectTimeout=8000
   connection.readTimeout=10000
   connection.setRequestProperty("Accept","application/json")
   check(connection.responseCode==200)
   connection.inputStream.use(::readNanoProIds)
  }finally{connection.disconnect()}
 }catch(_:Exception){
  error(bi("Не удалось загрузить список NanoGPT Pro. Проверьте соединение и повторите попытку.","Could not load NanoGPT Pro models. Check the connection and try again."))
 }
 return catalog.asSequence().filter{it.source=="nanogpt"&&it.id in ids}.map{it.id}.toSet().also{
  check(it.isNotEmpty()){bi("В списке Pro нет доступных моделей OMP. Попробуйте обновить список позже.","No compatible OMP models on this plan. Refresh later.")}
 }
}
