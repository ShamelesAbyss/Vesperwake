#version 300 es
precision highp int;
precision highp float;
uniform highp usampler2D scene;
out vec4 color;
uint word(int i) { return texelFetch(scene,ivec2(i%512,i/512),0).r; }
// Expand both includes before glShaderSource.
#include "../app/src/main/cpp/aurora_pixels.h"
#include "expedition.glsl"
void main() {
    uint c=expedition(int(gl_FragCoord.x),field(15)-1-int(gl_FragCoord.y));
    color=vec4(uvec4(c,c>>8u,c>>16u,255u)&255u)/255.0;
}
