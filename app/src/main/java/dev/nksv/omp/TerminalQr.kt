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
import kotlin.math.roundToInt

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
    if(repairFinders(bits))decode(bits)?.takeIf{it.startsWith("bivak://pair/v1#")}?.let{return it}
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
    if(raw.startsWith("bivak://pair/v1#")&&raw.length<=4096)return raw
   }catch(_:ReaderException){}
  }
  return null
 }
 private data class Target(val x:Float,val y:Float,val pitch:Float)

 // Bridge preview 4 drew isolated solid 5x5 blocks instead of 7x7 bullseyes.
 // Only fix that pattern in a temporary bitmap. ZXing still checks alignment,
 // version, format and error correction. The caller validates the pairing URI.
 private fun repairFinders(bits:BitMatrix):Boolean{
  val w=bits.width
  val h=bits.height
  val minSide=minOf(w,h)
  val lo=maxOf(7,minSide/48)
  val hi=minSide/9
  val targets=ArrayList<Target>(3)
  for(y in lo until h-lo step maxOf(1,lo/3)){
   var x=0
   while(x<w){
    while(x<w&&!bits[x,y])x++
    val l=x
    while(x<w&&bits[x,y])x++
    val width=x-l
    if(width !in lo..hi||l<width/2||x+width/2>=w)continue
    val mid=(l+x)/2
    if(targets.any{abs(mid-it.x)<width&&abs(y-it.y)<width})continue
    var top=y
    var bottom=y+1
    while(top>0&&bits[mid,top-1]&&y-top<=hi)top--
    while(bottom<h&&bits[mid,bottom]&&bottom-y<=hi)bottom++
    val height=bottom-top
    if(abs(width-height)>width/4||top<height/2||bottom+height/2>=h)continue
    val cx=(l+x-1)/2f
    val cy=(top+bottom-1)/2f
    val pitch=maxOf(width,height)/5f
    fun matches():Boolean{
     for(dy in -4..4)for(dx in -4..4){
      val px=(cx+dx*pitch).roundToInt()
      val py=(cy+dy*pitch).roundToInt()
      val d=maxOf(abs(dx),abs(dy))
      if(px !in 0 until w||py !in 0 until h)return false
      if(d==4&&bits[px,py]||d<=1&&!bits[px,py])return false
     }
     return true
    }
    if(matches())targets.add(Target(cx,cy,pitch))
    if(targets.size>12)return false
   }
  }
  if(targets.size<3)return false
  for((cx,cy,pitch) in targets){
   val half=3.5f*pitch
   for(y in (cy-half).roundToInt() until (cy+half).roundToInt()){
    for(x in (cx-half).roundToInt() until (cx+half).roundToInt()){
     val d=maxOf(abs(x-cx),abs(y-cy))/pitch
     if(d<1.5f||d>=2.5f)bits.set(x,y) else bits.unset(x,y)
    }
   }
  }
  return true
 }
}
