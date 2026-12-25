#version 300 es
// Small volumes marched through turbulent noise. Output is premultiplied: rgb = emitted light, a = how much it hides.
precision highp float;
uniform sampler2D uNoise; uniform int uKind; uniform int uSteps; uniform int uOct;
uniform float uTime,uForm,uEnergy,uSpin,uT; uniform float uExt;
in vec2 q; out vec4 o;

float n3(vec3 x){ vec3 p=floor(x),f=fract(x); f=f*f*(3.-2.*f); vec2 u=p.xy+vec2(37.,239.)*p.z+f.xy; vec2 r=textureLod(uNoise,(u+.5)/256.,0.).yx; return mix(r.x,r.y,f.z); }
float fbm(vec3 p){ float a=.5,s=0.; for(int i=0;i<uOct;i++){ s+=a*n3(p); p=p*2.03+vec3(1.7,9.2,3.1); a*=.5; } return s/(1.-exp2(-float(uOct))); }
mat2 rot(float a){ float c=cos(a),s=sin(a); return mat2(c,-s,s,c); }
float hash(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }

// density in x, heat in y
vec2 red(vec3 p,float r){
  p.xy*=rot(uSpin*.7); p.xz*=rot(uSpin*.9);
  vec3 dir=p/max(r,.05);
  float n=fbm(p*2.6-dir*uTime*1.5);            // matter streaming outwards
  float ridge=1.-abs(2.*fbm(p*4.1+dir*-uTime*1.1+7.)-1.);
  float body=smoothstep(1.02,.30,r+(n-.5)*.95);
  float core=smoothstep(.44,.0,r);
  return vec2(body*(.35+1.2*n*n),core*1.0+pow(ridge,5.)*body*1.35);
}
vec2 blue(vec3 p,float r){
  p.yz*=rot(.5); p.xy*=rot(-.25);
  p.xz*=rot(uSpin*2.4/(.35+r)+uSpin);          // inner layers orbit faster, like real infall
  float s=fbm(vec3(p.x*1.4,p.y*5.5,p.z*1.4)+3.);
  float strands=pow(1.-abs(2.*s-1.),5.);
  float shell=smoothstep(1.04,.72,r)*smoothstep(.15,.85,r);
  float core=smoothstep(.50,.0,r);
  return vec2(shell*(.25+1.1*strands)+core*.7,core*1.1+strands*shell*.9);
}
vec2 purple(vec3 p,float r){
  p.xy*=rot(.35); p.xz*=rot(uSpin*1.9/(.4+r)); p.yz*=rot(uSpin*.6);
  float n=fbm(p*2.2+vec3(0.,uTime*.5,0.));
  float ridge=pow(1.-abs(2.*fbm(p*3.3-n*1.6)-1.),7.);
  float body=smoothstep(1.03,.55,r+(n-.5)*.35);
  float core=smoothstep(.34+.05*sin(uTime*7.),.0,r);
  return vec2(body*(.55+.9*n),core*1.6+ridge*body*smoothstep(.2,.8,r)*1.05);
}
vec2 boom(vec3 p,float r){
  p.xz*=rot(uT*1.5);
  float n=fbm(p*2.1-normalize(p+1e-4)*uT*1.6), m=fbm(p*5.2+n*2.);
  float edge=r+(n-.5)*1.1+(m-.5)*.35;
  float hollow=smoothstep(-.35+uT*1.1,.25+uT*.95,r);
  float body=smoothstep(1.,.62,edge)*hollow;
  float cool=1.-uT;
  return vec2(body*(1.6*cool+.12),body*pow(m,2.2)*3.*cool*cool*cool+smoothstep(.55,.0,r)*pow(cool,6.)*2.);
}

