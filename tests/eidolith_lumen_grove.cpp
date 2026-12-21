// SPDX-License-Identifier: Apache-2.0
#include "eidolith_grove.hpp"
#include "eidolith_hearth.hpp"
#include <array>
#include <bitset>
#include <cassert>
#include <cstdio>
#include <limits>
#include <fstream>
#include <vector>
struct Instance {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
// The normal run measures geometric overlap. To measure real alpha,
// decompress app/src/main/assets/prisma/lanternfen.rgba.gz and pass that
// raw 512x512 RGBA file as the first argument to this executable.
static void crowns(const char* path){
    using namespace eidolith::lumen;
    std::vector<unsigned char> page;
    if(path) {
        page.resize(512*512*4);
        std::ifstream file(path,std::ios::binary);
        file.read(reinterpret_cast<char*>(page.data()),page.size());
        assert(file && file.peek()==std::char_traits<char>::eof());
    }
    static constexpr int pitch=18,w=16*pitch;
    auto mask=[&](Instance tree){
        std::array<Instance,kTreeBudget> batch{};
        const auto n=drawTree(tree,batch.data(),kTreeBudget,float(w),float(w));
        std::bitset<w*w> bits;
        for(unsigned j=0;j<n;++j){
            const auto& p=batch[j];
            for(int y=int(std::ceil(p.y0-.5f));y<int(std::ceil(p.y1-.5f));++y){
                for(int x=int(std::ceil(p.x0-.5f));x<int(std::ceil(p.x1-.5f));++x){
                    assert(x>=0 && y>=0 && x<w && y<w);
                    if(p.flags==4 && !page.empty()){
                        const float a=(x+.5f-p.x0)/(p.x1-p.x0), b=(y+.5f-p.y0)/(p.y1-p.y0);
                        const int u=int((p.u0+(p.u1-p.u0)*a)*512);
                        const int v=int((p.v0+(p.v1-p.v0)*b)*512);
                        assert(u>=0 && u<512 && v>=0 && v<512);
                        if(page[4*(v*512+u)+3]<128)continue;
                    }
                    bits.set(y*w+x);
                }
            }
        }
        assert(bits.test((w-pitch-1)*w+int(tree.x0)));
        return bits;
    };
    for(int sp:{9,13,8}){
        unsigned key=54821371u;
        auto next=[&](){key=key*1664525u+1013904223u;return key>>16;};
        double coverage=0;
        for(int i=0;i<96;i++){
            const auto f=next(),m=next();
            Instance a{w/2-2*pitch,w-pitch,pitch,float((i*7)%240),2,float(sp),3,
                       (f&1u)?1.f:-1.f,float(f),0,0,0,0,0,0,1,9};
            Instance b=a;
            b.x0+=4*pitch;b.tr=float(m);b.v1=(m&1u)?1.f:-1.f;
            auto near=mask(a),far=mask(b);
            // Keep substantial cover while breaking up continuous bands.
            assert(near.count()>pitch*pitch*5);
            coverage+=double((near&far).count())/std::min(near.count(),far.count());
        }
        const double mean=100*coverage/96.;
        std::printf("GRV1 species %d mean %s overlap %.2f%% for 96 pairs\n",
                    sp,path?"opaque":"bounds",mean);
        assert(mean<(path ? 8.0 : 16.0));
    }
}

int main(int argc,char** argv){
    crowns(argc>1 ? argv[1] : nullptr);
    using eidolith::lumen::drawTree;
    using namespace eidolith::lumen;
    std::array<Instance,kHearthBudget+1> house{};
    for(int style=19;style<=22;style++)for(int tick=0;tick<240;tick++){
        Instance q{270,400,26,float(tick),float(style),float(tick),0,0,0,0,0,0,0,0,0,1,10};
        house.back().flags=999;
        assert(!drawHearth(q,house.data(),kHearthBudget-1,540,1200));
        const auto count=drawHearth(q,house.data(),kHearthBudget,540,1200);
        assert(count>50 && count<=kHearthBudget && house.back().flags==999);
        for(unsigned j=0;j<count;++j){
            const auto& p=house[j];
            assert(p.x0<p.x1 && p.y0<p.y1 && !p.flags && p.ta>=0 && p.ta<=1);
        }
        q.flags=9; assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        q.flags=10; q.u0+=.5f; assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        q.u0=22; q.x0=std::numeric_limits<float>::infinity();
        assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
    }
    for(int mask=0;mask<1024;mask++)for(int tick:{0,35,129,239}){
        Instance q{270,400,26,float(tick),22,255,float(mask),0,0,0,0,0,0,0,0,1,10};
        house.back().flags=999;
        const auto n=drawHearth(q,house.data(),kHearthBudget,540,1200);
        assert(n==70+(mask?8+std::bitset<10>(mask).count():0));
        assert(n<=kHearthBudget && house.back().flags==999);
        for(unsigned i=0;i<n;++i){
            const auto& p=house[i];
            assert(p.x0<p.x1 && p.y0<p.y1 && !p.flags && p.ta>=0 && p.ta<=1);
        }
        q.u0=21;
        if(mask)assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        q.u0=22;
        for(float bad:{-1.f,.5f,1024.f}){
            q.u1=bad;
            assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        }
    }
    puts("960 cabin frames and 4096 victory-mask poses, guards and bounds");
    unsigned peak=0;
    std::array<Instance,kTreeBudget+1> out{};
    // Ignore palette and texture identity. Even with one shared age, lean,
    // tick and root key every family must occupy a distinct coarse outline.
    std::array<std::bitset<96*96>,20> masks{};
    for(int species=0;species<20;++species){
        Instance tree{48,90,7,0,2,float(species+1),3,1,4321,0,0,0,0,0,0,1,9};
        const unsigned count=drawTree(tree,out.data(),kTreeBudget,96,96);
        int knots=0;
        for(unsigned j=0;j<count;++j){
            const auto& q=out[j];
            if(q.flags==4 && q.v0==320.f/512.f && q.v1==342.f/512.f)++knots;
            for(int y=0;y<96;++y)for(int x=0;x<96;++x)
                if(q.x0<=x&&x<q.x1&&q.y0<=y&&y<q.y1)masks[species].set(y*96+x);
        }
        assert(knots==2);
        for(int prev=0;prev<species;++prev)
            assert((masks[species]^masks[prev]).count()>24);
        tree.v0+=.5f;
        assert(!drawTree(tree,out.data(),kTreeBudget,96,96));
    }
    puts("20 distinct tree geometry masks at fixed age and variation");
    for(int i=1;i<=20;i++)for(int stage=1;stage<=7;stage++)
    for(int dir:{-1,1})for(int frame=1;frame<=20;frame++){
        Instance a{540,460,26,float(frame*11),float(stage),float(i),2,float(frame*dir),32717,0,0,0,0,0,0,1,9};
        out[kTreeBudget].flags=999;
        assert(!drawTree(a,out.data(),kTreeBudget-1,1040,850));
        auto n=drawTree(a,out.data(),kTreeBudget,1040,850);
        assert(n>0&&n<=kTreeBudget&&out[kTreeBudget].flags==999);
        peak=std::max(n,peak);
        for(unsigned j=0;j<n;j++){
            auto q=out[j];
            assert(q.x0<=q.x1 && q.y0<=q.y1);
            assert(q.flags==0||q.flags==4);
            assert(q.ta==1.f && q.ba==1.f);
            if(q.flags==4)assert(q.u0>=0&&q.u0<=1&&q.u1<=1&&q.u1>=0&&q.v0>=0&&q.v1<=1);
        }
        a.ba=2;
        assert(!drawTree(a,out.data(),kTreeBudget,1040,850));
        a.ba=1;a.u0=std::numeric_limits<float>::quiet_NaN();
        assert(!drawTree(a,out.data(),kTreeBudget,1040,850));
    }
    printf("RRT1 5600 poses peak %u / 60 per tree\n",peak);
}
