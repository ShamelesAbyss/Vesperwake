#version 450

layout(set = 0, binding = 0) uniform sampler2D u_terrain_atlas;
layout(set = 0, binding = 1) uniform sampler2D u_surveyor_atlas;
layout(set = 0, binding = 2) uniform sampler2D u_ui_atlas;
layout(set = 0, binding = 3) uniform sampler2D u_scene_atlas;

layout(location = 0) in vec2 in_uv;
layout(location = 1) in vec4 in_color;
layout(location = 2) flat in uint in_flags;
layout(location = 3) flat in vec2 in_fx_params; // x = time_secs, y = quality_tier
layout(location = 4) in vec2 in_local_uv;

layout(location = 0) out vec4 out_frag;

// Bits 9..13 avoid Vesperwake's kQuadFlagCritical at bit 8 (0x100u).
const uint FX_EMISSIVE_GLOW = 1u << 9u;
const uint FX_WATER_REFRACT_REFLECT = 1u << 10u;
const uint FX_VOLUMETRIC_FOG = 1u << 11u;
const uint FX_WEAPON_TRAIL = 1u << 12u;
const uint FX_PARTICLE = 1u << 13u;

void main() {
    uint tex_sel = in_flags & 0xffu;
    uint fx = in_flags & 0x3e00u;
    float time_s = in_fx_params.x;
    float quality = in_fx_params.y;
    vec2 uv = in_uv;

    // Pixel-quantized water refraction ripple when water FX flag is active on Medium+.
    if ((fx & FX_WATER_REFRACT_REFLECT) != 0u && quality >= 1.0) {
        float band = floor(in_local_uv.y * 8.0) / 8.0;
        float ripple = sin(band * 18.0 + time_s * 4.2) * 0.004;
        uv.x += ripple;
    }

    vec4 col = in_color;
    if (tex_sel == 1u) {
        vec4 texel = texture(u_terrain_atlas, uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    } else if (tex_sel == 2u) {
        vec4 texel = texture(u_surveyor_atlas, uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    } else if (tex_sel == 3u) {
        vec4 texel = texture(u_ui_atlas, uv);
        col = vec4(texel.rgb * in_color.rgb, texel.a * in_color.a);
    } else if (tex_sel == 4u) {
        col *= texture(u_scene_atlas, uv);
    } else if (tex_sel != 0u) {
        discard;
    }

    // Legacy fast-path: identical output when no LUMEN II FX bits are set.
    if (fx != 0u) {
        vec2 centered = in_local_uv - vec2(0.5);
        float d = length(centered);

        if ((fx & FX_PARTICLE) != 0u && tex_sel == 0u) {
            float mask = 1.0 - smoothstep(0.22, 0.52, d);
            col.a *= mask;
        }
        if ((fx & FX_WEAPON_TRAIL) != 0u) {
            float taper = clamp(1.0 - in_local_uv.x, 0.0, 1.0);
            float core = 1.0 - abs(centered.y) * 2.0;
            col.a *= taper * clamp(core, 0.0, 1.0);
            col.rgb += in_color.rgb * 0.35 * taper;
        }
        if ((fx & FX_WATER_REFRACT_REFLECT) != 0u) {
            float sheen = (1.0 - in_local_uv.y) * 0.22;
            float caustic = 0.06 * sin(in_local_uv.x * 20.0 + time_s * 3.1)
                                 * cos(in_local_uv.y * 12.0 - time_s * 2.4);
            col.rgb += vec3(0.45, 0.72, 0.95) * (sheen + max(caustic, 0.0));
        }
        if ((fx & FX_VOLUMETRIC_FOG) != 0u && quality >= 1.0) {
            float drift = 0.85 + 0.15 * sin(in_local_uv.x * 6.283 + time_s * 0.9);
            float edge = 1.0 - smoothstep(0.14, 0.52, d);
            col.a *= edge * drift;
        }
        if ((fx & FX_EMISSIVE_GLOW) != 0u) {
            float pulse = 0.92 + 0.12 * sin(time_s * 5.0 + uv.x * 9.0);
            float halo = clamp(1.0 - d * 1.4, 0.0, 1.0);
            col.rgb *= pulse;
            col.rgb += in_color.rgb * (0.28 * halo);
        }
    }

    if (col.a < 0.01) discard;
    out_frag = col;
}
