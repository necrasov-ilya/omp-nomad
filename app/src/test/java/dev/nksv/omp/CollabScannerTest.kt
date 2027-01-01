package dev.nksv.omp

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.nio.ByteBuffer
import org.junit.Test
import com.google.zxing.common.PerspectiveTransform
import kotlin.math.max
import kotlin.math.min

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

 @Test fun readTiltedTerminalAcrossLiveCameraFrames(){
  val dec=QrCodeDecoder()
  val payload="bivak://pair/v1#"+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"v":1,"url":"https://relay.example.workers.dev","key":"abcdefghijklmnopqrstuvwxyz1234567890ABCDEFG","name":"MacBook"}""".toByteArray())
  val cells=Encoder.encode(payload,ErrorCorrectionLevel.L,mapOf(EncodeHintType.QR_VERSION to 10,EncodeHintType.QR_MASK_PATTERN to 0)).matrix
  val n=cells.width
  // Project a terminal with a seam every two rows, antialias the glyphs
  // and blur the image before rotating it into the camera sensor plane.
  for(tilt in listOf(1f,2f))for(side in listOf(340,580))for(gap in listOf(.5f,.64f))for(rot in 0..1){
   val w=720
   val h=1280
   val scale=side.toFloat()
   val x0=(w-side)/2f
   val y0=(h-side)/2f
   val frame=ByteArray(w*h){45}
   val map=PerspectiveTransform.quadrilateralToQuadrilateral(
    0.035f*tilt,0f,1f,.025f*tilt,1f-.038f*tilt,1f, -.035f*tilt,1f-.058f*tilt,
    0f,0f,57f,0f,57f,57f,0f,57f)
   val row=FloatArray(w*2)
   for(y in max(0,y0.toInt()-side/5)..min(h-1,(y0+side*1.2).toInt())){
    for(x in 0 until w){row[2*x]=(x-x0)/scale;row[2*x+1]=(y-y0)/scale}
    map.transformPoints(row)
    for(x in 0 until w){
     val u=row[2*x];val v=row[2*x+1]
     if(u< -4||v< -4||u>=n+4||v>=n+4)continue
     val ink=u>=0&&v>=0&&u<n&&v<n&&cells[u.toInt(),v.toInt()].toInt()>0
     val k=if(!ink)0f else if(gap==0f)1f else min((min(v%2,2-v%2)-gap/2)*side/n+.5f,(min(u%1,1-u%1)-.047f)*side/n+.5f).coerceIn(0f,1f)
     frame[y*w+x]=(237-180*k-18*x/w).toInt().toByte()
    }
   }
   val out=ByteArray(w*h)
   for(y in 1 until h-1)for(x in 1 until w-1){
    val i=y*w+x
    var intensity=0
    for(j in -1..1)for(k in -1..1)intensity+=(frame[i+j*w+k].toInt() and 255)*(if(j==0)2 else 1)*(if(k==0)2 else 1)
    out[if(rot==0)i else x*h+h-1-y]=(intensity/16).toByte()
   }
   val width=if(rot==0)w else h
   val got=(0..7).firstNotNullOfOrNull{dec.camera(ByteBuffer.wrap(out),width,w*h/width,width,1,pass=it)}
   check(got==payload){"tilt=$tilt side=$side seam=$gap rotation=$rot"}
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
