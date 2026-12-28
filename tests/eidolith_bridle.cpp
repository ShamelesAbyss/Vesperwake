// SPDX-License-Identifier: Apache-2.0
// Optional output is the RGBA shelf for tests/host/BridleGallery.kt.
#include "eidolith_bridle.hpp"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <set>
#include <vector>

namespace art=eidolith::lumen::bridle;

int main(int argc,char** argv) {
    constexpr unsigned width=1792,height=512,size=width*height*4;
    std::vector<uint8_t> page(size+256);
    std::fill(page.begin()+size,page.end(),0xab);
    eidolith::lumen::arsenal::upload<width,height>(page.data());
    eidolith::lumen::velvetdeep::upload<width,height>(page.data());
    // The Velvetdeep shelf stem at (13,93) has a two-pixel gradient
    // inside its black outline. Preserve both even in optimised uploads.
    namespace cap=eidolith::lumen::velvetdeep;
    for(unsigned x=13;x<=14;++x) {
        const auto p=4*(cap::y0*width+cap::x0+3*cap::stride+x);
        assert(page[p]==0x25 && page[p+1]==0x48 && page[p+2]==0x67 && page[p+3]==255);
    }
    auto base=page;
    art::upload<width,height>(page.data());
    std::vector<bool> allowed(width*height);
    std::set<std::vector<uint8_t>> cels;
    unsigned total=0;
    for(unsigned frame=0;frame<16;frame++) {
        const auto& k=art::detail::keys[frame];
        auto pos=[&](unsigned x,unsigned y) {
            const auto i=frame+(y>=32?16:0);
            return (art::top(i)+y%32)*width+art::xs[i]+x;
        };
        std::vector<uint8_t> cel;
        unsigned opaque=0,soft=0;
        for(unsigned y=0;y<64;y++)for(unsigned x=0;x<96;x++) {
            const auto p=pos(x,y);
            assert(!allowed[p] && !base[4*p+3]);
            allowed[p]=true;
            const unsigned a=page[4*p+3];
            if(a==255) {
                assert(y>0 && x>0 && x<95);
                opaque++;
            } else if(a)soft++;
            for(unsigned j=0;j<4;j++)cel.push_back(page[4*p+j]);
        }
        assert(opaque>950 && opaque<2400 && soft>12);
        assert(cels.insert(cel).second);
        total+=opaque;
        auto solid=[&](int x,int y) {return page[4*pos(42+x,64-k.seat+y)+3]==255;};
        assert(solid(0,0) && solid(4,10) && solid(9,-7));
        for(auto foot:{k.hind,k.fore,k.farHind,k.farFore})
            assert(solid(foot.x,k.seat-1-foot.lift));
        const int highest=std::min({k.hind.lift,k.fore.lift,k.farHind.lift,k.farFore.lift});
        unsigned contact=0;
        for(unsigned x=0;x<96;x++)contact+=page[4*pos(x,63)+3]==255;
        assert((contact>0)==(highest==0));
    }
    for(unsigned i=0;i<size;i++)if(!allowed[i/4])assert(base[i]==page[i]);
    for(unsigned i=size;i<page.size();++i)assert(page[i]==0xab);
    art::upload<width,height>(base.data());
    assert(page==base);
    art::upload<width,height>(page.data());
    assert(page==base);
    std::printf("Bridle: %zu distinct poses, %u opaque texels. Contact, anchors and guards passed.\n",
                cels.size(),total);
    if(argc==2) {
        std::ofstream out(argv[1],std::ios::binary);
        out.write(reinterpret_cast<const char*>(page.data()),size);
        out.close();
        if(!out)return 2;
    }
}
