#version 300 es
// Emitters into the fluid. Sets the target value towards the source by uRate (premultiplied over).
precision highp float;
uniform float uRate,uTime,uAspect; uniform int uWhat; uniform sampler2D uNoise; uniform vec2 uGrid; // 0 velocity, 1 dye
in vec2 q; flat in float len; in vec4 col; out vec4 o;
void main(){
  vec2 p=vec2(q.x-clamp(q.x,0.,len),q.y); float a=exp(-dot(p,p)*1.5)*uRate;
  // fuel is never even: this is what gives the body of the flame its veins
  vec2 s=vec2(gl_FragCoord.x*uGrid.x*uAspect,gl_FragCoord.y*uGrid.y); float n=texture(uNoise,(s*42.+vec2(0.,uTime*24.))/256.).r*.65+texture(uNoise,(s*95.+vec2(9.,uTime*37.))/256.).r*.35;
  float h=col.z*(.30+1.15*n);
  o=uWhat==0?vec4(col.xy*a,0.,a):vec4(h*a,0.,h*col.w*a,a);
}
