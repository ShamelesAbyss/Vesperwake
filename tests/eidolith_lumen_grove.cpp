// SPDX-License-Identifier: Apache-2.0
#include "eidolith_grove.hpp"
#include <array>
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
