#version 300 es
uniform vec3 uOrb; uniform float uAspect; uniform float uExt; out vec2 q;
void main(){ vec2 k=vec2(float(gl_VertexID&1),float(gl_VertexID>>1))*2.-1.; q=k*uExt; vec2 p=uOrb.xy+q*uOrb.z; gl_Position=vec4(p.x/uAspect*2.-1.,p.y*2.-1.,0.,1.); }
