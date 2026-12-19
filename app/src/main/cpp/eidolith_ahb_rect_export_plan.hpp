// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstdint>

namespace eidolith::ahb::rect {
struct Size { uint32_t width,height; };
constexpr bool valid(Size z) noexcept {
    return z.width && z.width<=192 && z.height && z.height<=128;
}
enum class Check { ok, extent, format_or_layers, sampled, overlay, color, disallowed };
struct Meta { Size size; uint32_t format,layers; uint64_t usage; };
struct Flags { uint32_t rgba8; uint64_t sampled,overlay,color,disallowed; };
constexpr Check check(Size z,bool color,Meta m,Flags f,bool actual) noexcept {
    if (!valid(z) || m.size.width!=z.width || m.size.height!=z.height) return Check::extent;
    if (m.layers!=1 || m.format!=f.rgba8) return Check::format_or_layers;
    if (m.usage&f.disallowed) return Check::disallowed;
    if (!(m.usage&f.sampled)) return Check::sampled;
    if (color && !(m.usage&f.color)) return Check::color;
    if (actual && !(m.usage&f.overlay)) return Check::overlay;
    return Check::ok;
}
constexpr bool same(Meta a,Meta b) noexcept {
    return a.size.width==b.size.width && a.size.height==b.size.height &&
           a.format==b.format && a.layers==b.layers && a.usage==b.usage;
}
struct MemoryFlags { uint32_t local,protectedBit,lazy,hostVisible; };
constexpr uint32_t memory_type(const uint32_t* flags,uint32_t count,uint32_t compatible,MemoryFlags f) noexcept {
    if (!flags || count>32) return UINT32_MAX;
    uint32_t fallback=UINT32_MAX;
    for (uint32_t i=0;i<count;++i) {
        if (!(compatible&(uint32_t(1)<<i))) continue;
        const auto x=flags[i];
        if (!(x&f.local) || (x&(f.protectedBit|f.lazy))) continue;
        if (!(x&f.hostVisible)) return i;
        if (fallback==UINT32_MAX) fallback=i;
    }
    return fallback;
}
}
