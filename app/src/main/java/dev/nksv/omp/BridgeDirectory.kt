package dev.nksv.omp

import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID

internal data class SavedRoom(val sessionId:String,val title:String,val project:String,val model:String,val busy:Boolean)
internal data class ComputerCatalog(val rooms:List<BridgeRoom>,val history:List<SavedRoom>,val project:String,val canCreate:Boolean)
internal data class ComputerState(val catalog:ComputerCatalog?=null,val error:String="",val checked:Long=0,val refreshing:Boolean=false)
private val uuidPattern=Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

internal fun catalog(answer:JSONObject):ComputerCatalog{
 val rooms=bridgeRooms(answer).sortedByDescending{it.access=="control"}.distinctBy{it.sessionId}
 val live=rooms.mapTo(hashSetOf()){it.sessionId}
 val history=answer.optJSONArray("history")
 val rows=List(history?.length()?:0){i->
  val row=history!!.getJSONObject(i)
  val id=row.getString("sessionId")
  require(uuidPattern.matches(id))
  SavedRoom(id,row.getString("title").label(128),row.getString("project").label(128),
   row.getString("model").label(128),row.getBoolean("busy"))
 }.filterNot{it.sessionId in live}.distinctBy{it.sessionId}
 return ComputerCatalog(rooms,rows,answer.optString("project").label(128),answer.optBoolean("canCreate"))
}

// The directory belongs to Pocket, not to an AnimatedContent destination.
// Navigating back and forth reuses it. Never cache room access links here.
internal class BridgeDirectory(
 private val clock:()->Long=SystemClock::elapsedRealtime,
 private val query:suspend(BridgePair,JSONObject)->JSONObject={pc,body->BridgeClient.exchange(pc,body){it}}
){
 private val locks=mutableMapOf<String,Mutex>()
 private val state=mutableStateMapOf<String,ComputerState>()
 operator fun get(pc:BridgePair)=state[pc.id]?:ComputerState()
 fun forget(id:String){locks.remove(id);state.remove(id)}
 fun invalidate(id:String){state[id]?.let{state[id]=it.copy(checked=-60000)}}
 suspend fun refresh(pc:BridgePair,force:Boolean=false):ComputerCatalog{
  val gate=locks.getOrPut(pc.id){Mutex()}
  return gate.withLock{
   if(locks[pc.id]!==gate)throw BridgeFailure("denied")
   val previous=get(pc)
   if(!force){
    if(previous.error!=""&&clock()-previous.checked<4000)throw BridgeFailure(previous.error)
    if(previous.error==""&&clock()-previous.checked<30000)previous.catalog?.let{return@withLock it}
   }
   state[pc.id]=previous.copy(refreshing=true)
   try{
    val next=try{catalog(query(pc,json("op" to "list")))}catch(e:IllegalArgumentException){throw BridgeFailure("invalid")}
     catch(e:org.json.JSONException){throw BridgeFailure("invalid")}
    if(locks[pc.id]!==gate)throw BridgeFailure("denied")
    state[pc.id]=ComputerState(next,checked=clock())
    next
   }catch(e:BridgeFailure){
    if(locks[pc.id]===gate)state[pc.id]=previous.copy(error=e.code,checked=clock(),refreshing=false)
    throw e
   }finally{
    if(locks[pc.id]===gate&&get(pc).refreshing)state[pc.id]=previous
   }
  }
 }
 suspend fun launch(pc:BridgePair,resume:String?=null):BridgeRoom{
  if(resume!=null&&!uuidPattern.matches(resume))throw BridgeFailure("invalid")
  val body=json("op" to if(resume==null)"create" else "resume","sessionId" to (resume?:UUID.randomUUID().toString()),
   "at" to System.currentTimeMillis()/1000)
  val result=query(pc,body)
  val target=result.optString("sessionId")
  if(!uuidPattern.matches(target)||resume!=null&&target!=resume)throw BridgeFailure("invalid")
  invalidate(pc.id)
  // Creating is never retried. Wait for the new host to publish its room.
  val until=clock()+35000
  for(i in 0..14){
   delay(minOf(1800L,350L+i*300L))
   val fresh=refresh(pc,true)
   fresh.rooms.firstOrNull{it.sessionId==target}?.let{return it}
   if(clock()>=until)break
  }
  throw BridgeFailure("starting")
 }
 suspend fun resolve(pc:BridgePair,sessionId:String,allowResume:Boolean=false,force:Boolean=false):String{
  val entries=refresh(pc,force)
  val room=entries.rooms.find{it.sessionId==sessionId}
  if(room!=null){
   try{return bridgeLink(query(pc,room.request()),room)}
   catch(e:BridgeFailure){if(e.code!="stale"&&e.code!="denied"||force)throw e}
  }
  if(!force)return resolve(pc,sessionId,allowResume,true)
  val saved=entries.history.find{it.sessionId==sessionId}?:throw BridgeFailure("unavailable")
  if(saved.busy)throw BridgeFailure("occupied")
  if(!allowResume)throw BridgeFailure("asleep")
  val fresh=launch(pc,sessionId)
  return bridgeLink(query(pc,fresh.request()),fresh)
 }
}
