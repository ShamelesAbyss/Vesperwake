#version 300 es
precision highp float; precision highp int;
layout(location=0) in ivec4 box; layout(location=1) in ivec4 ink;
uniform ivec2 uSize;
flat out ivec4 fBox; flat out ivec4 fInk;
const vec2 pts[6]=vec2[6](vec2(0,0),vec2(1,0),vec2(0,1),vec2(0,1),vec2(1,0),vec2(1,1));
void main(){ vec2 q=vec2(box.xy)+vec2(box.zw)*pts[gl_VertexID]; vec2 ndc=q*2.0/vec2(uSize)-1.0; gl_Position=vec4(ndc.x,-ndc.y,0,1); fBox=box;fInk=ink; }
