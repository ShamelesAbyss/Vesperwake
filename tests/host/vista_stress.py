# SPDX-License-Identifier: Apache-2.0
"""Generate a host stress test from the Android instance builder itself."""
from pathlib import Path
import sys

source = Path("app/src/main/cpp/eidolith_lumen_vk.cpp").read_text(encoding="utf8")


def part(start, end):
    i = source.index(start)
    return source[i:source.index(end, i)]


Path(sys.argv[1]).write_text(r"""
#include <cassert>
#include <cstring>
#include <vector>
#include <limits>
#include <string>
#include <chrono>
#include <cstdio>
#include <cmath>
#include "eidolith_lumen_budget.hpp"
#include "eidolith_ruins.hpp"
#include "eidolith_wild.hpp"
#include "eidolith_grove.hpp"
#include "eidolith_vitrial.hpp"
#include "eidolith_vista_ledger.hpp"
#include "eidolith_hearth.hpp"
#include "eidolith_beds.hpp"
#include "eidolith_strata.hpp"
#include "eidolith_waterlight.hpp"
using namespace eidolith::lumen;
""" + part("constexpr int32_t kTilePx", "constexpr uint64_t kFrameWaitTimeoutNs") +
    part("struct QuadInstance {", "struct PushConstants") + r"""
struct Host {
    int atlas_gpu_w=strata::width,atlas_gpu_h=strata::height;
    struct Texture { bool resident=false; int w=0,h=0; } scene_tex, surveyor_tex;
""" + part("    mutable foundry::Playback foundry_clock", "#ifdef VESPER_RIVER_OWNERS") +
    part("    struct PendingFrame {", "    mutable std::mutex") +
    part("    uint32_t buildQuadInstances(", "    void workerRenderFrame(") + r"""
};
int main(){
    static_assert(elapsedGpuUs(0xfffffffe,2,32,1000)==4);
    static_assert(elapsedGpuUs(UINT64_MAX,0,64,1000)==1);
    static_assert(elapsedGpuUs(1,7,0,1000)==-1);
    static_assert(elapsedGpuUs(1,7,1,0)==-1);
    // Model a heap that fits two baseline slots but not a mixed pair.
    for(int budget:{0,1600,8192,9000,16384}){
        int held=0;
        unsigned slots[2]{};
        auto cap=bookVistaSlots(slots,8192,800,[&](unsigned& s,unsigned n){
            assert(!s);
            if(held+int(n)>budget)return SlotResult::Pressure;
            s=n;held+=int(n);return SlotResult::Ready;
        },[&](unsigned& s){held-=int(s);s=0;});
        assert(held==int(2*cap) && slots[0]==cap && slots[1]==cap);
        assert(cap==(budget>=16384?8192u:budget>=1600?800u:0u));
    }
    Host renderer;
    Host::PendingFrame f;
    f.cols=f.rows=128;
    f.daylight=.73f;
    f.terrain_ids.assign(kMaxTiles,-1);
    f.light_levels.assign(kMaxTiles,0x8f);
    f.fg_quads.resize(kTotalOverlayQuadBudget);
    f.fg_quads.back().x0=12345;
    f.bg_quads.resize(kMaxOverlayQuads);
    auto& gate=f.bg_quads.front();
    gate.flags=strata::kCommand;
    assert(vistaAllowance(NAN,8192)==800 && vistaAllowance(-1,8192)==800);
    assert(vistaAllowance(8192,800)==800 && vistaAllowance(16384,8192)==800);
    const unsigned tiers[]={800,1600,2048,4096,8192};
    for(unsigned budget:tiers){
        gate.y1=float(budget);
        unsigned peak=0;
        std::vector<double> durations;
        for(unsigned cap:{800u,kVistaMaximum}){
            const unsigned count=instancesFor(cap);
            std::vector<QuadInstance> quads(count+2);
            quads.front().flags=191;
            quads.back().flags=897;
            for(unsigned i=0;i<240;++i){
                const int style=int(i%21);
                if(style==6)continue;
                f.view_w=i%2?1482:2160;
                f.view_h=i%2?1340:960;
                f.tile_pitch_px=i%4?12.f:26.f;
                for(int j=1;j<=3;++j){
                    f.bg_quads[j]=QuadInstance{.01f*i,700,26,float(i),.54f,1,
                        float(j==2?5:style),237,12,.2f,.4f,.3f,.5f,j==1?0.f:.5f,1,1,kVistaCommand};
                }
                VistaLedger info{};
                auto begin=std::chrono::steady_clock::now();
                auto n=renderer.buildQuadInstances(quads.data()+1,f,cap,&info);
                auto end=std::chrono::steady_clock::now();
                assert(n==info.instances && n<=count && n>0);
                assert(info.terrain>0 && info.terrain<=kMaxTiles*2);
                assert(info.views==2 && info.vista>0 && info.allowance==std::min(budget,cap));
                assert(info.vista<=2*info.allowance && info.foreground==kTotalOverlayQuadBudget);
                assert(info.tried==info.vista+info.culled+info.cut+info.deferred);
                assert(info.vista+info.back+info.terrain+info.trees+info.creatures+info.foreground==n);
                assert(quads[n].x0==12345 && quads.front().flags==191 && quads.back().flags==897);
                if(cap==kVistaMaximum && i>=20){
                    peak=std::max(peak,n);
                    durations.push_back(std::chrono::duration<double,std::micro>(end-begin).count());
                }
            }
        }
        std::sort(durations.begin(),durations.end());
        auto t=[&](size_t p){return durations[(durations.size()-1)*p/100];};
        std::printf("VISTA_STRESS cap=%u peak=%u instances=%u bytes=%zu cpu_us=%.1f/%.1f/%.1f/%.1f\n",
            budget,peak,kMaxInstances,kMaxInstances*sizeof(QuadInstance),t(50),t(95),t(99),t(100));
    }
    std::vector<QuadInstance> out(kMaxInstances);
    // Keep both planes saturated. Compare each deferred part byte for
    // byte with the same linked tree behind the fog. The same renderer
    // then serves a dark frame, so stale wings would also fail this test.
    {
        f.view_w=988; f.view_h=870;
        f.tile_pitch_px=36.f;
        const unsigned last=kTotalOverlayQuadBudget-1;
        f.fg_quads[last-2].x0=333;
        auto& mark=f.fg_quads[last-1];
        const unsigned flag=(sporelight::lit|sporelight::relay|1)<<16;
        auto& root=f.bg_quads[4];
        root=QuadInstance{382,460,36,49,2,15,3,-1,float(flag|474),0,0,0,0,0,0,1,kTreeCommand};
        for(bool linked:{true,false}) {
            if(!linked)root.tr-=float(sporelight::relay<<16);
            QuadInstance original[kTreeBudget]{};
            const auto cuts=drawTree(root,original,kTreeBudget,988,870);
            assert(cuts>=14);
            VistaLedger wall{},light{};
            mark.flags=0;
            const auto a=renderer.buildQuadInstances(out.data(),f,kVistaBudget,&wall);
            assert(wall.trees==cuts && wall.foreground==kTotalOverlayQuadBudget && out[a-1].x0==12345);
            mark.flags=kTreeCommand;
            const auto b=renderer.buildQuadInstances(out.data(),f,kVistaBudget,&light);
            const unsigned count=linked?14u:0u;
            assert(a==b+1 && light.trees+count==cuts && light.foreground==last+count);
            assert(out[b-1].x0==12345 && out[b-2-count].x0==333);
            assert(!std::memcmp(out.data()+b-1-count,original+cuts-count,count*sizeof(QuadInstance)));
            assert(!renderer.wingLight.count && light.instances==b);
        }
        std::puts("WING_PLANES_PASS full cave, fog, moth, Hero, dark frame");
    }
    // One ordinary tile per visible cell. Compare shared cuts against
    // independent per-tile projection, including both clipping boundaries.
    Host::PendingFrame pan;
    pan.view_w=541;
    pan.view_h=800;
    pan.rows=3;
    pan.terrain_ids.assign(3*kMaxColsRows,0);
    for(int cols:{1,37,kMaxColsRows})for(float pitch:{1.f,12.f,18.37f,52.125f}){
        pan.cols=cols;
        pan.tile_pitch_px=pitch;
        for(float origin:{-cols*pitch,-pitch,-.75f,0.f,17.61f,540.75f,541.f}){
            pan.origin_x=origin;
            const auto n=renderer.buildQuadInstances(out.data(),pan);
            unsigned at=1; // Background gradient
            for(int row=0;row<pan.rows;++row)for(int col=0;col<cols;++col){
                const auto l=std::floor(origin+col*pitch);
                const auto r=std::floor(origin+(col+1)*pitch);
                if(r<=0 || l>=pan.view_w)continue;
                assert(at<n && out[at].flags==1);
                assert(out[at].x0==l && out[at].x1==r && out[at].y0==std::floor(row*pitch));
                ++at;
            }
            assert(at==n);
        }
    }
    f.bg_quads.push_back({});
    assert(renderer.buildQuadInstances(out.data(),f)==0);
    f.bg_quads.pop_back();
    f.fg_quads.push_back({});
    assert(renderer.buildQuadInstances(out.data(),f)==0);
}
""", encoding="utf8")
