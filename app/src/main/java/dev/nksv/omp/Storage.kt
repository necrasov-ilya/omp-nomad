package dev.nksv.omp

import java.io.File
import java.io.IOException
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

internal const val CacheMbKey="storage.limitMb"
internal const val CacheDaysKey="storage.days"
internal val cacheLimits=listOf(512,1024,2048,5120,10240,0)
internal val cacheAges=listOf(3,7,14,30,0)

private fun File.regularFiles(visit:(File,Long,Long)->Unit){
 // Walk without following symlinks, including symlinks to other app-owned data.
 if(!Files.exists(toPath(),LinkOption.NOFOLLOW_LINKS))return
 try{
  Files.walkFileTree(toPath(),object:SimpleFileVisitor<Path>(){
   override fun visitFile(path:Path,attrs:BasicFileAttributes):FileVisitResult{
    if(attrs.isRegularFile)visit(path.toFile(),attrs.size(),attrs.lastModifiedTime().toMillis())
    return FileVisitResult.CONTINUE
   }
   override fun visitFileFailed(path:Path,exc:IOException)=FileVisitResult.CONTINUE
  })
 }catch(_:IOException){/* A background job may have removed the entry. */}
}

internal fun storageSize(root:File):Long{
 var total=0L
 root.regularFiles{_,size,_->total+=size}
 return total
}

private data class Entry(val file:File,val size:Long,val modified:Long)

// No project, conversation or voice file can enter this list. Each cache is its
// own root. Never follow a symlink introduced between measurement and deletion.
internal fun evictCache(root:File,maxBytes:Long,olderThan:Long):Long{
 if(maxBytes==Long.MAX_VALUE&&olderThan<=0)return 0
 val files=ArrayList<Entry>()
 var bytes=0L
 root.regularFiles{f,size,mtime->files+=Entry(f,size,mtime);bytes+=size}
 var reclaimed=0L
 for(entry in files.sortedBy{it.modified}){
  if(bytes<=maxBytes&&entry.modified>=olderThan)break
  if(safeProjectEntry(root,entry.file)&&entry.file.lastModified()==entry.modified&&entry.file.delete()){
   bytes-=entry.size
   reclaimed+=entry.size
  }
 }
 return reclaimed
}

internal fun PocketRuntime.trimCaches(){
 val prefs=ctx.getSharedPreferences("prefs",android.content.Context.MODE_PRIVATE)
 val limit=prefs.getInt(CacheMbKey,1024).toLong()
 val age=prefs.getInt(CacheDaysKey,30)
 val cutoff=if(age>0)System.currentTimeMillis()-TimeUnit.DAYS.toMillis(age.toLong()) else 0
 evictCache(toolCaches,if(limit<=0)Long.MAX_VALUE else limit*1024*1024,cutoff)
}

internal enum class StorageGroup(val ru:String,val en:String,val purgeable:Boolean=false){
 System("Среда OMP","OMP environment"),
 Tools("Инструменты","Tools"),
 Projects("Файлы проектов","Project files"),
 Chats("История чатов","Chat history"),
 Sources("Вложения и источники","Attachments and sources"),
 Output("Файлы диалогов","Chat files"),
 Voice("Голосовые модели","Voice models"),
 Cache("Кеш pip и npm","pip & npm cache",true),
 Temp("Временные файлы","Temporary files",true);
 val label get()=bi(ru,en)
}

private fun PocketRuntime.cacheRoots(group:StorageGroup):List<File> = when(group){
 StorageGroup.Cache->listOf(toolCaches)
 StorageGroup.Temp->listOf(downloads,File(ctx.cacheDir,"chat-exports"))
 else->emptyList()
}

internal fun PocketRuntime.clearCaches(selected:Set<StorageGroup>):Long =
 selected.filter{it.purgeable}.flatMap(::cacheRoots).sumOf{evictCache(it,0,Long.MAX_VALUE)}

internal data class StorageRow(val name:String,val bytes:Long,val owner:String)
internal data class StorageInfo(
 val groups:Map<StorageGroup,Long>,val free:Long,val projects:List<StorageRow>,
 val chats:List<StorageRow>,val files:List<StorageRow>,val packages:Map<String,Long>
){
 val total=groups.values.sum()
 // These are disjoint slices. Detail screens still use the original categories.
 val breakdown=groups.entries.groupBy{(group,_)->when(group){
  StorageGroup.Sources,StorageGroup.Output->StorageGroup.Projects
  StorageGroup.Tools->StorageGroup.System
  else->group
 }}.mapValues{(_,rows)->rows.sumOf{it.value}}.filterValues{it>0L}
  .toList().sortedByDescending{it.second}.toMap()
}

