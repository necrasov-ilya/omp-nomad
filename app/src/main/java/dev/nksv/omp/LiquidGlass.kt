package dev.nksv.omp

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Only the sampled scene passes through the lens. Text, icons and ripple ink stay at native resolution.
@Composable internal fun Modifier.glass(color:Color,curve:Dp,look:Look,solidInk:Boolean,sample:Boolean):Modifier{
 if(solidInk||look.highContrast)return background(color)
 val dark=Ground.luminance()<.5f
 val image=if(sample)null else LocalFrost.current
 val origin=remember{mutableStateOf(Offset.Zero)}
 val aligned=if(image==null)this else onGloballyPositioned{origin.value=it.positionInRoot()}
 val accent=Blue
 val finish=look.glass
 val hardware=LocalView.current.isHardwareAccelerated
 val lens=if(Build.VERSION.SDK_INT>=33&&hardware)rememberGraphicsLayer() else null
 val tint=when(finish){Glass.GLOSSY->.44f;Glass.CLEAR->.28f;Glass.FROSTED->.74f}
 return aligned.drawWithCache{
  if(size.isEmpty())return@drawWithCache onDrawBehind{}
  val radius=minOf(curve.toPx(),size.minDimension*.5f)
  if(Build.VERSION.SDK_INT>=33&&lens!=null){
   lens.renderEffect=liquidEffect(size,radius,density,finish,dark)
  }
  fun DrawScope.scene(){
   if(sample){
    drawRect(color)
    drawCircle(accent,size.height*.68f,Offset(size.width*.14f,size.height*.13f))
    drawRect(color,alpha=tint)
   }else if(image!=null&&drawContext.canvas.nativeCanvas.isHardwareAccelerated){
    val position=origin.value
    translate(-position.x,-position.y){drawLayer(image)}
    drawRect(color,alpha=tint)
   }else drawRect(color,alpha=if(finish==Glass.CLEAR).64f else .91f)
  }
  if(lens!=null)onDrawBehind{
   if(drawContext.canvas.nativeCanvas.isHardwareAccelerated){
    lens.record{scene()}
    drawLayer(lens)
   }else scene()
  }else{
   // Software canvases and Android 10–12 retain the curved highlights without a runtime shader.
   val reach=minOf(size.width*.76f,size.height*1.6f)
   val white=Color.White.copy(alpha=if(dark).17f else .56f)
   val clear=white.copy(alpha=0f)
   val gleam=Brush.radialGradient(listOf(white,clear),Offset(radius,0f),reach)
   val bounce=Brush.radialGradient(listOf(accent.copy(alpha=.15f),accent.copy(alpha=0f)),Offset(size.width-radius,size.height),reach)
   onDrawBehind{scene();drawRect(gleam);drawRect(bounce)}
  }
 }
}

// RenderEffects capture their shader uniforms. Reuse identical immutable
// effects across tiles and tab changes instead of recompiling AGSL per pane.
private data class LensKey(val size:Size,val radius:Float,val density:Float,val finish:Glass,val dark:Boolean)
private val lenses=android.util.LruCache<LensKey,RenderEffect>(32)

@RequiresApi(33)
private fun liquidEffect(size:Size,radius:Float,density:Float,finish:Glass,dark:Boolean):RenderEffect{
 val key=LensKey(size,radius,density,finish,dark)
 lenses[key]?.let{return it}
 val shader=RuntimeShader(LENS)
 shader.setFloatUniform("extent",size.width*.5f,size.height*.5f)
 shader.setFloatUniform("corner",radius)
 shader.setFloatUniform("pixel",density)
 shader.setFloatUniform("night",if(dark)1f else 0f)
 shader.setFloatUniform("power",when(finish){Glass.GLOSSY->1f;Glass.CLEAR->.74f;Glass.FROSTED->.42f})
 return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"scene").asComposeRenderEffect().also{lenses.put(key,it)}
}

// A rounded shoulder focuses the scene toward the centre. The two reflected lights
// follow the surface normal rather than the bounding box, including on circular buttons.
private const val LENS="""
uniform shader scene;
uniform float2 extent;
uniform float corner;
uniform float pixel;
uniform float night;
uniform float power;

half4 main(float2 p) {
    float2 local = p - extent;
    float2 q = abs(local) - extent + corner;
    float2 arc = max(q, float2(0.0));
    float lengthArc = length(arc);
    float depth = max(0.0, corner - lengthArc - min(max(q.x, q.y), 0.0));
    float width = max(1.0, min(corner, 14.0 * pixel));
    float edge = 1.0 - min(depth / width, 1.0);
    if (edge <= 0.0) return scene.eval(p);
    float2 normal = sign(local) * arc / max(lengthArc, 0.001);
    float bend = 1.0 - sqrt(max(0.0, 1.0 - edge * edge));
    float2 ray = normal * (width * power * 1.46 * bend);
    float2 uv = p - ray;
    float4 glass = scene.eval(uv);
    float2 dispersion = ray * 0.075;
    glass.r = scene.eval(uv + dispersion).r;
    glass.b = scene.eval(uv - dispersion).b;
    float2 light = normalize(float2(-0.49, -0.87) - local / extent * 0.22);
    float facing = dot(light, normal);
    float key = pow(max(0.0, facing), 5.0);
    float fill = pow(max(0.0, -facing), 7.0);
    float rim = 1.0 - smoothstep(0.0, 1.28 * pixel, depth);
    float shoulder = edge * edge;
    float bevel = shoulder * (1.0 - shoulder);
    float glint = (key + 0.74 * fill) * (rim * 0.68 + shoulder * 0.18);
    float3 reflected = mix(float3(0.67, 0.84, 1.0), float3(1.0, 0.92, 0.84), fill);
    float shadow = (0.32 - 0.15 * night) * bevel + (1.0 - night) * (0.11 * shoulder);
    float3 rgb = glass.rgb * (1.0 - shadow);
    rgb += reflected * (0.26 * bevel + 0.04 * shoulder) * (0.35 + night * 0.65) * power;
    rgb = mix(rgb, float3(1.0), glint * (0.54 + 0.46 * power));
    return half4(clamp(rgb, 0.0, glass.a), glass.a);
}
"""
