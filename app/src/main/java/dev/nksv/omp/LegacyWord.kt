package dev.nksv.omp

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

private val DAMAGED get()=bi("Файл DOC повреждён или загружен не полностью. Скачайте его заново.","This DOC file is damaged or incomplete. Download it again.")
private val ENCRYPTED get()=bi("Файл DOC зашифрован. Сохраните копию без пароля.","This DOC file is encrypted. Save a copy without a password.")
private val TOO_LONG get()=bi("Слишком много текста для предпросмотра DOC. Разделите документ на части.","Too much text to preview this DOC file. Split it into smaller documents.")
private const val END=-2
private fun validDoc(ok:Boolean)=check(ok){DAMAGED}

// Keep the physical sectors once. A stream is just an ordered view, even for fragmented files.
private class WordStream(val size:Int,private val blocks:List<ByteBuffer>){
 private val unit=blocks.first().capacity()
 fun byte(at:Int):Int{
  validDoc(at in 0 until size)
  return blocks[at/unit].get(at%unit).toInt() and 255
 }
 fun short(at:Int)=byte(at) or (byte(at+1) shl 8)
 fun int(at:Int)=short(at) or (short(at+2) shl 16)
}

private class WordOle(input:DataInputStream){
 private val sectors=ArrayList<ByteBuffer>()
 private val fat=ArrayList<ByteBuffer>()
 private val unit:Int
 private val used:BooleanArray
 private val miniFat:List<ByteBuffer>
 private val miniStore:List<ByteBuffer>
 private val miniUsed:BooleanArray
 private data class Entry(val first:Int,val size:Int)
 private val entries=mutableMapOf<String,Entry>()

 private fun take(id:Int):ByteBuffer{
  validDoc(id in sectors.indices && !used[id])
  used[id]=true
  return sectors[id]
 }
 private fun next(map:List<ByteBuffer>,id:Int):Int{
  val block=id/(unit/4)
  validDoc(block in map.indices)
  return map[block].getInt(id*4%unit)
 }
 private fun chain(first:Int,count:Int?=null):List<ByteBuffer>{
  val result=ArrayList<ByteBuffer>()
  var id=first
  while(id!=END){
   validDoc(count==null || result.size<count)
   result.add(take(id))
   id=next(fat,id)
  }
  validDoc(count==null || result.size==count)
  return result
 }
 private fun ByteBuffer.entry(at:Int):Entry{
  val size=getInt(at+120)
  validDoc(size in 0..MaxFileBytes && getInt(at+124)==0)
  return Entry(getInt(at+116),size)
 }

 init {
  val h=ByteBuffer.allocate(512).order(LITTLE_ENDIAN)
  input.readFully(h.array())
  validDoc(h.getLong(0)==0xe11ab1a1e011cfd0uL.toLong() && h.getShort(28).toInt()==-2)
  val version=h.getShort(26).toInt()
  val shift=h.getShort(30).toInt()
  validDoc((version==3 && shift==9 || version==4 && shift==12) && h.getShort(32).toInt()==6 && h.getInt(56)==4096)
  unit=1 shl shift
  if(unit>512)input.readFully(ByteArray(unit-512))
  while(sectors.size<MaxFileBytes/unit-1){
   val block=ByteBuffer.allocate(unit).order(LITTLE_ENDIAN)
   val n=input.read(block.array())
   if(n<0)break
   input.readFully(block.array(),n,unit-n)
   sectors.add(block)
  }
  check(input.read()<0){bi("Для предпросмотра выберите DOC не больше $MaxFileMiB МБ.","Choose a DOC file up to $MaxFileMiB MB to preview.")}
  used=BooleanArray(sectors.size)

  // MS-CFB: the header holds the first 109 FAT sector IDs; the rest are in the DIFAT.
  val count=h.getInt(44)
  val extra=h.getInt(72)
  validDoc(count in 1..sectors.size && count*(unit/4)>=sectors.size && extra in 0..sectors.size)
  repeat(minOf(109,count)){fat.add(take(h.getInt(76+4*it)))}
  var id=h.getInt(68)
  repeat(extra){
   val difat=take(id)
   repeat(minOf(unit/4-1,count-fat.size)){fat.add(take(difat.getInt(4*it)))}
   id=difat.getInt(unit-4)
  }
  validDoc(fat.size==count && (extra==0 || id==END))

  val directory=chain(h.getInt(48),if(version==4)h.getInt(40) else null)
  validDoc(directory.isNotEmpty() && directory[0].get(66).toInt()==5)
  val root=directory[0].entry(0)
  // Visit only the root's sibling tree, never embedded documents or macro storages.
  val seen=BooleanArray(directory.size*(unit/128))
  val pending=ArrayDeque<Int>()
  pending.add(directory[0].getInt(76))
  while(pending.isNotEmpty()){
   val index=pending.removeLast()
   if(index==-1)continue
   validDoc(index in 1 until seen.size && !seen[index])
   seen[index]=true
   val block=directory[index/(unit/128)]
   val at=index*128%unit
   pending.add(block.getInt(at+68))
   pending.add(block.getInt(at+72))
   if(block.get(at+66).toInt()!=2)continue
   val length=block.getShort(at+64).toInt()
   validDoc(length in 2..64 && length%2==0 && block.getShort(at+length-2).toInt()==0)
   val name=String(block.array(),at,length-2,Charsets.UTF_16LE).lowercase()
   check(name!="encryptedpackage"){ENCRYPTED}
   if(name=="worddocument" || name=="0table" || name=="1table")validDoc(entries.put(name,block.entry(at))==null)
  }
  val miniCount=h.getInt(64)
  validDoc(miniCount in 0..sectors.size)
  miniFat=if(miniCount==0)emptyList() else chain(h.getInt(60),miniCount)
  miniStore=if(root.size==0)emptyList() else chain(root.first,(root.size+unit-1)/unit)
  miniUsed=BooleanArray(root.size/64)
 }

