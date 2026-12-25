#version 300 es
// Four neighbouring grey values in one RGBA pixel, so a 144x256 picture is read back as 36 KB.
precision highp float;
uniform sampler2D uTex; uniform float uW; in vec2 v; out vec4 o;
void main(){
  float x=floor(gl_FragCoord.x)*4.; const vec3 k=vec3(.30,.59,.11);
  o=vec4(dot(texture(uTex,vec2((x+.5)/uW,v.y)).rgb,k),dot(texture(uTex,vec2((x+1.5)/uW,v.y)).rgb,k),dot(texture(uTex,vec2((x+2.5)/uW,v.y)).rgb,k),dot(texture(uTex,vec2((x+3.5)/uW,v.y)).rgb,k));
}
