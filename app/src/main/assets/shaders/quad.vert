#version 300 es
// Full-screen triangle. v.y = 0 is the first row of the target (image top inside FBOs).
out vec2 v;
void main(){ vec2 p=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2)); v=p; gl_Position=vec4(p*2.-1.,0.,1.); }
