// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstdint>
#include <limits>

namespace eidolith::direct_trace {
enum class Stage : int64_t {
    none=0, validate=1, exclusiveOwner=2, nativeWindow=3, instance=4,
    androidSurface=5, deviceQueue=6, capabilities=7, surfaceFormat=8,
    extent=9, device=10, swapchain=11, pipeline=12, open=13, packet=14,
    reset=15, acquire=16, acquireFence=17, commands=18, submit=19,
    present=20, renderFence=21, queueReceipt=22, producerCopy=23, queued=24
};
enum Field : uint32_t {
    version,generation,serial,stage,requestedW,requestedH,windowW,windowH,actualW,actualH,
    minimumW,minimumH,maximumW,maximumH,sourceFormat,swapFormat,colorSpace,transform,alpha,
    imageCount,maintenanceFences,acquireResult,acquireFenceResult,submitResult,
    presentResult,renderFenceResult,exceptionResult,fields
};
constexpr int64_t noResult=std::numeric_limits<int32_t>::min();
struct Trace {
    std::array<int64_t,fields> value{};
    constexpr void mark(Stage s) noexcept { value[stage]=static_cast<int64_t>(s); }
    constexpr void resetResults() noexcept {
        for(auto i=acquireResult;i<fields;i=static_cast<Field>(i+1)) value[i]=noResult;
    }
    constexpr void beginOpen(int64_t g) noexcept {
        value={};value[version]=1;value[generation]=g;
        resetResults();mark(Stage::validate);
    }
    constexpr void beginFrame(int64_t g,int64_t s) noexcept {
        if(value[generation]!=g) beginOpen(g);
        value[serial]=s;resetResults();mark(Stage::packet);
    }
    constexpr bool matches(int64_t g,int64_t s) const noexcept {
        return value[version]==1&&g>0&&s>=0&&value[generation]==g&&value[serial]==s;
    }
};
}
