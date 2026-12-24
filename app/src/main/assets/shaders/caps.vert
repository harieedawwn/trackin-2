#version 300 es
// One instance = one capsule: spark, dust streak, filament piece or rubble.
layout(location=0) in vec4 aEnds; layout(location=1) in float aW; layout(location=2) in vec4 aCol;
uniform float uAspect; uniform float uPx; // uPx: one pixel in view heights
out vec2 q; flat out float len; out vec4 col;
void main(){
  vec2 a=aEnds.xy,b=aEnds.zw,d=b-a; float l=length(d); vec2 t=l>1e-6?d/l:vec2(1.,0.), n=vec2(-t.y,t.x);
  float w=max(aW,uPx*.9); float e=w*2.2;
  vec2 k=vec2(float(gl_VertexID&1),float(gl_VertexID>>1));
  vec2 p=a+t*mix(-e,l+e,k.x)+n*mix(-e,e,k.y);
  q=vec2(mix(-e,l+e,k.x),mix(-e,e,k.y))/w; len=l/w;
  col=aCol*vec4(vec3(aW/w),1.);
  gl_Position=vec4(p.x/uAspect*2.-1.,p.y*2.-1.,0.,1.);
}
