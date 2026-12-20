#version 450

layout(set = 0, binding = 0) uniform sampler2D u_atlas;

layout(location = 0) in vec2 in_uv;
layout(location = 1) in vec4 in_color;
layout(location = 2) flat in uint in_flags;

layout(location = 0) out vec4 out_frag;

void main() {
    vec4 col = in_color;
    if ((in_flags & 1u) != 0u) {
        vec4 texel = texture(u_atlas, in_uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    }
    if (col.a < 0.01) discard;
    out_frag = col;
}
