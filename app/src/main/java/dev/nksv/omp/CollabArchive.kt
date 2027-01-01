package dev.nksv.omp

import android.util.AtomicFile
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal val remoteChatId=Regex("collab-[a-f0-9-]{36}")
internal data class RemoteHeader(val title:String,val model:String,val time:Long,val sessionId:String?,val computer:String?)

// Unlike local threads, a Collab snapshot has no workspace, attachment paths,
// access token, pending requests or executable commands to resume. Keep a small
// separately encrypted index so opening the drawer never loads all transcripts.
internal class CollabArchive(private val directory:File,
 private val seal:(String,ByteArray)->ByteArray,private val open:(String,ByteArray)->ByteArray){
 private fun file(id:String,part:String):AtomicFile{
  require(remoteChatId.matches(id))
  return AtomicFile(File(directory,"$id.$part"))
 }
 @Synchronized private fun write(id:String,part:String,bytes:ByteArray){
  require(bytes.size<=MAX_BYTES)
  val payload=seal("collab/$id/$part",bytes)
  val file=file(id,part)
  val out=file.startWrite()
  try{out.write(payload);file.finishWrite(out)}
  catch(e:Exception){file.failWrite(out);throw e}
 }
 @Synchronized private fun read(id:String,part:String):ByteArray{
  val file=file(id,part)
  require(file.baseFile.length()<=MAX_BYTES+28)
  return open("collab/$id/$part",file.readFully())
 }
 fun header(id:String):RemoteHeader{
  val obj=JSONObject(String(read(id,"index"),Charsets.UTF_8))
  return RemoteHeader(obj.optString("title"),obj.optString("model"),obj.optLong("time"),
   obj.opt("session") as? String,obj.opt("computer") as? String)
 }
 fun writeHeader(id:String,info:RemoteHeader)=write(id,"index",
  json("title" to info.title,"model" to info.model,"time" to info.time,
   "session" to info.sessionId,"computer" to info.computer).toString().toByteArray())
 fun writeRows(id:String,rows:List<Line>){
  // Serialize one line at a time instead of cloning an entire OMP snapshot.
  val bytes=ByteArrayOutputStream()
  GZIPOutputStream(bytes).bufferedWriter().use{out->
   rows.forEach{line->
    out.appendLine(line.asJson().toString())
    require(bytes.size()<=MAX_BYTES)
   }
  }
  write(id,"messages",bytes.toByteArray())
 }
 fun rows(id:String):List<Line> = GZIPInputStream(read(id,"messages").inputStream()).bufferedReader().useLines{lines->
  lines.map{Line.read(JSONObject(it))}.toList()
 }
 @Synchronized fun delete(id:String){deleteRows(id);file(id,"index").delete()}
 @Synchronized fun deleteRows(id:String){file(id,"messages").delete()}
 private companion object{const val MAX_BYTES=12*1024*1024}
}
