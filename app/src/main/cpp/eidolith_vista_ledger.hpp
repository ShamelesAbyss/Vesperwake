// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <limits>

// Frame-local telemetry. Worker publishes it as one plain value under mu
// only after the present succeeds. Formatting runs on diagnostic reads.
namespace eidolith::lumen {
constexpr unsigned vistaAllowance(float requested, unsigned allocated) noexcept {
    // No arbitrary floats, negative values or NaN may reach buffer arithmetic.
    for (unsigned n : {8192u,4096u,2048u,1600u,800u})
        if (requested==float(n)) return std::min(n,allocated);
    return std::min(800u,allocated);
}
// Unsubmitted slot set only. Never retain half of a high/low pair.
// The caller creates the fences and command buffers just once.
enum class SlotResult { Ready, Pressure, Failure };
template<class Slots, class Allocate, class Release>
unsigned bookVistaSlots(Slots& slots,unsigned high,unsigned low,Allocate allocate,Release release) noexcept {
    for(auto cap:{high,low}){
        SlotResult status=SlotResult::Ready;
        for(auto& s:slots){
            status=allocate(s,cap);
            if(status!=SlotResult::Ready)break;
        }
        if(status==SlotResult::Ready)return cap;
        for(auto& s:slots)release(s);
        if(status==SlotResult::Failure || cap==low)break;
    }
    return 0;
}
// Vulkan timestamps wrap at the queue family's valid bit count.
constexpr int64_t elapsedGpuUs(uint64_t a,uint64_t b,unsigned bits,double period) noexcept {
    if(bits==0 || bits>64 || !(period>0))return -1;
    const uint64_t mask=bits==64?~uint64_t(0):((uint64_t(1)<<bits)-1);
    const double us=double((b-a)&mask)*period/1000.0;
    if(!(us<double(std::numeric_limits<int64_t>::max())))return -1;
    return static_cast<int64_t>(us);
}
struct VistaLedger {
    unsigned allocated{}, allowance{}, capacity{}, instances{}, views{}, vista{}, tried{}, cut{}, deferred{}, culled{};
    unsigned terrain{}, trees{}, creatures{}, foreground{}, back{}, peaks{}, requests{}, draws{};
    uint64_t bytes{}, cpu{};
    template<typename S> void add(const S& s) noexcept {
        ++views; vista+=s.emitted; tried+=s.attempted; cut+=s.dropped;
        deferred+=s.deferred; culled+=s.culled;
    }
    void peak(const VistaLedger& last) noexcept {
        peaks=std::max(last.peaks,vista);
        requests=std::max(last.requests,tried);
    }
    template<typename T> void append(T& json) const {
        char buf[1024];
        const int len=std::snprintf(buf,sizeof(buf),
            ",\"scenery\":{\"allocated_per_sky\":%u,\"limit_per_sky\":%u,\"slot_instances\":%u,"
            "\"instances\":%u,\"skies\":%u,\"emitted\":%u,\"attempted\":%u,\"dropped\":%u,\"deferred\":%u,"
            "\"culled\":%u,\"peak_emitted\":%u,\"peak_attempted\":%u,\"draw_calls\":%u,\"terrain\":%u,"
            "\"trees\":%u,\"creatures\":%u,\"foreground\":%u,\"other_scenery\":%u,"
            "\"vk_instance_bytes\":%llu,\"prepare_us\":%llu}",
            allocated,allowance,capacity,instances,views,vista,tried,cut,deferred,culled,peaks,requests,draws,
            terrain,trees,creatures,foreground,back,static_cast<unsigned long long>(bytes),static_cast<unsigned long long>(cpu));
        if(len>0 && size_t(len)<sizeof(buf))json.append(buf,size_t(len));
    }
};
}
