#include "eidolith_ahb_rect_bootstrap_policy.hpp"
#include <cstdio>
#include <cstdlib>
using namespace eidolith::ahb::rect_bootstrap;
constexpr bool verify(){
 Probe p{api(1,3),api(1,4),true,true,true,false,true};
 if(choose(p)!=Requirements::core13||entrypointAccepted(choose(p),false,true))return false;
 p.instanceApi=api(1,2);
 if(choose(p)!=Requirements::unavailable)return false;
 p.maintenanceExt=true;
 if(choose(p)!=Requirements::maintenance4||entrypointAccepted(choose(p),true,false))return false;
 p.maintenanceFeature=false;
 if(choose(p)!=Requirements::unavailable)return false;
 p.maintenanceFeature=true;p.foreign=false;
 if(choose(p)!=Requirements::unavailable)return false;
 p.foreign=true;p.compute=false;
 if(choose(p)!=Requirements::unavailable)return false;
 p.compute=true;p.physicalApi=api(1,0);
 if(choose(p)!=Requirements::unavailable)return false;
 p.physicalApi=api(1,3)|(1u<<29);
 return choose(p)==Requirements::unavailable && MaxDevices==16 && MaxFamilies==64 && MaxExtensions==256;
}
static_assert(verify());
int main(){if(!verify())std::abort();std::puts("EIDOLITH_RECT_BOOTSTRAP_POLICY_PASS");}
