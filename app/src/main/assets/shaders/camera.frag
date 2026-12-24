#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
// Camera stream to an upright RGBA frame (row 0 = top). uRot: extra quarter turns for odd sensors.
precision highp float;
uniform samplerExternalOES uTex; uniform mat4 uM; uniform int uRot;
in vec2 v; out vec4 o;
void main(){
  vec2 p=v;
  for(int i=0;i<uRot;i++) p=vec2(p.y,1.-p.x);
  o=vec4(texture(uTex,(uM*vec4(p.x,1.-p.y,0.,1.)).xy).rgb,1.);
}
