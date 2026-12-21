// SPDX-License-Identifier: Apache-2.0
#include "eidolith_grove.hpp"
#include <array>
#include <bitset>
#include <cassert>
#include <cstdio>
#include <limits>
struct Instance {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
int main(){
    using eidolith::lumen::drawTree;
    unsigned peak=0;
    std::array<Instance,45> out{};
    // Ignore palette and texture identity. Even with one shared age, lean,
    // tick and root key every family must occupy a distinct coarse outline.
    std::array<std::bitset<96*96>,20> masks{};
    for(int species=0;species<20;++species){
        Instance tree{48,90,7,0,2,float(species+1),3,1,4321,0,0,0,0,0,0,1,9};
        const unsigned count=drawTree(tree,out.data(),44,96,96);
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
        assert(!drawTree(tree,out.data(),44,96,96));
    }
    puts("20 distinct tree geometry masks at fixed age and variation");
    for(int i=1;i<=20;i++)for(int stage=1;stage<=7;stage++)
    for(int dir:{-1,1})for(int frame=1;frame<=20;frame++){
        Instance a{540,460,26,float(frame*11),float(stage),float(i),2,float(frame*dir),32717,0,0,0,0,0,0,1,9};
        out[44].flags=999;
        assert(!drawTree(a,out.data(),43,1040,850));
        auto n=drawTree(a,out.data(),44,1040,850);
        assert(n>0&&n<=44&&out[44].flags==999);
        peak=std::max(n,peak);
        for(unsigned j=0;j<n;j++){
            auto q=out[j];
            assert(q.x0<=q.x1 && q.y0<=q.y1);
            assert(q.flags==0||q.flags==4);
            if(q.flags==4)assert(q.u0>=0&&q.u0<=1&&q.u1<=1&&q.u1>=0&&q.v0>=0&&q.v1<=1);
        }
        a.ba=2;
        assert(!drawTree(a,out.data(),44,1040,850));
        a.ba=1;a.u0=std::numeric_limits<float>::quiet_NaN();
        assert(!drawTree(a,out.data(),44,1040,850));
    }
    printf("RRT1 5600 poses peak %u / 44 per tree, 352 per view\n",peak);
}
