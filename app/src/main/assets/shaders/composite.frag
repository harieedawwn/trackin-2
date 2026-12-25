#version 300 es
// Camera + effect as one photograph: bends light, lights the scene, re-exposes, then adds the effect.
precision highp float;
uniform sampler2D uCam,uFx,uBloom; uniform vec4 uMap; // view uv -> camera uv: xy scale, zw offset
uniform float uAspect,uDim,uFlash,uBloomK,uWarp,uTime; uniform int uChroma; uniform int uOn;
uniform vec4 uO[6]; // x,y,r,strength
uniform vec3 uOC[6]; uniform int uOK[6]; uniform int uN;
uniform vec4 uS[4]; // x,y,radius,strength
uniform vec2 uShake; uniform int uFireOn; uniform sampler2D uFire;
uniform int uRift; uniform sampler2D uRiftT,uHand; uniform vec4 uRL; uniform float uRW,uRF,uROpen; uniform vec2 uSkin;
in vec2 v; out vec4 o;
float hash(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }
vec3 cam(vec2 p){ vec2 q=abs(vec2(p.x/uAspect,p.y)); q=1.-abs(1.-q); return texture(uCam,q*uMap.xy+uMap.zw).rgb; } // mirrored past the border
void main(){
  vec2 u=vec2(v.x,1.-v.y), p=vec2(u.x*uAspect,u.y);
  if(uOn==0){ o=vec4(cam(p),1.); return; }
  p+=uShake; u=vec2(p.x/uAspect,p.y);
  vec2 w=vec2(0.); vec3 light=vec3(0.);
  if(uRift==1){
    vec2 ax=uRL.zw-uRL.xy; float L=max(length(ax)*.5,1e-3), D=min(L,.35); ax/=2.*L; vec2 pn=vec2(-ax.y,ax.x), m=p-(uRL.xy+uRL.zw)*.5;
    float s=dot(m,ax)/L, c=dot(m,pn)/L, h=uRW*max(1.-s*s,0.);
    float e=abs(s)<1.?max(abs(c)-h,0.):length(vec2(abs(s)-1.,c)), near=exp(-e*6.5)*uRF;
    w-=pn*sign(c)*D*.085*near*uROpen;                       // the room is pulled into the cut
    vec2 g=vec2(s*8.+c*5.,c*13.-s*3.), id=floor(g);         // and splinters like glass along it
    w+=(vec2(hash(id),hash(id+4.1))-.5)*D*.075*exp(-e*9.)*uRF*(1.-.45*uROpen);
    light+=vec3(.22,.62,.78)*uRF*(.25+.9*uROpen)/(1.+e*e*7.);
  }
  if(uFireOn==1){ // air above the flame shimmers
    vec2 e=vec2(.012/uAspect,.012), q=u+vec2(0.,.035); float wob=sin(p.y*85.+uTime*21.+sin(p.x*47.+uTime*6.)*2.);
    float l=texture(uFire,q-vec2(e.x,0.)).r,r=texture(uFire,q+vec2(e.x,0.)).r,t=texture(uFire,q-vec2(0.,e.y)).r,b=texture(uFire,q+vec2(0.,e.y)).r;
    w+=vec2(r-l,b-t)*.016+vec2(wob,0.)*.0022*smoothstep(.0,.4,l+r+t+b);
  }
  for(int i=0;i<uN;i++){
    vec2 d=p-uO[i].xy; float r=uO[i].z, l=length(d)+1e-4, x=l/r;
    float fall=exp(-x*.75)/(x*.8+.45);
    if(uOK[i]==6){ w+=d/l*r*fall*2.6*uO[i].w; } // about to go off: everything leans in
    else if(uOK[i]>2){ }
    else if(uOK[i]==0){ // repulsion: hot air boiling outwards
      float b=sin(x*9.-uTime*17.+sin(atan(d.y,d.x)*5.+uTime*3.)*1.6);
      w-=d/l*r*fall*(.10+.09*b)*uO[i].w;
    } else w+=d/l*r*fall*(uOK[i]==1?.30:.46)*uO[i].w; // attraction: gravitational lens
    light+=uOC[i]*uO[i].w/(1.+x*x*(uOK[i]>2?.55:.30));
  }
  for(int i=0;i<4;i++) if(uS[i].w>0.){
    vec2 d=p-uS[i].xy; float l=length(d)+1e-4, z=(l-uS[i].z)/(.03+uS[i].z*.10);
    w+=d/l*(-z)*exp(-z*z)*.030*uS[i].w; 
  }
  w*=uWarp;
  vec3 c=cam(p+w);
  if(uChroma==1){ c.r=cam(p+w*1.10).r; c.b=cam(p+w*.90).b; }
  c=c*c; // cheap linear light
  float lum=dot(c,vec3(.3,.6,.1));
  vec3 lit=c*(1.-uDim)+(c*.85+lum*.15)*light*1.25*(1.-.7*smoothstep(.30,.85,lum)); // bright sky cannot be lit by a small source
  if(uRift==1){
    // The hand hides the cut: rough shape from the tracked bones, exact border from the skin colour.
    vec3 k=cam(p), sk=(cam(uSkin)+cam(uSkin+vec2(.012,0.))+cam(uSkin-vec2(0.,.012)))/3.;
    vec3 dk=k/(k.r+k.g+k.b+.08)-sk/(sk.r+sk.g+sk.b+.08); float like=exp(-dot(dk,dk)*420.)*exp(-abs(dot(k-sk,vec3(.33)))*1.6);
    float hand=smoothstep(.30,.55,texture(uHand,u).r*(.42+.9*like));
    vec4 rf=texture(uRiftT,u); lit=lit*(1.-rf.a*(1.-hand))+rf.rgb*(1.-hand);
  }
  vec4 fx=texture(uFx,u); vec3 bl=texture(uBloom,u).rgb;
  vec3 x=lit*(1.-fx.a)+fx.rgb+bl*uBloomK;
  x+=uFlash*(light*.16+.10);
  vec3 hi=max(x-.72,0.); x=min(x,.72)+.28*(1.-exp(-hi/.55));
  float grain=(hash(gl_FragCoord.xy+fract(uTime)*97.)-.5)*.022;
  o=vec4(sqrt(x)+grain,1.);
}
