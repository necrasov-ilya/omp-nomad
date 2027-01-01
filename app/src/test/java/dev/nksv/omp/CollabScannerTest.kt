package dev.nksv.omp

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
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

 @Test fun desktopPairingWithTerminalSeamsAndOldFinderPatterns(){
  val decoder=QrCodeDecoder()
  for(version in listOf(10,14))for(legacy in listOf(false,true))for(rotated in listOf(false,true)){
   val payload="bivak://pair/v1#"+"x".repeat(if(version==10)164 else 256)
   val cells=Encoder.encode(payload,ErrorCorrectionLevel.L,mapOf(
    EncodeHintType.QR_VERSION to version,EncodeHintType.QR_MASK_PATTERN to 0
   )).matrix
   val n=cells.width
   if(legacy)for((l,t) in listOf(0 to 0,0 to n-7,n-7 to 0)){
    for(y in 0..6)for(x in 0..6)cells.set(l+x,t+y,x in 1..5&&y in 1..5)
   }
   // Mimic Terminal.app: one character is two modules high, with visible
   // gutters between lines and columns. Keep the code off centre.
   val w=1376
   val h=1176
   val frame=ByteArray(w*h){50}
   val side=(n+8)*12
   for(y in 0 until side)for(x in 0 until side){
    val u=x/12-4
    val v=y/12-4
    val dark=u in 0 until n&&v in 0 until n&&cells[u,v].toInt()!=0
    val gap=(y+3)%24<6||x%12==0
    val col=20+if(rotated)side-1-y else x
    val row=126+if(rotated)x else y
    frame[row*w+col]=if(dark&&!gap)58 else 237.toByte()
   }
   check(decoder.camera(ByteBuffer.wrap(frame),w,h,w,1)==payload){
    "version=$version legacy=$legacy rotated=$rotated"
   }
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
