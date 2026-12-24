#version 300 es
// 4-tap box: keeps the small tracker image free of aliasing (aliasing shows up as landmark jitter).
precision mediump float;
uniform sampler2D uTex; uniform highp vec2 uStep; in highp vec2 v; out vec4 o;
void main(){ o=.25*(texture(uTex,v+uStep)+texture(uTex,v-uStep)+texture(uTex,v+vec2(uStep.x,-uStep.y))+texture(uTex,v+vec2(-uStep.x,uStep.y))); }
