// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstddef>
#include <cstdint>
namespace eidolith::ahb::rect_bootstrap {
enum class Requirements { unavailable, core13, maintenance4 };
constexpr std::uint32_t api(unsigned major,unsigned minor){return major<<22u|minor<<12u;}
constexpr bool supports(std::uint32_t v,std::uint32_t minimum){return !(v>>29u)&&v>=minimum;}
constexpr std::uint32_t capped(std::uint32_t a,std::uint32_t b){return a<b?a:b;}
inline constexpr std::size_t MaxDevices=16,MaxFamilies=64,MaxExtensions=256;
struct Probe {std::uint32_t instanceApi,physicalApi;bool ahb,foreign,compute,maintenanceExt,maintenanceFeature;};
constexpr Requirements choose(Probe p){
 if(!supports(p.instanceApi,api(1,1))||!supports(p.physicalApi,api(1,1))||!p.ahb||!p.foreign||!p.compute||!p.maintenanceFeature)
    return Requirements::unavailable;
 if(capped(p.instanceApi,p.physicalApi)>=api(1,3)) return Requirements::core13;
 return p.maintenanceExt?Requirements::maintenance4:Requirements::unavailable;
}
constexpr bool entrypointAccepted(Requirements mode,bool core,bool khr){
 return mode==Requirements::core13?core:mode==Requirements::maintenance4&&khr;
}
}
