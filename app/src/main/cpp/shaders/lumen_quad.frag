#version 450

layout(set = 0, binding = 0) uniform sampler2D u_terrain_atlas;
layout(set = 0, binding = 1) uniform sampler2D u_surveyor_atlas;
layout(set = 0, binding = 2) uniform sampler2D u_ui_atlas;
layout(set = 0, binding = 3) uniform sampler2D u_scene_atlas;

layout(location = 0) in vec2 in_uv;
layout(location = 1) in vec4 in_color;
layout(location = 2) flat in uint in_flags;

layout(location = 0) out vec4 out_frag;

void main() {
    uint tex_sel = in_flags & 0xffu;
    vec4 col = in_color;
    if (tex_sel == 1u) {
        vec4 texel = texture(u_terrain_atlas, in_uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    } else if (tex_sel == 2u) {
        vec4 texel = texture(u_surveyor_atlas, in_uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    } else if (tex_sel == 3u) {
        vec4 texel = texture(u_ui_atlas, in_uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    } else if (tex_sel == 4u) {
        col *= texture(u_scene_atlas, in_uv);
    } else if (tex_sel != 0u) {
        discard;
    }
    if (col.a < 0.01) discard;
    out_frag = col;
}
