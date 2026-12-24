#version 300 es
precision mediump float;
uniform sampler2D uTex; uniform highp vec2 uStep; in highp vec2 v; out vec4 o;
void main(){
  vec4 c=texture(uTex,v)*.227;
  c+=(texture(uTex,v+uStep*1.385)+texture(uTex,v-uStep*1.385))*.316;
  c+=(texture(uTex,v+uStep*3.231)+texture(uTex,v-uStep*3.231))*.0703;
  o=c;
}
