package dev.nksv.omp

import androidx.compose.runtime.snapshotFlow
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal val basePackages=listOf("bash","git","curl","libstdc++","libgcc","ripgrep","fd","jq","unzip","tree","diffutils")
internal enum class ToolSet(val title:String,val names:List<String>){
 Python("Python + pip",listOf("python3","py3-pip")),
 Node("Node.js + npm",listOf("nodejs","npm")),
 Build("GCC, G++ · Make",listOf("build-base")),
 Media("FFmpeg",listOf("ffmpeg"))
}
internal fun toolProfile(id:String):Set<ToolSet> = when(id){
 "dev"->setOf(ToolSet.Python,ToolSet.Node)
 "advanced"->ToolSet.entries.toSet()
 else->emptySet()
}

internal fun Pocket.selectToolProfile(id:String){
 val selected=toolProfile(id)
 prefs.edit().putString("tool.profile",id).apply()
 if(selected.isEmpty())return
 scope.launch{
  if(setup.active)snapshotFlow{setup}.first{!it.active}
  if(setup.ready&&prefs.getString("tool.profile",null)==id)changeTools(selected,true)
 }
}

internal fun Pocket.changeTools(selection:Set<ToolSet>,add:Boolean){
 if(!setup.ready||busy||oauth.busy||engine.updates.busy||engine.packagesBusy)return
 val changes=if(add)selection-engine.installedTools else selection.intersect(engine.installedTools)
 if(changes.isEmpty())return
 runtime.drop()
 engine.packageError=""
 engine.packagesBusy=true
 scope.launch{
  try{
   withContext(Dispatchers.IO){engine.modifyTools(changes,add)}
  }catch(e:CancellationException){throw e}
  catch(e:Exception){engine.packageError=e.message?:bi("Ошибка установки","Installation failed")}
  finally{engine.packagesBusy=false}
 }
}

// Only fixed package names ever cross the process boundary. libapk verifies
// indices and packages against the Alpine keys in the pinned minirootfs.
internal fun runApk(process:Process){
 val log=StringBuffer()
 val reader=thread(isDaemon=true){
  runCatching{
   process.inputStream.bufferedReader().useLines{lines->lines.forEach{
    log.append(it.takeLast(400)).append('\n')
    if(log.length>2400)log.delete(0,1200)
   }}
  }
 }
 try{
  process.outputStream.close()
  check(process.waitFor(15,TimeUnit.MINUTES)){bi("Установка заняла слишком много времени","Package installation timed out")}
  reader.join(2000)
  check(process.exitValue()==0){log.toString().takeLast(650).ifBlank{"apk · ${process.exitValue()}"}}
 }finally{
  if(process.isAlive)process.destroyForcibly()
  process.inputStream.close()
 }
}

internal fun installedToolsIn(root:File):Set<ToolSet>{
 val world=File(root,"etc/apk/world")
 if(!safeProjectEntry(root,world)||world.length()>128_000)return emptySet()
 val names=world.useLines{lines->lines.map{it.substringBefore('@').substringBefore('=').trim()}.toSet()}
 return ToolSet.entries.filter{names.containsAll(it.names)}.toSet()
}

internal fun PocketRuntime.pkgScratch(block:(File)->Unit){
 val sandbox=Files.createTempDirectory(ctx.noBackupFilesDir.toPath(),"packages-").toFile()
 try{block(sandbox)}finally{erase(sandbox)}
}
