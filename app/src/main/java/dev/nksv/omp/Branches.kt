package dev.nksv.omp

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Writer
import java.nio.file.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.time.format.DateTimeFormatterBuilder

// The selected answer identifies the fork in the parent. Regeneration backs up one
// user request, then sends it through the ordinary attachment and approval paths.
internal data class ForkRequest(val origin:String,val source:ThreadData,val child:ThreadData,val retry:Line?)

internal fun ThreadData.branch(origin:String,at:Line,regenerate:Boolean):ForkRequest?{
 val index=lines.indexOfFirst{it.id==at.id}
 if(index<0||running)return null
 val end=if(regenerate){
  if(at.who!="agent")return null
  lines.subList(0,index).indexOfLast{it.who=="user"}.takeIf{it>=0}?:return null
 }else index+1
 val child=ThreadData(title=bi("Ветка · ","Branch · ")+pretty.removePrefix(bi("Ветка · ","Branch · ")),lines=lines.take(end),projectId=projectId,
  model=model,level=level,parentId=id,forkAt=at.id,inherited=end,sharedFolder=workspaceId.takeIf{projectId==null})
 return ForkRequest(origin,this,child,if(regenerate)lines[end] else null)
}

// Keep OMP's per-turn directives out of the editor and display text. A native
// fork must compare against the original RPC message, including these words.
internal fun promptBody(text:String,files:List<Attachment>,orchestrated:Boolean=false):String{
 val body=if(files.isEmpty())text else text+bi("\n\nФайлы проекта в рабочей папке\n","\n\nProject files in the working directory\n")+files.joinToString("\n"){"• "+it.name}
 return if(orchestrated)"${MagicWord.Delegate.word} ${MagicWord.Deep.word}\n$body" else body
}

private fun Line.promptText()=requestParts().let{(text,files)->promptBody(text,files,orchestrated)}
private fun JSONObject.promptText()=optJSONArray("content")?.objects{it}
 ?.filter{it.optString("type")=="text"}?.joinToString("\n"){it.optString("text")}?:optString("content")
private fun JSONObject.answerText():String{
 if(optJSONArray("content")==null)return optString("content")
 // Apply the same rules as the chat for narration, thinking and tool calls.
 val collector=Collector(Line("agent"))
 collector.take(json("type" to "message_end","message" to this))
 return collector.line.body
}

// OMP 19.8 persists an optional fixed-width title record, then a v3 header and
// one JSON object per event. Preserve native image blocks, tool calls/results and
// compactions verbatim. Match every visible turn in order and stop at the exact
// answer. A journal may end before its last reply or already contain later events.
private fun ForkRequest.copyPrefix(sourceFile:File,out:Writer,stamp:String):Boolean{
 var next=0
 var header=false
 Files.newInputStream(sourceFile.toPath(),NOFOLLOW_LINKS).reader().use{stream->
  val reader=RpcLines(stream,8*1024*1024)
  while(next<child.lines.size){
   val raw=reader.next()?:break
   val entry=JSONObject(raw)
   when(entry.getString("type")){
    "title"->if(!header)continue
    "session"->{
     if(header||entry.getString("id")!=source.id||entry.optInt("version")!=3)return false
     header=true
     entry.put("id",child.id).put("timestamp",stamp).put("parentSession",source.id).put("forkTrigger","fork")
     out.appendLine(entry.toString())
     continue
    }
    "message"->{
     val message=entry.getJSONObject("message")
     val expected=child.lines[next]
     when(message.optString("role")){
      "user"->{
       if(expected.who!="user"||message.promptText().trim()!=expected.promptText().trim())return false
       next++
      }
      "assistant"->{
       if(expected.who!="agent")return false
       val text=message.answerText()
       if(text.isNotBlank()&&message.optString("stopReason")!="error"){
        if(text.trim()!=expected.body.trim())return false
        next++
       }
      }
      "toolResult"->if(expected.who=="agent"&&expected.body.isBlank()&&
       expected.steps.lastOrNull()?.id==message.optString("toolCallId"))next++
     }
    }
   }
   if(!header)return false
   out.appendLine(raw)
  }
 }
 return header&&next==child.lines.size
}

