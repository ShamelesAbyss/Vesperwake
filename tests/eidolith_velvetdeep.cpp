// SPDX-License-Identifier: Apache-2.0
// Host check. Optional output is a headerless 1792x512 RGBA scene
// shelf used by tests/host/VelvetdeepGallery.kt.
#include "eidolith_velvetdeep.hpp"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <set>
#include <vector>

namespace art=eidolith::lumen::velvetdeep;
namespace arms=eidolith::lumen::arsenal;

int main(int argc,char** argv) {
    constexpr unsigned width=1792,height=512,size=width*height*4;
    std::vector<uint8_t> page(size+1024,0);
    std::fill(page.begin()+size,page.end(),0x9b);
    arms::upload<width,height>(page.data());
    auto base=page;
    art::upload<width,height>(page.data());
    std::set<unsigned> colors;
    unsigned lit=0,count=0;
    for(unsigned y=0;y<height;++y)for(unsigned x=0;x<width;++x) {
        const auto i=4*(y*width+x);
        const bool inside=x>=art::x0 && x<art::x0+6*art::stride &&
            (x-art::x0)%art::stride<art::w && y>=art::y0 && y<art::y0+art::strip;
        const bool bank=x>=art::lightX && x<art::lightX+art::lightWidth &&
            y>=art::lightY && y<art::lightY+art::strip;
        if(!inside && !bank) {
            for(unsigned k=0;k<4;++k)assert(page[i+k]==base[i+k]);
            continue;
        }
        for(unsigned k=0;k<4;++k)assert(!base[i+k]);
        const auto a=page[i+3];
        if(bank) {
            if(a>0 && a<255)++lit;
        } else if(a) {
            assert(a==255);
            ++count;
            colors.insert((page[i]<<16)|(page[i+1]<<8)|page[i+2]);
        }
    }
    assert(count>11000 && count<21000 && colors.size()>200 && lit>1200);
    // Each seam crosses live ink. The crown eye, lamp-facing trunk,
    // open bell and low shelf are part of the opaque drawing.
    auto pixel=[&](unsigned x,unsigned y){
        return page[4*((art::y0+y%36)*width+art::x0+x+y/36*art::stride)+3];
    };
    for(unsigned y=36;y<art::h;y+=36) {
        unsigned joined=0;
        for(unsigned x=0;x<art::w;++x)if(pixel(x,y) && pixel(x,y-1))++joined;
        assert(joined>=12);
    }
    assert(pixel(62,18) && pixel(84,46) && pixel(12,215) && pixel(115,176));
    for(unsigned i=size;i<page.size();++i)assert(page[i]==0x9b);
    art::upload<width,height>(base.data());
    assert(page==base);
    art::upload<width,height>(page.data());
    assert(page==base);
    std::printf("Velvetdeep: %u opaque, %zu colours, %u feathered. All seams and guards passed.\n",
                count,colors.size(),lit);
    if(argc==2) {
        std::ofstream out(argv[1],std::ios::binary);
        out.write(reinterpret_cast<const char*>(page.data()),size);
        out.close();
        if(!out)return 2;
    }
}
