#version 300 es
// Heat to light. Colour follows temperature like a real flame; power shifts it to blue. Output premultiplied.
precision highp float;
uniform sampler2D uDye,uNoise; uniform float uAspect,uTime,uGain; uniform vec2 uPx;
in vec2 v; out vec4 o;
vec4 cub(vec2 p){ // smooth upscale of the small grid, no visible squares
  vec2 s=1./uPx, x=p*s-.5, f=fract(x); x-=f; vec2 w0=f*(-.5+f*(1.-.5*f)),w1=1.+f*f*(-2.5+1.5*f),w2=f*(.5+f*(2.-1.5*f)),w3=f*f*(-.5+.5*f);
  vec2 g=w1+w2, a=(x-.5)*uPx, b=(x+.5+w2/g)*uPx, c=(x+2.5)*uPx;
  vec4 r=texture(uDye,b)*g.x*g.y+texture(uDye,vec2(b.x,a.y))*g.x*w0.y+texture(uDye,vec2(b.x,c.y))*g.x*w3.y+texture(uDye,vec2(a.x,b.y))*w0.x*g.y+texture(uDye,vec2(c.x,b.y))*w3.x*g.y;
  return max(r/(g.x*g.y+g.x*(w0.y+w3.y)+g.y*(w0.x+w3.x)),0.);
}
void main(){
  vec2 p=vec2(v.x*uAspect,v.y);
  float a=texture(uNoise,(p*70.+vec2(0.,uTime*30.))/256.).r-.5,b=texture(uNoise,(p*70.+vec2(19.,uTime*34.))/256.).r-.5;
  vec4 d=cub(v+vec2(a/uAspect,b)*.0014);
  float h=d.r; if(h+d.g<.004){ o=vec4(0.); return; }
  float w=clamp(d.b/max(h,.02),0.,1.);
  float t=max(h-.09,0.)*1.12;
  vec3 c=vec3(2.45*pow(t,1.55),1.05*pow(t,2.25),.36*pow(t,4.4));
  vec3 bl=vec3(.36*pow(t,3.2),.95*pow(t,2.1),2.8*pow(t,1.5));
  c=mix(c,bl,smoothstep(.12,.75,w));
  // depth inside the flame: lit from where it is hotter, like looking into folds
  float hx=texture(uDye,v+vec2(uPx.x*2.5,0.)).r-texture(uDye,v-vec2(uPx.x*2.5,0.)).r, hy=texture(uDye,v+vec2(0.,uPx.y*2.5)).r-texture(uDye,v-vec2(0.,uPx.y*2.5)).r;
  float soft=texture(uNoise,(p*13.+vec2(0.,uTime*7.))/256.).r; c*=clamp(.88+1.5*hy+.5*abs(hx),.45,1.7)*(.80+.42*soft);
  c*=smoothstep(.0,.13,t)*1.25; // clean edge
  float soot=d.g*.55*(1.-smoothstep(.0,.35,h));
  float al=clamp(smoothstep(.0,.35,t)*.80+soot*.45,0.,.88);
  o=vec4(c*uGain+vec3(.012,.010,.010)*soot,al);
}
