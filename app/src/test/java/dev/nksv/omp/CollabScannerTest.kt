package dev.nksv.omp

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import org.junit.Test

class CollabScannerTest {
 private val sample="https://my.omp.sh/#test-room-1234."+"A".repeat(64)

 @Test fun rotatedTerminalCodesWorkInBothPolaritiesAndPaddedCameraPlanes(){
  val decoder=QrCodeDecoder()
  val qr=QRCodeWriter().encode(sample,BarcodeFormat.QR_CODE,304,304)
  val width=960
  val height=540
  for(invert in listOf(false,true))for(rotation in 0..3){
   val step=if(rotation%2==0)1 else 2
   val stride=width*step+48
   val offset=17
   // Some devices provide padding between rows but none after the last row.
   val frame=ByteArray(offset+stride*(height-1)+(width-1)*step+1){if(invert)23 else 230.toByte()}
   for(y in 0 until qr.height)for(x in 0 until qr.width){
    val dark=when(rotation){
     1->qr[y,qr.width-1-x]
     2->qr[qr.width-1-x,qr.height-1-y]
     3->qr[qr.height-1-y,x]
     else->qr[x,y]
    }
    val start=offset+(y+112)*stride+(x+320)*step
    frame[start]=if(dark!=invert)23 else 230.toByte()
   }
   val buffer=ByteBuffer.wrap(frame).asReadOnlyBuffer()
   buffer.position(offset)
   check(decoder.camera(buffer,width,height,stride,step)==sample){"rotation=$rotation inverted=$invert"}
   check(buffer.position()==offset)
  }
 }

 @Test fun badPlanesAndMissingCodesAreSkipped(){
  val decoder=QrCodeDecoder()
  val blank=ByteBuffer.allocate(320*180)
  check(decoder.camera(blank,320,180,320,1)==null)
  check(decoder.camera(blank,320,181,320,1)==null)
  check(decoder.camera(blank,320,180,319,1)==null)
  check(decoder.camera(blank,320,180,320,0)==null)
  check(decoder.camera(blank,Int.MAX_VALUE,480,640,1)==null)
 }
}
