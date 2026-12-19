#version 300 es
precision highp float; precision highp int;
flat in ivec4 fBox; flat in ivec4 fInk;
uniform ivec2 uSize; uniform highp sampler2D uAtlas;
out vec4 color;
void main(){
  if(fInk.x==-2){ color=vec4(vec3(fInk.yzw)/255.0,1); return; }
  ivec2 p=ivec2(int(gl_FragCoord.x),uSize.y-1-int(gl_FragCoord.y))-fBox.xy;
  ivec2 sub=clamp(((p*2+1)*24)/(fBox.zw*2),ivec2(0),ivec2(23));
  color=texelFetch(uAtlas,ivec2(fInk.x%16,fInk.x/16)*24+sub,0);
}
