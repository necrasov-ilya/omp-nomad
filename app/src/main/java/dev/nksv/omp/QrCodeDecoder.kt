package dev.nksv.omp

import android.graphics.ImageDecoder
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

// One instance per decoder thread. Keep the token in memory and leave link
// validation and confirmation to the caller, including for QR codes in photos.
internal class QrCodeDecoder {
 private val terminal=TerminalQr()
 private val decoder=QRCodeReader()
 private val hints=mapOf(DecodeHintType.TRY_HARDER to true)
 private var pixels=ByteArray(0)

 fun camera(buffer:ByteBuffer,width:Int,height:Int,stride:Int,step:Int,tryTerminal:Boolean=true,pass:Int=-1):String?{
  if(width !in 21..4096||height !in 21..4096||stride<=0||step<=0)return null
  val line=1L+(width-1L)*step
  if(line>stride||(height-1L)*stride+line>buffer.remaining())return null
  // The last row may not include padding. Never change the caller's position.
  val data=buffer.duplicate()
  val start=data.position()
  val size=width*height
  if(pixels.size<size)pixels=ByteArray(size)
  if(step==1&&width==stride)data.get(pixels,0,size)
  else for(y in 0 until height){
   val offset=start+y*stride
   if(step==1){data.position(offset);data.get(pixels,y*width,width)}
   else for(x in 0 until width)pixels[y*width+x]=data.get(offset+x*step)
  }
  val frame=PlanarYUVLuminanceSource(pixels,width,height,0,0,width,height,false)
  // Match the square TextureView instead of scanning text and other codes
  // outside the viewfinder. Keep the whole image for uncropped callers.
  val side=minOf(width,height)
  val input=if(pass<0)frame else frame.crop((width-side)/2,(height-side)/2,side,side)
  return read(input,tryTerminal,pass)
 }

 fun image(source:ImageDecoder.Source):String?{
  val bitmap=ImageDecoder.decodeBitmap(source){options,info,_->
   options.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
   val size=info.size
   val scale=2048f/maxOf(size.width,size.height)
   if(scale<1f)options.setTargetSize(maxOf(1,(size.width*scale).toInt()),maxOf(1,(size.height*scale).toInt()))
  }
  return try{
   val width=bitmap.width
   val height=bitmap.height
   val rgb=IntArray(width*height)
   bitmap.getPixels(rgb,0,width,0,0,width,height)
   read(RGBLuminanceSource(width,height,rgb))
  }finally{bitmap.recycle()}
 }

 private fun read(source:LuminanceSource,tryTerminal:Boolean=true,pass:Int=-1):String?{
  // Terminal QR codes often have light modules on a dark background.
  // QRCodeReader handles rotations itself but does not try the other polarity.
  fun attempt(input:LuminanceSource):String?=try{
   decoder.decode(BinaryBitmap(HybridBinarizer(input)),hints).text.takeIf{it.isNotBlank()&&it.length<=4096}
  }catch(_:ReaderException){null}finally{decoder.reset()}
  attempt(source)?.let{return it}
  attempt(source.invert())?.let{return it}
  // A busy terminal can have many finder-like patterns outside the viewfinder.
  val side=minOf(source.width,source.height)*2/3
  if(side<96||!source.isCropSupported)return null
  val center=source.crop((source.width-side)/2,(source.height-side)/2,side,side)
  return attempt(center)?:attempt(center.invert())?:if(tryTerminal)terminal.read(source,pass) else null
 }
}
