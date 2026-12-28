// SPDX-License-Identifier: Apache-2.0
// Pass an output filename to inspect the full 1792x512 combined header.
#include "eidolith_echohover.hpp"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <set>
#include <vector>

namespace bat=eidolith::lumen::echohover;
int main(int argc,char** argv) {
    constexpr unsigned width=1792,height=512,size=width*height*4;
    std::vector<uint8_t> page(size+128);
    std::fill(page.begin()+size,page.end(),0xad);
    eidolith::lumen::arsenal::upload<width,height>(page.data());
    eidolith::lumen::velvetdeep::upload<width,height>(page.data());
    eidolith::lumen::bridle::upload<width,height>(page.data());
    auto old=page;
    bat::upload<width,height>(page.data());
    std::vector<bool> cuts(width*height);
    std::set<std::vector<uint8_t>> frames;
    unsigned soft=0,full=0;
    for(unsigned i=0;i<16;i++) {
        std::vector<uint8_t> cel;
        unsigned outline=0,membrane=0;
        for(unsigned y=0;y<32;y++)for(unsigned x=0;x<48;x++) {
            const unsigned p=(bat::top(i)+y)*width+bat::left(i)+x;
            assert(!cuts[p] && !old[4*p+3]);
            cuts[p]=true;
            for(unsigned k=0;k<4;k++)cel.push_back(page[4*p+k]);
            const auto alpha=page[4*p+3];
            if(alpha==255)++outline;
            else if(alpha>0)++membrane;
        }
        auto color=[&](unsigned x,unsigned y) {
            auto p=4*(48*y+x);
            return unsigned((cel[p]<<16)|(cel[p+1]<<8)|cel[p+2]);
        };
        auto& key=bat::detail::beats[i];
        if(i<4)assert(color(21,0)==bat::detail::amber && color(26,0)==bat::detail::amber);
        const auto pupil=i==0 || i==5?bat::detail::lake:bat::detail::frost;
        assert(color(key.faceX-2,key.faceY)==pupil && color(key.faceX+4,key.faceY)==pupil);
        assert((i>=10 && i<=12)==(color(key.faceX+1,key.faceY+4)==bat::detail::moon));
        assert(outline>140 && membrane>3 && frames.insert(cel).second);
        full+=outline;
        soft+=membrane;
    }
    for(unsigned i=0;i<size;i++)if(!cuts[i/4])assert(old[i]==page[i]);
    for(unsigned i=size;i<page.size();i++)assert(page[i]==0xad);
    bat::upload<width,height>(old.data());
    bat::upload<width,height>(page.data());
    assert(old==page);
    std::printf("Echohover: %zu unique frames, %u opaque and %u membrane texels. Guards intact.\n",
                frames.size(),full,soft);
    if(argc==2) {
        std::ofstream out(argv[1],std::ios::binary);
        out.write(reinterpret_cast<const char*>(page.data()),size);
        out.close();
        if(!out)return 2;
    }
}
