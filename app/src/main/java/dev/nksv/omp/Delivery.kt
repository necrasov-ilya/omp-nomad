package dev.nksv.omp

import org.json.JSONObject

internal enum class Delivery(val wire:String,val title:()->String){
 Steer("steer",{bi("Без очереди","Send now")}), Queue("followUp",{bi("В очередь","Queue")})
}

internal class Input(val text:String,val files:List<Attachment>,val mode:Delivery,id:String=uuid()){
 val line=Line("user",requestBody(text.trim(),files),attachments=files,id=id)
 val id get()=line.id
 fun prepare(prompt:JSONObject):JSONObject=prompt.put("id",id).put("streamingBehavior",mode.wire)
}

// The RPC acknowledges receipt immediately. Its user echo arrives later, in execution
// order (a steer can overtake a follow-up). Keep the original text and files until then.
internal class Inbox{
 private val items=linkedMapOf<String,Pair<Input,String>>()
 @Synchronized fun add(input:Input,frame:JSONObject){items[input.id]=input to frame.getString("message").trim()}
 @Synchronized fun remove(id:String)=items.remove(id)?.first
 @Synchronized fun find(id:String)=items[id]?.first
 @Synchronized fun takeUser(msg:JSONObject):Input?{
  val content=msg.optJSONArray("content")?.objects{it}
   ?.filter{it.optString("type")=="text"}?.joinToString("\n"){it.optString("text")}
   ?:msg.optString("content")
  val matches=items.values.filter{it.second==content.trim()}
  val match=matches.firstOrNull{it.first.mode==Delivery.Steer}?:matches.firstOrNull()?:return null
  return remove(match.first.id)
 }
}

internal fun ThreadData.continueWith(previous:Line,input:Input,next:Line):ThreadData {
 val hasOutput=previous.body.isNotBlank()||previous.thoughts.isNotEmpty()||previous.steps.isNotEmpty()||previous.note.isNotBlank()
 val before=if(hasOutput)lines.dropLast(1)+previous else lines.dropLast(1)
 return copy(lines=before+input.line+next,time=System.currentTimeMillis())
}

internal val Delivery.label get()=title()
