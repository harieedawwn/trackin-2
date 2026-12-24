#version 300 es
precision mediump float;
in highp vec2 q; flat in highp float len; in vec4 col; out vec4 o;
void main(){
  highp vec2 p=vec2(q.x-clamp(q.x,0.,len),q.y); float d=dot(p,p);
  float soft=exp(-d*1.6); float solid=smoothstep(1.05,.85,max(abs(q.y)*1.3,abs(q.x-len*.5+q.y*.35)/(len*.5+.6)))*col.a; // broken, not round
  o=vec4(col.rgb*(col.a>.0?solid:soft),solid);
}