// Purple detonation: a hole that swallows the light, wrapped in a blazing torn shell.
vec2 ruin(vec3 p,float r){
  p.xz*=rot(uT*1.1); p.xy*=rot(.4);
  float n=fbm(p*1.9-normalize(p+1e-4)*uT*1.3), m=fbm(p*4.6+n*2.6);
  float cool=1.-uT, th=.13+.16*uT;
  float s=(r-.84+(n-.5)*.36)/th; float shell=exp(-s*s);
  float vein=pow(1.-abs(2.*m-1.),7.);
  float hole=smoothstep(.86,.60,r+(n-.5)*.3)*smoothstep(1.,.35,uT);
  float gone=smoothstep(uT*1.25-.35,uT*1.25,m+.12);        // burns away in patches
  return vec2((hole*4.2+shell*(1.5*cool+.25))*gone,(shell*(.95*cool*cool+.10)*pow(m*1.5,2.)+vein*(shell+hole*.35)*1.5*cool*cool+smoothstep(.55,.0,r)*pow(cool,16.)*3.)*gone);
}

void main(){
  float d=length(q); if(d>uExt) discard;
  bool blast=uKind>=3; int k=blast?uKind-3:uKind;
  vec3 deep=k==0?vec3(.42,.012,.016):k==1?vec3(.01,.07,.42):vec3(.14,.02,.36);
  vec3 mid =k==0?vec3(2.1,.13,.07):k==1?vec3(.10,.62,2.3):vec3(1.05,.20,2.2);
  vec3 hot =k==0?vec3(3.4,1.9,1.35):k==1?vec3(1.7,3.0,3.8):vec3(3.1,2.4,3.9);
  vec3 L=vec3(0.); float T=1.;
  float R=1.12;
  if(d<R){
    float h=sqrt(R*R-d*d), dz=2.*h/float(uSteps), z=-h+dz*(.25+.5*textureLod(uNoise,(q*9.+uTime*3.)/256.*4.,0.).r); // soft offset: white noise here showed up as square grain
    for(int i=0;i<uSteps;i++){
      vec3 p=vec3(q,z); float r=length(p);
      vec2 s=blast?(k==2?ruin(p,r):boom(p,r)):k==0?red(p,r):k==1?blue(p,r):purple(p,r);
      float den=s.x*dz*(blast?1.3:2.6), heat=s.y;
      vec3 e=mix(deep,mid,smoothstep(.05,.55,heat)); e=mix(e,hot,smoothstep(.55,1.35,heat));
      if(blast&&k==2) e*=(smoothstep(.03,.55,heat)*1.25+.02)*mix(.10+.5*pow(1.-uT,8.),1.15,smoothstep(.42,.92,d)); // face on you look into the hole, the fire is at its rim
      L+=T*e*(den*1.5+heat*dz*.95); T*=exp(-den); z+=dz;
    }
  }
  if(blast&&k==2){ L*=.46; L=L/(1.+dot(L,vec3(.33))*.38); }
  float a=(1.-T)*(k==1?.55:.85); if(blast)a=(1.-T)*(k==2?.93:.6);
  if(blast&&d>.55){ // shafts of light through the dust
    vec2 u=q/d; float c1=1.-uT; float s1=n3(vec3(u*4.2,uT*2.+3.)), s2=n3(vec3(u*13.,uT*3.));
    L+=T*mix(mid,hot,.35)*pow(s1*.7+s2*.5,4.)*exp(-(d-.55)*(1.1+uT*2.))*pow(c1,4.)*(k==2?1.3:.9);
  }
  // Air glow: tight and dim, the camera's own bloom does the rest.
  if(!blast){
    float g=max(d-.55,0.);
    L+=mid*(.16*exp(-g*3.6)+.05*exp(-g*1.5))*(.8+.2*uEnergy);
    if(k==2){ // breathing pressure front around the held mass
      float ph=fract(uTime*.55), rr=mix(1.35,2.75,ph), wob=(n3(vec3(q*2.4,uTime*1.4))-.5)*.10;
      float line=exp(-pow((d-rr+wob)*44.,2.));
      L+=vec3(.75,.42,1.5)*line*smoothstep(0.,.15,ph)*(1.-ph)*.75*smoothstep(.25,.8,n3(vec3(q*3.,uTime*2.)));
    }
  }
  float edge=1.-smoothstep(uExt*.7,uExt,d);
  float f=blast?1.:uForm;
  o=vec4(L*uEnergy*edge*f*f,a*f*edge);
}