// Installed sizes from apk's database (including transitive dependencies).
internal fun packageSizes(root:File):Map<String,Long>{
 val db=File(root,"lib/apk/db/installed")
 if(!safeProjectEntry(root,db)||db.length()>32L*1024*1024)return emptyMap()
 val sizes=mutableMapOf<String,Long>()
 var name=""
 db.forEachLine{line->
  when{
   line.startsWith("P:")->name=line.drop(2)
   line.startsWith("I:")&&name.isNotBlank()->sizes[name]=line.drop(2).toLongOrNull()?.coerceAtLeast(0L)?:0L
   line.isBlank()->name=""
  }
 }
 return sizes
}

internal fun PocketRuntime.inventory(projects:List<Project>,chats:List<ThreadData>):StorageInfo{
 val sizes=StorageGroup.entries.associateWith{0L}.toMutableMap()
 fun add(group:StorageGroup,n:Long){sizes[group]=sizes.getValue(group)+n}
 val runtimeSize=storageSize(root)
 val packageSize=packageSizes(root)
 val base=File(root,".base-packages")
 val extras=if(safeProjectEntry(root,base)&&base.length() in 1..65536L)
  packageSize.keys-base.readLines().toSet() else installedTools.flatMap{it.names}.toSet()
 val tools=packageSize.filterKeys{it in extras}.values.sum().coerceAtMost(runtimeSize)
 add(StorageGroup.Tools,tools)
 add(StorageGroup.System,runtimeSize-tools)
 add(StorageGroup.Voice,storageSize(File(ctx.noBackupFilesDir,"tinyasr")))
 add(StorageGroup.Voice,storageSize(File(ctx.noBackupFilesDir,"tinyasr.part")))
 for(group in StorageGroup.entries.filter{it.purgeable})add(group,cacheRoots(group).sumOf(::storageSize))
 val byProject=projects.associateBy{it.id}
 val documents=chats.groupBy{it.workspaceId}.mapValues{(_,rows)->
  rows.asSequence().flatMap{it.lines.asSequence()}.flatMap{it.attachments.orEmpty().asSequence()}.map{it.name}.toSet()
 }
 val totalByWorkspace=mutableMapOf<String,Long>()
 val files=java.util.PriorityQueue<StorageRow>(compareBy{it.bytes})
 workspace.regularFiles{file,n,_->
  val path=file.relativeTo(workspace).path
  val owner=path.substringBefore('/')
  val relative=path.substringAfter('/')
  val bucket=when{
   relative.startsWith("$SourceFolder/")||relative in documents[owner].orEmpty()->StorageGroup.Sources
   owner in byProject->StorageGroup.Projects
   else->StorageGroup.Output
  }
  add(bucket,n)
  totalByWorkspace[owner]=(totalByWorkspace[owner]?:0L)+n
  if(files.size<250||files.element().bytes<n){
   files.add(StorageRow(relative,n,owner))
   if(files.size>250)files.remove()
  }
 }
 val history=mutableMapOf<String,Long>()
 File(ctx.noBackupFilesDir,"collab").regularFiles{file,n,_->
  val id=file.name.substringBefore('.')
  history[id]=(history[id]?:0L)+n
  add(StorageGroup.Chats,n)
 }
 File(ctx.filesDir,"messages").regularFiles{file,n,_->
  val id=file.name.substringBefore('.')
  history[id]=(history[id]?:0L)+n
  add(StorageGroup.Chats,n)
 }
 user.regularFiles{file,n,_->
  val relative=file.relativeTo(user).path
  val id=relative.substringAfter('/').substringBefore('/')
  if(relative.startsWith("chats/")){
   history[id]=(history[id]?:0L)+n
   add(StorageGroup.Chats,n)
  }else if(relative.startsWith("memory/")&&id in byProject){
   totalByWorkspace[id]=(totalByWorkspace[id]?:0L)+n
   add(StorageGroup.Projects,n)
  }else add(StorageGroup.Chats,n)
 }
 return StorageInfo(sizes,ctx.filesDir.usableSpace,
  projects.map{StorageRow(it.name,totalByWorkspace[it.id]?:0L,it.id)}.sortedByDescending{it.bytes},
  chats.map{StorageRow(it.pretty,history[it.id]?:0L,it.id)}.sortedByDescending{it.bytes},
  files.sortedByDescending{it.bytes},packageSize)
}
