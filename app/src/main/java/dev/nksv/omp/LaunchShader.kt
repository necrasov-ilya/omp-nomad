package dev.nksv.omp

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi

// All distances are in screen widths. Evaluate on a smaller offscreen layer:
// the only sharp features (letters, button and the chat itself) stay at native resolution.
@RequiresApi(33)
internal class LaunchShader {
 private val shader=RuntimeShader("""
  uniform float2 bounds;
  uniform float time;
  uniform float pull;
  uniform float corner;

  float hash(float2 p) {
   float3 q = fract(p.xyx * float3(.1031, .1030, .0973));
   q += dot(q, q.yzx + 33.33);
   return fract((q.x + q.y) * q.z);
  }
  float noise(float2 p) {
   float2 i = floor(p);
   float2 f = fract(p);
   f = f*f*(3.0-2.0*f);
   return mix(mix(hash(i),hash(i+float2(1,0)),f.x),
              mix(hash(i+float2(0,1)),hash(i+1.0),f.x),f.y);
  }
  float cloud(float2 p) {
   float2x2 m = float2x2(1.69,1.14,-1.14,1.69);
   return .55*noise(p) + .3*noise(m*p) + .15*noise(m*m*p);
  }
  float bell(float v) { return exp2(-v*v); }
  float segment(float2 q, float2 v) {
   return length(q - v*clamp(dot(q,v)/dot(v,v),0.0,1.0));
  }
  half4 main(float2 pixel) {
   float2 xy = pixel/bounds;
   float2 p = (pixel-.5*bounds)/bounds.x;
   float h = bounds.y/bounds.x;
   float2 edge = abs(p) - float2(.5,.5*h) + corner;
   float inset = abs(length(max(edge,float2(0)))+min(max(edge.x,edge.y),0.0)-corner);
   float3 color = float3(0);
   if (time < 2.15) {
    float wave = smoothstep(.20,.55,time);
    float exit = clamp((time-1.95)*5.0,0.0,1.0);
    float energy = 1.0 - smoothstep(.53,1.0,exit);
    float climb = clamp((time-.38)/.27,0.0,1.0);
    float settle = smoothstep(.65,1.9,time);
    float glow = (1.0-wave)*smoothstep(.66-.09*pull,1.0,xy.y);
    float3 rim = mix(float3(.67,.38,1.),float3(.15,.28,1.),smoothstep(.0,.54,xy.x));
    rim = mix(rim,float3(.12,.87,1.),smoothstep(.48,1.,xy.x));
    color += rim*glow*(.66+.42*pull)*(.16*bell(inset*5.0)+.59*bell(inset*19.0)+.48*bell(inset*110.0));
    if (wave>0.0) {
     float altitude = (1.-xy.y)/max(.001,wave);
     float width = mix(1.,.045,exit*exit);
     float x = p.x/width;
     if (altitude<.65 && abs(x)<.86) {
      float2 u = float2(x*3.0,altitude*5.2);
      float warp = cloud(u*.72+float2(.26*time,-.53*time));
      float vapor = cloud(u+float2(warp*2.7+.24*time,warp*1.6-.61*time));
      float fade = 1.0-smoothstep(.17,.52+.20*warp,altitude);
      float3 indigo = mix(float3(.25,.13,.62),float3(.16,.42,.98),smoothstep(.22,.74,vapor));
      float3 hue = mix(indigo,float3(.04,.63,.77),smoothstep(.44,1.,x+.69*warp));
      hue += float3(.19,.045,.30)*bell((x+.36+.14*vapor)*4.);
      color += wave*energy*fade*hue*(.39+vapor*.75)*bell(x*1.05);
      float path = x + (warp-.5)*.24*altitude;
      color += wave*energy*float3(.31,.20,.54)*bell(path*6.3)*fade*(.70+vapor)*smoothstep(.0,.13,altitude);
     }
    }
    if (time>.38) {
     float y = mix(1.18,.69-.083*settle,1.-pow(1.-climb,2.4))-.81*exit*exit;
     float size = .242*(1.-.34*settle);
     float2 a = float2(abs(p.x), (xy.y-y)*h)/size + float2(0,.35);
     float d = min(segment(a,float2(.93,.405)),segment(a,float2(0,.755)));
     float z = max(d-.023,0.);
     color += energy*(float3(.19,.12,.43)*.64*bell(z*1.56)
                    + float3(.32,.33,.62)*.68*bell(z*3.15)
                    + float3(.92,.90,1.)*.80*bell(z*13.));
    }
   } else if (time>2.30) {
    float k = clamp((time-2.30)/.40,0.,1.);
    float radius = length(float2(.5,.5*h))*1.10*k*(1.33-.33*k);
    float d = length(p)-radius;
    float vapor = cloud(p*3.1+float2(0.,-time*1.8));
    d += (vapor-.5)*.045;
    float2 direction = p/max(length(p),.001);
    float a = direction.x + .55*direction.y;
    float3 hue = mix(float3(.56,.24,1.),float3(.12,.42,1.),smoothstep(-.98,.52,a));
    float patches = smoothstep(.04,.33,k);
    hue = mix(hue,float3(.04,1.,.78),patches*bell((a-.62)*3.3));
    hue = mix(hue,float3(1.,.43,.17),patches*bell((a+.57)*4.7));
    float hit = smoothstep(-.09,.12,-d);
    float ribbon = (.38*bell(d*22.)+.29*bell(d*9.)+.14*bell(d*5.))*(.46+.76*vapor);
    hue = mix(hue,float3(.85,.76,1.),.24);
    float3 border = mix(float3(.52,.46,1.),float3(.18,.67,1.),bell((a-.45+1.85*(time-2.7))*3.));
    float3 edgeColor = mix(hue,border,smoothstep(2.51,2.71,time));
    float strength = 1.-smoothstep(2.78,3.,time);
    color = strength*(hue*ribbon + edgeColor*hit*(.72*bell(inset*47.)+.32*bell(inset*16.)+.17*bell(inset*7.)) + hit*float3(.49,.43,.55)*bell(inset*73.));
   }
   color = clamp(color,0.,1.);
   return half4(color,max(max(color.r,color.g),color.b));
  }
 """)
 private val paint=Paint().apply{shader=this@LaunchShader.shader}
 fun draw(canvas:Canvas,width:Float,height:Float,time:Float,pull:Float,corner:Float){
  shader.setFloatUniform("bounds",width,height)
  shader.setFloatUniform("time",time)
  shader.setFloatUniform("pull",pull)
  shader.setFloatUniform("corner",corner)
  canvas.drawRect(0f,0f,width,height,paint)
 }
}
