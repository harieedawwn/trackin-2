#version 300 es
// Camera + effect as one photograph: bends light, lights the scene, re-exposes, then adds the effect.
precision highp float;
uniform sampler2D uCam,uFx,uBloom; uniform vec4 uMap; // view uv -> camera uv: xy scale, zw offset
uniform float uAspect,uDim,uFlash,uBloomK,uWarp,uTime; uniform int uChroma; uniform int uOn;
uniform vec4 uO[4]; // x,y,r,strength
uniform vec3 uOC[4]; uniform int uOK[4]; uniform int uN;
uniform vec4 uS[2]; // x,y,radius,strength
in vec2 v; out vec4 o;
float hash(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }
vec3 cam(vec2 p){ return texture(uCam,vec2(p.x/uAspect,p.y)*uMap.xy+uMap.zw).rgb; }
void main(){
  vec2 u=vec2(v.x,1.-v.y), p=vec2(u.x*uAspect,u.y);
  if(uOn==0){ o=vec4(cam(p),1.); return; }
  vec2 w=vec2(0.); vec3 light=vec3(0.);
  for(int i=0;i<uN;i++){
    vec2 d=p-uO[i].xy; float r=uO[i].z, l=length(d)+1e-4, x=l/r;
    float fall=exp(-x*.75)/(x*.8+.45);
    if(uOK[i]>2){ }
    else if(uOK[i]==0){ // repulsion: hot air boiling outwards
      float b=sin(x*9.-uTime*17.+sin(atan(d.y,d.x)*5.+uTime*3.)*1.6);
      w-=d/l*r*fall*(.10+.09*b)*uO[i].w;
    } else w+=d/l*r*fall*(uOK[i]==1?.30:.46)*uO[i].w; // attraction: gravitational lens
    light+=uOC[i]*uO[i].w/(1.+x*x*(uOK[i]>2?.55:.30));
  }
  for(int i=0;i<2;i++) if(uS[i].w>0.){
    vec2 d=p-uS[i].xy; float l=length(d)+1e-4, z=(l-uS[i].z)/(.03+uS[i].z*.10);
    w+=d/l*(-z)*exp(-z*z)*.030*uS[i].w; 
  }
  w*=uWarp;
  vec3 c=cam(p+w);
  if(uChroma==1){ c.r=cam(p+w*1.10).r; c.b=cam(p+w*.90).b; }
  c=c*c; // cheap linear light
  float lum=dot(c,vec3(.3,.6,.1));
  vec3 lit=c*(1.-uDim)+(c*.85+lum*.15)*light*1.25*(1.-.7*smoothstep(.30,.85,lum)); // bright sky cannot be lit by a small source
  vec4 fx=texture(uFx,u); vec3 bl=texture(uBloom,u).rgb;
  vec3 x=lit*(1.-fx.a)+fx.rgb+bl*uBloomK;
  x+=uFlash*(light*.25+.08);
  vec3 hi=max(x-.72,0.); x=min(x,.72)+.28*(1.-exp(-hi/.55));
  float grain=(hash(gl_FragCoord.xy+fract(uTime)*97.)-.5)*.022;
  o=vec4(sqrt(x)+grain,1.);
}
