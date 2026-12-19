// SPDX-License-Identifier: Apache-2.0
#include "aurora_layer_owner.hpp"
#include <cassert>
using namespace eidolith::aurora;

static void oracle(const LayerOwner::Published& p) {
    const auto& s=p->source;
    std::vector<uint> want(p->pixels.size(),0xdeadbeefu);
    for(int y=1;y<s.h-1;++y) for(int x=1;x<s.w-1;++x)
        for(int v=0;v<24;++v) for(int u=0;u<24;++u) {
            const auto i=y*s.w+x;
            want[((y-1)*24+v)*(s.w-2)*24+(x-1)*24+u]=
                pixel(s.left+x,s.top+y,u,v,s.cells[i],s.cells[i-s.w],
                      s.cells[i+s.w],int(s.detail));
        }
    assert(want==p->pixels);
}

int main() {
    LayerOwner a,b;
    LayerOwner::Source s{-48,9,4,4,true,1,std::vector<uint>(16,3u)};
    auto cold=a.stage(s);
    assert(cold.written()==4 && !b.publish(cold) && a.publish(cold));
    oracle(a.current());
    auto first=a.current();
    auto stale=a.stage(s);
    auto historical=s; historical.cells[1]=1u;
    auto halo=historical; halo.cells[1]=0u;
    auto pending=a.stage(halo);
    halo.cells[1]=2u;
    assert(pending.written()==1 && a.publish(pending));
    assert(!a.publish(stale) && !a.publish(pending));
    assert(first->source.cells[1]==3u && a.current()->source.cells[1]==0u);
    oracle(first); oracle(a.current());

    auto resize=s; resize.w=5; resize.cells.resize(20,3u);
    auto resized=a.stage(resize);
    assert(resized.written()==6 && a.publish(resized)); oracle(a.current());
    ++resize.epoch;
    auto art=a.stage(resize);
    assert(art.written()==6 && a.publish(art)); oracle(a.current());
    auto invalid=resize; invalid.cells[0]=256000u;
    assert(!a.publish(a.stage(invalid))); oracle(a.current());
}
