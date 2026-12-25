#version 300 es
// Smoke-and-fire solver (stable fluids). PASS is set by the loader. Row 0 is the top of the picture; velocity is in view heights
// per second, y down. Dye: r heat, g soot, b heat that carries power (burns blue).
precision highp float;
uniform sampler2D uA,uB,uC; uniform vec2 uPx; uniform float uDt,uAspect,uTime; uniform vec4 uPush;
in vec2 v; out vec4 o;
float n2(vec2 x){ return texture(uC,x/256.).r; }
vec2 turb(vec2 p,float t){ // divergence-free flicker, finer than the grid can carry
  float e=.35; vec2 q=p+vec2(0.,t);
  float a=n2(q+vec2(0.,e)),b=n2(q-vec2(0.,e)),c=n2(q+vec2(e,0.)),d=n2(q-vec2(e,0.));
  return vec2(a-b,d-c)/(2.*e);
}
void main(){
#if PASS==1 // curl of A
  float l=texture(uA,v-vec2(uPx.x,0.)).y,r=texture(uA,v+vec2(uPx.x,0.)).y,t=texture(uA,v-vec2(0.,uPx.y)).x,b=texture(uA,v+vec2(0.,uPx.y)).x;
  o=vec4(.5*((r-l)-(b-t)),0.,0.,1.);
#elif PASS==2 // move velocity A with itself, add lift from dye B, swirl from curl C, blast
  vec2 u=texture(uA,v).xy; vec2 w=texture(uA,v-uDt*u/vec2(uAspect,1.)).xy;
  vec4 d=texture(uB,v);
  w.y-=uDt*(2.9*d.r-.35*d.g);
  float l=abs(texture(uC,v-vec2(uPx.x,0.)).x),r=abs(texture(uC,v+vec2(uPx.x,0.)).x),t=abs(texture(uC,v-vec2(0.,uPx.y)).x),b=abs(texture(uC,v+vec2(0.,uPx.y)).x),c=texture(uC,v).x;
  vec2 g=vec2(r-l,b-t); g/=length(g)+1e-4; w+=uDt*vec2(g.y,-g.x)*c*(9.+14.*min(d.r,1.));
  vec2 p=vec2(v.x*uAspect,v.y)-uPush.xy; float q=length(p)/max(uPush.z,1e-3);
  w+=p/max(length(p),1e-3)*uPush.w*exp(-q*q*1.6)*q*uDt*95.;
  w*=exp(-uDt*.55); float m=length(w); w*=min(1.,4.5/max(m,1e-4));
  vec2 e=smoothstep(vec2(0.),vec2(.03),v)*smoothstep(vec2(0.),vec2(.03),1.-v);
  o=vec4(w*(.6+.4*e.x*max(e.y,step(v.y,.5))),0.,1.);
#elif PASS==3 // divergence of A
  float l=texture(uA,v-vec2(uPx.x,0.)).x,r=texture(uA,v+vec2(uPx.x,0.)).x,t=texture(uA,v-vec2(0.,uPx.y)).y,b=texture(uA,v+vec2(0.,uPx.y)).y;
  o=vec4(.5*((r-l)+(b-t)),0.,0.,1.);
#elif PASS==4 // one pressure step: A pressure, B divergence
  float l=texture(uA,v-vec2(uPx.x,0.)).x,r=texture(uA,v+vec2(uPx.x,0.)).x,t=texture(uA,v-vec2(0.,uPx.y)).x,b=texture(uA,v+vec2(0.,uPx.y)).x;
  vec2 e=step(uPx,v)*step(uPx,1.-v);
  o=vec4((l+r+t+b-texture(uB,v).x)*.25*e.x*e.y,0.,0.,1.);
#elif PASS==5 // A velocity minus gradient of pressure B
  float l=texture(uB,v-vec2(uPx.x,0.)).x,r=texture(uB,v+vec2(uPx.x,0.)).x,t=texture(uB,v-vec2(0.,uPx.y)).x,b=texture(uB,v+vec2(0.,uPx.y)).x;
  o=vec4(texture(uA,v).xy-.5*vec2(r-l,b-t),0.,1.);
#elif PASS==6 // move dye B with velocity A, burn, cool
  vec2 p=vec2(v.x*uAspect,v.y); vec2 u=texture(uA,v).xy; float h0=texture(uB,v).r;
  u+=(turb(p*9.+40.,uTime*3.)*.16*smoothstep(.2,.9,h0)+turb(p*24.,uTime*7.)*.085+turb(p*55.+7.,uTime*13.)*.050)*smoothstep(.02,.5,h0);
  vec4 d=texture(uB,v-uDt*u/vec2(uAspect,1.));
  float h=d.r, n=n2(p*46.+vec2(3.,uTime*26.)), big=n2(p*17.+vec2(31.,uTime*7.));
  float cool=uDt*(.52+.95*h*h+2.3*n*n*smoothstep(.70,.10,h)+2.3*big*big*big*smoothstep(.02,.4,h)); // thin parts go out first: that makes tongues
  float k=max(h-cool,0.); float s=(d.g+(h-k)*.30)*exp(-uDt*1.7);
  o=vec4(k,s,d.b*(h>1e-3?k/h:0.),1.);
#endif
}