// Older archives, interrupted writes and local slash commands can leave no
// unambiguous transcript. Seed a fresh v3 journal with just the visible prefix.
// Never replay a command, inject past messages as instructions or include a later turn.
private fun ForkRequest.writeHistory(out:Writer,stamp:String){
 out.appendLine(json("type" to "session","version" to 3,"id" to child.id,"timestamp" to stamp,"cwd" to "/work",
  "parentSession" to source.id,"forkTrigger" to "fork").toString())
 var parent:Any=JSONObject.NULL
 for(line in child.lines){
  val user=line.who=="user"
  val text=if(user)line.promptText() else line.body
  if(text.isBlank()||user&&line.note.isNotBlank())continue
  val content=JSONArray().put(json("type" to "text","text" to text))
  val msg=json("role" to if(user)"user" else "assistant","content" to content,"timestamp" to child.time)
  if(!user){
   val cost=json("input" to 0,"output" to 0,"cacheRead" to 0,"cacheWrite" to 0,"total" to 0)
   val usage=json("input" to 0,"output" to 0,"cacheRead" to 0,"cacheWrite" to 0,"totalTokens" to 0,"cost" to cost)
   msg.put("api","openai-completions").put("provider","pocket").put("model",line.model.ifBlank{"history"})
    .put("stopReason","stop").put("usage",usage)
  }
  val id=uuid()
  out.appendLine(json("type" to "message","id" to id,"parentId" to parent,"timestamp" to stamp,"message" to msg).toString())
  parent=id
 }
}

// OMP keeps local:// spills beside the journal, under its basename. Never follow
// agent-created links or copy executable devices, pipes, indexes or session locks.
private fun copyArtifacts(from:Path,to:Path){
 if(!Files.isDirectory(from,NOFOLLOW_LINKS))return
 Files.walkFileTree(from,object:SimpleFileVisitor<Path>(){
  override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
   Files.createDirectory(to.resolve(from.relativize(dir)))
   return FileVisitResult.CONTINUE
  }
  override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
   if(attrs.isRegularFile)Files.newInputStream(file,NOFOLLOW_LINKS).use{Files.copy(it,to.resolve(from.relativize(file)))}
   return FileVisitResult.CONTINUE
  }
 })
}

// Publish independently of the source. The UI archive is written only after the
// session is complete, so an interrupted copy cannot open as a fresh conversation.
internal fun ForkRequest.createSession(chats:File):Boolean{
 if(child.lines.isEmpty())return true
 chats.mkdirs()
 check(!Files.isSymbolicLink(chats.toPath()))
 val sourceDir=File(chats,source.id)
 check(!Files.isSymbolicLink(sourceDir.toPath()))
 val file=sourceDir.listFiles()?.singleOrNull{it.name.endsWith("_${source.id}.jsonl")&&Files.isRegularFile(it.toPath(),NOFOLLOW_LINKS)}
 val stamp=DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(Instant.ofEpochMilli(child.time))
 val folder=File(chats,child.id)
 check(folder.mkdir())
 try{
  val dest=File(folder,stamp.replace(':','-').replace('.','-')+"_"+child.id+".jsonl")
  val native=file!=null&&try{dest.bufferedWriter().use{copyPrefix(file,it,stamp)}}
   catch(_:org.json.JSONException){false}
  if(native)copyArtifacts(File(sourceDir,file!!.nameWithoutExtension).toPath(),File(folder,dest.nameWithoutExtension).toPath())
  else dest.bufferedWriter().use{writeHistory(it,stamp)}
  return native
 }catch(e:Exception){erase(folder);throw e}
}
