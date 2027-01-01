package dev.nksv.omp

import org.json.JSONObject

/** Only display metadata from the subagent bus. Never copy a subagent session
 * path, raw transcript, unredacted input preview or its private auth state. */
data class AgentStatus(val id:String,val name:String,val task:String,val activity:String,val model:String,
 val state:String,val millis:Long){
 val active get()=state !in setOf("completed","failed","aborted","error","interrupted","cancelled")
 fun asJson()=json("id" to id,"name" to name,"task" to task,"activity" to activity,"model" to model,"state" to state,"ms" to millis)
 companion object{
  fun read(j:JSONObject,live:Boolean):AgentStatus{
   val a=AgentStatus(j.optString("id"),j.optString("name"),j.optString("task"),j.optString("activity"),
    j.optString("model"),j.optString("state"),j.optLong("ms"))
   return if(live||!a.active)a else a.copy(state="interrupted")
  }
 }
}

internal fun List<Step>.agentEvent(payload:JSONObject):List<Step>{
 val progress=payload.optJSONObject("progress")
 val id=(progress?:payload).optString("id")
 if(id.isBlank())return this
 val parent=payload.optString("parentToolCallId")
 val index=indexOfLast{it.id==parent||it.agents.any{agent->agent.id==id}}.takeIf{it>=0}
  ?:indexOfLast{it.name=="task"&&it.phase=="run"}.takeIf{it>=0}?:return this
 val step=get(index)
 val old=step.agents.find{it.id==id}
 fun String.preview()=lineSequence().firstOrNull().orEmpty().trim().take(200)
 val details=progress?:payload
 val agent=AgentStatus(id,payload.optString("agent").ifBlank{old?.name?:id}.preview(),
  details.optString("description").ifBlank{payload.optString("task")}.ifBlank{old?.task.orEmpty()}.preview(),
  details.optString("stage").ifBlank{details.optString("lastIntent")}.ifBlank{details.optJSONObject("currentTool")?.optString("name").orEmpty()}
   .ifBlank{old?.activity.orEmpty()}.preview(),
  details.optString("resolvedModelIdentity").ifBlank{details.optString("resolvedModel")}.ifBlank{old?.model.orEmpty()}.preview(),
  details.optString("status").ifBlank{old?.state?:"started"},details.optLong("durationMs",old?.millis?:0L))
 val updated=if(old==null)step.agents+agent else step.agents.map{if(it.id==id)agent else it}
 return toMutableList().apply{set(index,step.copy(agents=updated))}
}
