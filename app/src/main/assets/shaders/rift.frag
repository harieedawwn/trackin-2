#version 300 es
// The cut: every pixel is a ray from the lens. Where it passes through the opening it goes on into another place,
// past the torn edge (which has thickness) and through fog, stars and an eclipse that lie metres behind it.
precision highp float;
uniform sampler2D uNoise;
uniform vec3 uM,uA,uB,uN; // centre, along, across, normal towards the lens; camera space, metres
uniform float uH,uW,uTan,uAspect,uTime,uForm,uDmg,uSeed,uOpen; uniform int uSteps,uOct;
in vec2 v; out vec4 o;
float n3(vec3 x){ vec3 p=floor(x),f=fract(x); f=f*f*(3.-2.*f); vec2 u=p.xy+vec2(37.,239.)*p.z+f.xy; vec2 r=textureLod(uNoise,(u+.5)/256.,0.).yx; return mix(r.x,r.y,f.z); }
float fbm(vec3 p){ float a=.5,s=0.; for(int i=0;i<uOct;i++){ s+=a*n3(p); p=p*2.03+vec3(1.7,9.2,3.1); a*=.5; } return s/(1.-exp2(-float(uOct))); }
float h1(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }
vec2 h2(vec2 p){ return vec2(h1(p),h1(p+7.7)); }
float rag(float s,float z){ return (n3(vec3(s*9.+uSeed,z*5.,uSeed))-.5)*.10+(n3(vec3(s*31.,z*14.,uSeed+4.))-.5)*.045; }
// half width of the opening at s, z deep into the wall
float hw(float s,float z){ float k=max(1.-s*s,0.); return uW*k+rag(s,z)*min(k*2.5,1.)*min(uW*4.,1.); }
void main(){
  vec3 d=vec3((v.x-.5)*uAspect*2.*uTan,(v.y-.5)*2.*uTan,1.);
  float dn=dot(d,uN); if(dn>-1e-3){ o=vec4(0.); return; }
  float t=dot(uM,uN)/dn; if(t<.02){ o=vec4(0.); return; }
  vec3 P=(d*t-uM)/uH; vec2 q=vec2(dot(P,uA),dot(P,uB));
  if(abs(q.x)>1.5||abs(q.y)>uW+.8){ o=vec4(0.); return; }
  vec3 dr=vec3(dot(d,uA),dot(d,uB),-dn); vec2 k=dr.xy/dr.z; // sideways travel per unit of depth
  float w0=hw(q.x,0.), slope=2.*uW*abs(q.x), e=(abs(q.y)-w0)/sqrt(1.+slope*slope);
  if(abs(q.x)>1.) e=length(vec2(abs(q.x)-1.,q.y));
  float tear=uDmg*1.25-n3(vec3(q*5.,uTime*.8+uSeed)); // damage eats holes from the edge inwards
  float in0=smoothstep(.006,-.006,e)*step(abs(q.x),1.)*step(.002,uW)*smoothstep(.12,-.05,tear-.10);
  vec3 L=vec3(0.); float A=0.;
  if(in0>0.){
    float hit=-1.; const float TH=.34; int N=max(uSteps,7);
    float j=h1(gl_FragCoord.xy+fract(uTime)*31.);
    for(int i=0;i<N;i++){ float z=TH*(float(i)+j)/float(N); vec2 p=q+k*z; if(abs(p.y)>hw(p.x,z)*(1.-z*.75)||abs(p.x)>1.-z*.35){ hit=z; break; } }
    if(hit>=0.){
      // torn wall: layered like slate, lit from the void behind
      vec2 p=q+k*hit; float lay=n3(vec3(p.x*7.,hit*46.,uSeed)); float vein=pow(1.-abs(2.*n3(vec3(p.x*16.,hit*20.,uSeed+9.))-1.),7.);
      float dp=hit/TH;
      L=mix(vec3(.30,.50,.60),vec3(.015,.035,.06),smoothstep(0.,.35,dp))*(.15+1.1*lay)+vec3(.35,1.1,1.5)*vein*(1.-dp)*.6+vec3(.10,.16,.24)*dp*lay;
    } else {
      vec3 c=vec3(0.); float T=1.; int M=max(uSteps*2/3,5);
      for(int i=0;i<M;i++){
        float f=(float(i)+j*.8)/float(M), z=.45+7.*f*f; vec2 p=q+k*z;
        vec3 x=vec3(p*.75,z*.5); float g=fbm(x+vec3(uSeed,uTime*.035,uTime*.05)); float s=fbm(x*2.3-g*2.2+3.);
        float den=smoothstep(.50,.84,g*.68+s*.40);
        vec3 col=mix(vec3(.01,.05,.12),vec3(.05,.34,.44),smoothstep(.35,.75,s)); col=mix(col,vec3(.62,.36,.18),smoothstep(.52,.74,g)*.7);
        c+=T*col*den*4.2/float(M)*(1.3-f*.7); T*=1.-den*2.2/float(M);
      }
      // eclipse far behind: slides against the edges as you move, which is what sells the depth
      vec2 p5=q+k*5.2, pc=p5-vec2(.62,.42); float r=length(pc)/.74, an=atan(pc.y,pc.x);
      float lit=pow(max(dot(pc/max(length(pc),1e-3),normalize(vec2(-.85,-.55))),0.),2.2); // lit from one side only
      float ray=n3(vec3(cos(an)*3.1,sin(an)*3.1,uTime*.12))*.7+n3(vec3(cos(an)*9.,sin(an)*9.,uTime*.2+3.))*.5;
      float disk=smoothstep(1.03,.98,r);
      vec3 cor=(vec3(1.7,1.35,.95)*exp(-max(r-1.,0.)*34.)*1.7+vec3(.75,.50,.32)*exp(-max(r-1.,0.)*4.)*(.35+ray*ray*.6))*lit;
      c=c*.62*(1.-disk*.985)+cor*(1.-disk)*(.45+.55*T)+vec3(1.1,.8,.5)*disk*lit*exp(-max(1.-r,0.)*30.)*.8;
      for(int i=0;i<3;i++){ // stars at three depths
        float z=3.+float(i)*3.2; vec2 g=(q+k*z)*(9.+float(i)*5.), id=floor(g); vec2 h=h2(id+float(i)*17.); vec2 f=fract(g)-.15-.7*h;
        float b=step(.72,h1(id+3.3)); float tw=.65+.35*sin(uTime*(1.+3.*h.x)+h.y*6.28);
        c+=vec3(.85,.95,1.1)*b*tw*exp(-dot(f,f)*(420.+300.*h.y))*2.4*(1.-disk)*T;
      }
      L=c+vec3(.03,.12,.17)*exp(e*20.); // light creeping in along the edge
    }
    A=in0;
  }
  // edge: a hair of light, uneven, with a faint leak into the room
  float ed=abs(e), wv=.35+1.1*n3(vec3(q.x*7.+uSeed,q.y*3.,uTime*.9)), end=smoothstep(1.04,.90,abs(q.x));
  float op=smoothstep(.0,.25,uOpen);
  vec3 rim=vec3(1.1,1.8,2.1)*exp(-ed*230.)*wv*wv+vec3(.12,.46,.62)*exp(-ed*30.)*.28*wv+vec3(.05,.22,.30)*exp(-max(e,0.)*5.)*.10;
  L=L*in0+rim*end*op;
  L=max(L-.03,0.)*1.08;
  float f=clamp(uForm,0.,1.); f*=f;
  o=vec4(L*f,A*f);
}
