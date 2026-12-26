#version 450

layout(push_constant) uniform Push {
    vec4 view_size_pad; // xy = logical View size (w, h), z = time_secs, w = quality_tier (0..3)
    vec4 pre_rot;       // (m00, m01, m10, m11)
} pc;

// Per-instance attributes (one quad per instance).
layout(location = 0) in vec4 in_rect_px;     // (x0, y0, x1, y1) in logical View pixels
layout(location = 1) in vec4 in_uv_rect;     // (u0, v0, u1, v1) in normalized atlas UVs
layout(location = 2) in vec4 in_color_top;   // linear/sRGB RGBA tint for top vertices
layout(location = 3) in vec4 in_color_bot;   // linear/sRGB RGBA tint for bottom vertices
layout(location = 4) in uint in_flags;       // low 8 bits: tex; bit 8: critical (stripped); bits 9..13: LUMEN II FX

layout(location = 0) out vec2 out_uv;
layout(location = 1) out vec4 out_color;
layout(location = 2) flat out uint out_flags;
layout(location = 3) flat out vec2 out_fx_params; // x = time_secs, y = quality_tier
layout(location = 4) out vec2 out_local_uv;

void main() {
    // 2 triangles covering unit quad (0,0)-(1,1)
    const vec2 corners[6] = vec2[](
        vec2(0.0, 0.0),
        vec2(1.0, 0.0),
        vec2(1.0, 1.0),
        vec2(0.0, 0.0),
        vec2(1.0, 1.0),
        vec2(0.0, 1.0)
    );
    vec2 c = corners[gl_VertexIndex];
    vec2 pos_px = mix(in_rect_px.xy, in_rect_px.zw, c);
    vec2 ndc = (pos_px / pc.view_size_pad.xy) * 2.0 - 1.0;

    // Apply Vulkan surface pre-rotation matrix exactly once in clip space.
    vec2 rot = vec2(
        pc.pre_rot.x * ndc.x + pc.pre_rot.y * ndc.y,
        pc.pre_rot.z * ndc.x + pc.pre_rot.w * ndc.y
    );

    gl_Position = vec4(rot, 0.0, 1.0);
    out_uv = mix(in_uv_rect.xy, in_uv_rect.zw, c);
    out_color = mix(in_color_top, in_color_bot, c.y);
    out_flags = in_flags;
    out_fx_params = pc.view_size_pad.zw;
    out_local_uv = c;
}
