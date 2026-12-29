package dev.nksv.omp

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

class LegacyWordTest {
 private val fat=512
 private val dir=1024
 private val word=1536
 private val miniFat=5632
 private val root=6144

 // One regular WordDocument and a 1Table in two reversed mini sectors. The CLX crosses
 // their boundary and orders the two text pieces differently from their physical offsets.
 private fun document(ansi:String,unicode:String,locale:Int=0x419):ByteBuffer{
  val file=ByteBuffer.allocate(6656).order(LITTLE_ENDIAN)
  with(file){
   putLong(0,0xe11ab1a1e011cfd0uL.toLong())
   putShort(24,62);putShort(26,3);putShort(28,-2);putShort(30,9);putShort(32,6)
   putInt(44,1);putInt(48,1);putInt(56,4096);putInt(60,10);putInt(64,1);putInt(68,-2)
   repeat(109){putInt(76+it*4,if(it==0)0 else -1)}
   repeat(128){putInt(fat+it*4,-1);putInt(miniFat+it*4,-1)}
   putInt(fat,-3);putInt(fat+4,-2)
   for(i in 2..8)putInt(fat+i*4,i+1)
   for(i in 9..11)putInt(fat+i*4,-2)
   putInt(miniFat+4,0);putInt(miniFat,-2)
   fun entry(index:Int,name:String,first:Int,size:Int){
    val at=dir+128*index
    val bytes=name.toByteArray(Charsets.UTF_16LE)
    bytes.copyInto(array(),at)
    putShort(at+64,(bytes.size+2).toShort())
    put(at+66,if(index==0)5 else 2);put(at+67,1)
    putInt(at+68,if(index==1)2 else -1);putInt(at+72,-1);putInt(at+76,if(index==0)1 else -1)
    putInt(at+116,first);putInt(at+120,size)
   }
   entry(0,"Root Entry",11,128);entry(1,"WordDocument",2,4096);entry(2,"1Table",1,96)
   putShort(word,0xa5ec.toShort());putShort(word+2,0xc1);putShort(word+6,locale.toShort())
   putShort(word+10,0x200);putShort(word+32,14);putShort(word+62,22);putShort(word+152,93)
   val count=ansi.length+unicode.length
   putInt(word+76,count);putInt(word+418,53);putInt(word+422,39)
   ansi.toByteArray(charset(if(locale==0x419)"windows-1251" else "windows-1252")).copyInto(array(),word+2558)
   unicode.toByteArray(Charsets.UTF_16LE).copyInto(array(),word+1300)
   val clx=ByteBuffer.allocate(39).order(LITTLE_ENDIAN)
   clx.put(1).putShort(3).put(byteArrayOf(1,2,3)).put(2).putInt(28)
   clx.putInt(0).putInt(ansi.length).putInt(count)
   clx.putShort(0).putInt(0x40000000 or (2558*2)).putShort(0)
   clx.putShort(0).putInt(1300).putShort(0)
   clx.array().forEachIndexed{i,b->put(root+(53+i+64)%128,b)}
  }
  return file
 }
 private fun ByteBuffer.read()=readLegacyWord(array().inputStream())

 @Test fun followsPieceOrderAndExcludesOtherStories(){
  val first="Счёт № 1\t"
  val rest="за май\rВторая\u000bстрока\r"
  val file=document(first,rest+"Колонтитул\r")
  file.putInt(word+76,first.length+rest.length)
  assertEquals(listOf(DocBlock.Paragraph("Счёт № 1\tза май"),DocBlock.Paragraph("Вторая\nстрока")),file.read())
 }

 @Test fun readsZeroTableAndShowsFieldResultAcrossPieces(){
  val file=document("€20 \u0013 HYPERLINK \"file\"","\u0014ссылка\u0015\r",0x409)
  file.putShort(word+10,0);file.putShort(dir+256,'0'.code.toShort())
  assertEquals(listOf(DocBlock.Paragraph("€20 ссылка")),file.read())
 }

 @Test fun rejectsRepeatedSectorsDirectoryCyclesAndTruncatedStreams(){
  fun reject(at:Int,value:Int){
   val file=document("тест","строка\r").putInt(at,value)
   assertThrows(IllegalStateException::class.java){file.read()}
  }
  reject(fat+2*4,2)
  reject(fat+2*4,-2)
  reject(miniFat+4,1)
  reject(dir+128+68,1)
  reject(word+418,Int.MAX_VALUE)
  reject(word+422,Int.MAX_VALUE)
  reject(root+22,4094) // Second piece extends beyond WordDocument.
  val data=document("а","б\r").array()
  for(size in listOf(20,root,data.size-1)){
   assertThrows(IllegalStateException::class.java){readLegacyWord(data.inputStream(0,size))}
  }
 }

 @Test fun passwordProtectionIsNotMistakenForCorruption(){
  for(flag in listOf(0x100,0x8000)){
   val file=document("a","b\r").putShort(word+10,(0x200 or flag).toShort())
   val e=assertThrows(IllegalStateException::class.java){file.read()}
   assertTrue(e.message!!.contains("парол"))
  }
 }
}
