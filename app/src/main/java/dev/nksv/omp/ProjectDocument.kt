package dev.nksv.omp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal sealed interface ProjectDocument {
 object Pdf:ProjectDocument
 data class Book(val blocks:List<DocBlock>):ProjectDocument
 data class Picture(val bitmap:Bitmap):ProjectDocument
 data class Source(val text:String,val format:String):ProjectDocument
}

internal val imageExtensions=setOf("jpg","jpeg","png","webp","gif","bmp","heic","avif")
private val office=setOf("doc","docx","xlsx","pptx","odt")
internal fun fileIcon(extension:String)=when(extension.lowercase()){
 in imageExtensions,"svg"->R.drawable.ic_image
 in office,"pdf","txt","md","markdown","csv","tsv"->R.drawable.ic_file_text
 "htm","html"->R.drawable.ic_globe
 else->R.drawable.ic_file_code_2
}

internal fun readDocument(dir:File,file:File):ProjectDocument{
 check(safeProjectEntry(dir,file)){"Файл недоступен. Проверьте папку проекта."}
 val ext=file.extension.lowercase()
 if(ext=="pdf")return ProjectDocument.Pdf
 val size=file.length()
 check(size>0){"Файл пуст"}
 check(size<=MaxFileBytes){"Файл больше $MaxFileMiB МБ. Сохраните копию для просмотра."}
 fun stream()=Files.newInputStream(file.toPath(),NOFOLLOW_LINKS)
 if(ext in imageExtensions){
  val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
  stream().use{BitmapFactory.decodeStream(it,null,options)}
  check(options.outWidth>0&&options.outHeight>0){"Не удалось прочитать изображение"}
  options.inJustDecodeBounds=false
  options.inSampleSize=1
  while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize>3072)options.inSampleSize*=2
  val picture=stream().use{BitmapFactory.decodeStream(it,null,options)}?:error("Не удалось открыть изображение")
  return ProjectDocument.Picture(picture)
 }
 return stream().buffered().use{input->
  when{
   ext=="doc"&&input.looksLikeHtml()->ProjectDocument.Source(readProjectText(input,size),"html")
   ext=="doc"->ProjectDocument.Book(readLegacyWord(input))
   ext in office->ProjectDocument.Book(readOfficeXml(ext,input))
   else->{
    val body=readProjectText(input,size)
    when(ext){
     "csv","tsv"->ProjectDocument.Book(listOf(DocBlock.Table(readDelimited(body,ext=="tsv"))))
     "html","htm"->ProjectDocument.Source(body,"html")
     "svg"->ProjectDocument.Source(body,"svg")
     "md","markdown"->ProjectDocument.Source(body,"markdown")
     else->ProjectDocument.Source(body,"текст")
    }
   }
  }
 }
}

private fun InputStream.looksLikeHtml():Boolean{
 mark(256)
 val bytes=ByteArray(256)
 val count=read(bytes)
 reset()
 val start=String(bytes,0,count.coerceAtLeast(0),Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
 return start.startsWith("<html",true)||start.startsWith("<!doctype html",true)
}

private fun readProjectText(input:InputStream,size:Long):String{
 check(size<=2*1024*1024){"Текст больше 2 МБ. Сохраните копию, чтобы открыть файл целиком."}
 val raw=ByteArray(size.toInt())
 DataInputStream(input).readFully(raw)
 val bom=raw.size>=2&&((raw[0]==(-1).toByte()&&raw[1]==(-2).toByte())||(raw[0]==(-2).toByte()&&raw[1]==(-1).toByte()))
 check(bom||raw.none{it==0.toByte()}){"Этот формат нельзя показать. Сохраните копию и откройте её в другом приложении."}
 return if(bom)String(raw,Charsets.UTF_16) else String(raw,Charsets.UTF_8).removePrefix("\uFEFF")
}

// Quoted delimiters, newlines and escaped quotes are part of the same cell.
internal fun readDelimited(text:String,tsv:Boolean):List<List<String>>{
 val sep=if(tsv)'\t' else {
  var quoted=false
  var commas=0;var semis=0
  for(c in text)when{
   c=='"'->quoted=!quoted
   quoted->continue
   c=='\r'||c=='\n'->break
   c==','->commas++
   c==';'->semis++
  }
  if(semis>commas)';' else ','
 }
 val rows=mutableListOf<List<String>>()
 var row=mutableListOf<String>()
 var count=0
 val field=StringBuilder()
 fun finish(last:Boolean){
  check(row.size<128&&++count<=50000){"Таблица слишком велика для просмотра. Сохраните копию."}
  row.add(field.toString());field.clear()
  if(last){rows.add(row);row=mutableListOf()}
 }
 var i=0
 var quoted=false
 while(i<text.length){
  val c=text[i++]
  when{
   c=='"'&&quoted&&text.getOrNull(i)=='"'->{field.append('"');i++}
   c=='"'&&(quoted||field.isEmpty())->quoted=!quoted
   quoted->field.append(c)
   c==sep->finish(false)
   c=='\n'||c=='\r'->{finish(true);if(c=='\r'&&text.getOrNull(i)=='\n')i++}
   else->field.append(c)
  }
 }
 check(!quoted){"В таблице не закрыты кавычки"}
 if(field.isNotEmpty()||row.isNotEmpty())finish(true)
 check(rows.isNotEmpty()){"Таблица пуста"}
 return rows
}
