package dev.nksv.omp

import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.ResultPoint
import com.google.zxing.ResultPointCallback
import com.google.zxing.common.GridSampler
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.qrcode.detector.Detector
import com.google.zxing.qrcode.detector.FinderPattern
import kotlin.math.abs

// Some terminals leave a narrow stripe of background between block glyphs.
// Close only gaps shorter than a module, in both axes for rotated camera images.
// Full resolution matters here: a module may span just four camera pixels.
internal class TerminalQr {
 private val reader=Decoder()
 private val hints=mapOf(DecodeHintType.TRY_HARDER to true)

 fun read(source:LuminanceSource,pass:Int=-1):String?{
  val w=source.width
  val h=source.height
  val short=minOf(w,h)
  if(short<150||w*h>4_194_304)return null
  val data=source.matrix
  var low=255
  var high=0
  for(i in 0 until w*h){
   val v=data[i].toInt() and 255
   low=minOf(low,v)
   high=maxOf(high,v)
  }
  if(high-low<45)return null
  // The gaps between terminal lines change with distance. On live video,
  // spread contrast and gap sizes across frames to bound time per frame.
  // A photo has only one chance, so try the complete set on its worker.
  val levels=intArrayOf(76,69,62,81)
  val gaps=intArrayOf(5,7,3,6,4,8,2).map{maxOf(1,short*it/720)}.distinct()
  for((index,scale) in levels.withIndex()){
   if(pass>=0&&pass%levels.size!=index)continue
   val original=BitMatrix(w,h)
   val level=low+(high-low)*scale/100
   for(y in 0 until h)for(x in 0 until w)if((data[y*w+x].toInt() and 255)<level)original.set(x,y)
   for((i,gap) in gaps.withIndex()){
    if(pass>=0&&(i/4)!=(pass/levels.size)%2)continue
    val bits=original.clone()
    closeGaps(bits,gap)
    decode(bits)?.let{return it}
   }
  }
  return null
 }

 private fun closeGaps(bits:BitMatrix,gap:Int){
  val lastRow=IntArray(bits.width){-gap-2}
  for(y in 0 until bits.height){
   var last=-gap-2
   for(x in 0 until bits.width)if(bits[x,y]){
    if(x-last<=gap+1)for(i in last+1 until x)bits.set(i,y)
    last=x
   }
   for(x in 0 until bits.width)if(bits[x,y]){
    if(y-lastRow[x]<=gap+1)for(i in lastRow[x]+1 until y)bits.set(x,i)
    lastRow[x]=y
   }
  }
 }

 private fun decode(bits:BitMatrix):String?{
  val candidates=ArrayList<FinderPattern>(3)
  val scanHints=hints+(DecodeHintType.NEED_RESULT_POINT_CALLBACK to ResultPointCallback{point->
   if(point is FinderPattern&&candidates.size<12)candidates.add(point)
  })
  try{
   return reader.decode(Detector(bits).detect(scanHints).bits,hints).text.takeIf{it.isNotBlank()&&it.length<=4096}
  }catch(_:ReaderException){}
  // Gaps in block characters can bias ZXing's estimated version. For a
  // front-facing terminal retry the two sizes used by the desktop bridge.
  if(candidates.size<3)return null
  // Text and payload may contain extra finder-like shapes at other scales.
  val pitch=candidates.map{it.estimatedModuleSize}.sorted()[candidates.size/2]
  val points=candidates.filter{abs(it.estimatedModuleSize-pitch)<pitch*.25f}.toTypedArray<ResultPoint>()
  if(points.size!=3)return null
  ResultPoint.orderBestPatterns(points)
  val (bl,tl,tr)=points
  for(n in intArrayOf(57,73)){
   val a=3.5f
   val b=n-a
   try{
    val grid=GridSampler.getInstance().sampleGrid(bits,n,n,
     a,a,b,a,b,b,a,b,tl.x,tl.y,tr.x,tr.y,tr.x+bl.x-tl.x,tr.y+bl.y-tl.y,bl.x,bl.y)
    val raw=reader.decode(grid,hints).text
    if(raw.startsWith("bivak://pair/v2#")&&raw.length<=4096)return raw
   }catch(_:ReaderException){}
  }
  return null
 }
}
