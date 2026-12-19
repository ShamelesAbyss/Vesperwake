// SPDX-License-Identifier: Apache-2.0
#include "eidolith_sized_composition.hpp"
using namespace eidolith::sized_composition;
constexpr bool qualification() {
    const Identity id{5,2,19,{33,11,170,84}};
    const Witness witness{id,true,true};
    const Surface proper{true,true,true,{137,73},{137,73},{137,73},id.viewRegion};
    if(classify(false,true,id,proper,witness)!=Route::Canvas||
       classify(true,false,id,proper,witness)!=Route::Canvas) return false;
    if(classify(true,true,id,proper,witness)!=Route::QualifiedRegion) return false;
    auto s=proper; s.premultipliedAlphaSelected=false;
    if(classify(true,true,id,s,witness)!=Route::ProbeOnly)return false;
    s=proper; s.swapchain={274,146};
    if(classify(true,true,id,s,witness)!=Route::ProbeOnly)return false;
    s=proper;s.androidBuffer={73,137};
    if(classify(true,true,id,s,witness)!=Route::ProbeOnly)return false;
    s=proper;s.actualAndroidRegion.left++;
    if(classify(true,true,id,s,witness)!=Route::ProbeOnly)return false;
    s=proper;s.androidLayerNonOpaque=false;
    if(classify(true,true,id,s,witness)!=Route::ProbeOnly)return false;
    s=proper;s.transformIdentity=false;
    if(classify(true,true,id,s,witness)!=Route::ProbeOnly)return false;
    auto stale=witness;stale.identity.frameRevision++;
    if(classify(true,true,id,proper,stale)!=Route::AwaitWitness)return false;
    stale=witness;stale.identity.generation++;
    if(classify(true,true,id,proper,stale)!=Route::AwaitWitness)return false;
    stale=witness;stale.identity.artEpoch++;
    if(classify(true,true,id,proper,stale)!=Route::AwaitWitness)return false;
    stale=witness;stale.observedPremultipliedComposite=false;
    return classify(true,true,id,proper,stale)==Route::AwaitWitness;
}
static_assert(qualification(),"superseded or non-composited surface must not cover Canvas");