 fun stream(name:String):WordStream{
  val entry=entries[name]?:error(DAMAGED)
  validDoc(entry.size>0)
  if(entry.size>=4096)return WordStream(entry.size,chain(entry.first,(entry.size+unit-1)/unit))
  var id=entry.first
  val blocks=List((entry.size+63)/64){
   validDoc(id in miniUsed.indices && !miniUsed[id])
   miniUsed[id]=true
   val at=id*64
   id=next(miniFat,id)
   ByteBuffer.wrap(miniStore[at/unit].array(),at%unit,64).slice()
  }
  validDoc(id==END)
  return WordStream(entry.size,blocks)
 }
}

private fun alphabet(name:String)=String(ByteArray(256){it.toByte()},charset(name))
private val cyrillic by lazy{alphabet("windows-1251")}
private val western by lazy{alphabet("windows-1252")}

internal fun readLegacyWord(input:InputStream):List<DocBlock>{
 val ole=try{WordOle(DataInputStream(input))}catch(_:EOFException){error(DAMAGED)}
 val word=ole.stream("worddocument")
 check(word.short(0)==0xa5ec && word.short(2)>=0xc1){bi("Нужен DOC Word 97–2003. Пересохраните файл как DOCX.","Only Word 97–2003 DOC files are supported. Save the document as DOCX.")}
 val flags=word.short(10)
 check(flags and 0x8100==0){ENCRYPTED}
 val table=ole.stream(if(flags and 0x200!=0)"1table" else "0table")
 // The Word 97 FIB prefix is shared by subsequent binary versions: ccpText and fc/lcbClx.
 validDoc(word.short(32)==14 && word.short(62)==22 && word.short(152)>=34)
 val body=word.int(76)
 validDoc(body>=0)
 check(body<=1_000_000){TOO_LONG}
 var at=word.int(418)
 val length=word.int(422)
 validDoc(at in 0..table.size && length in 5..table.size-at)
 val end=at+length
 while(at<end && table.byte(at)==1){
  validDoc(end-at>=3)
  at+=3+table.short(at+1) // Skip formatting records (Prc).
 }
 validDoc(end-at>=5 && table.byte(at)==2)
 val bytes=table.int(at+1)
 validDoc(bytes==end-at-5 && bytes>=16 && (bytes-4)%12==0)
 val pieces=(bytes-4)/12
 val cp=at+5
 val pcd=cp+4*(pieces+1)
 validDoc(table.int(cp)==0)

 val result=ArrayList<DocBlock>()
 val line=StringBuilder()
 fun paragraph(){
  check(result.size<20_000){TOO_LONG}
  result.add(DocBlock.Paragraph(line.toString()))
  line.setLength(0)
 }
 var depth=0
 var hidden=0
 var start=0
 repeat(pieces){i->
  val stop=table.int(cp+4*(i+1))
  val fc=table.int(pcd+8*i+2)
  val compressed=fc and 0x40000000!=0
  val width=if(compressed)1 else 2
  var pos=if(compressed)(fc and 0x3fffffff)/2 else fc
  validDoc(stop>start && fc>=0 && (!compressed || fc%2==0) && pos in 426..word.size && stop-start<=(word.size-pos)/width)
  val chars=if(!compressed)null else when(word.short(6) and 0x3ff){
   2,0x19,0x22,0x23,0x2f,0x3f,0x40->cyrillic
   else->western
  }
  // CPs after ccpText belong to other stories, such as headers or annotations.
  for(j in start until minOf(stop,body)){
   val c=if(chars==null)word.short(pos).toChar() else chars[word.byte(pos)]
   pos+=width
   when(c){
    '\u0013'->{depth++;if(hidden==0)hidden=depth} // Show field results, not instructions.
    '\u0014','\u0015'->{if(hidden==depth)hidden=0;if(c=='\u0015' && depth>0)depth--}
    else->if(hidden==0)when(c){
     '\r'->paragraph()
     '\t','\u0007'->line.append('\t')
     '\n','\u000b','\u000c','\u000e'->line.append('\n')
     '\u001e'->line.append('\u2011')
     '\u001f'->line.append('\u00ad')
     else->if(c>=' ')line.append(c)
    }
   }
  }
  start=stop
 }
 validDoc(start>=body)
 if(line.isNotEmpty())paragraph()
 return result
}
