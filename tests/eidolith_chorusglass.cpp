// SPDX-License-Identifier: Apache-2.0
#include "eidolith_chorusglass.hpp"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <set>
#include <vector>

namespace lumen=eidolith::lumen;
namespace choir=lumen::chorusglass;
int main(int argc,char** argv) {
    constexpr unsigned width=1792,height=512,bytes=4*width*height;
    std::vector<uint8_t> page(bytes+128);
    std::fill(page.begin()+bytes,page.end(),0xad);
    lumen::arsenal::upload<width,height>(page.data());
    lumen::velvetdeep::upload<width,height>(page.data());
    lumen::bridle::upload<width,height>(page.data());
    lumen::echohover::upload<width,height>(page.data());
    const auto before=page;
    choir::upload<width,height>(page.data());
    std::vector<bool> owned(width*height);
    std::set<std::vector<uint8_t>> seen;
    unsigned total=0;
    for(auto cut:choir::cuts) {
        std::vector<uint8_t> cell;
        unsigned filled=0;
        for(int y=cut.t-2;y<cut.t+cut.h+2;y++)for(int x=cut.l-2;x<cut.l+cut.w+2;x++) {
            const auto i=y*width+x;
            assert(!before[i*4+3]);
            if(x<cut.l || x>=cut.l+cut.w || y<cut.t || y>=cut.t+cut.h) {
                assert(page[i*4+3]==0);
                continue;
            }
            assert(!owned[i]);
            owned[i]=true;
            for(int j=0;j<4;j++)cell.push_back(page[4*i+j]);
            filled+=page[i*4+3]!=0;
        }
        assert(filled>=44 && seen.insert(cell).second);
        total+=filled;
    }
    assert(seen.size()==12);
    for(unsigned i=0;i<page.size();i++)if(i>=bytes || !owned[i/4])assert(before[i]==page[i]);
    const auto once=page;
    choir::upload<width,height>(page.data());
    assert(page==once);
    std::printf("Chorusglass: %zu cuts, %u ink texels, prior atlas and guards intact.\n",seen.size(),total);
    if(argc==2) {
        std::ofstream out(argv[1],std::ios::binary);
        out.write(reinterpret_cast<const char*>(page.data()),bytes);
        out.close();
        if(!out)return 2;
    }
}
