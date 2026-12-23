// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/aurora_blight.hpp"
#include "../app/src/main/cpp/aurora_pixels.h" // AURORA #133, diagnostic background only
#include <array>
#include <cassert>
#include <fstream>

using namespace eidolith::corruption_visual;
using eidolith::aurora::blight;
int main(int argc,char** argv){
    if(argc!=3)return 2;
    std::ifstream in(argv[1],std::ios::binary);
    if(!in)return 3;
    std::ofstream out(argv[2],std::ios::binary);
    if(!out)return 4;
    // Test palette, with AURORA shading over the generated section.
    // Depth and both vertical support descriptors come from GENESIS.
    // Output four raw BGRA panels.
    for(int n=0;n<4;++n){
        std::int32_t top=0;
        in.read(reinterpret_cast<char*>(&top),4);
        std::int32_t datum=0;
        in.read(reinterpret_cast<char*>(&datum),4);
        if(!in)return 5;
        assert(datum==155);
        // AURORA #133 anchors its horizon at tile 10. Translate its art
        // coordinates once per world, never per camera position or column.
        const auto artTop=top-datum+10;
        std::array<unsigned char,32*16*5> cells{};
        in.read(reinterpret_cast<char*>(cells.data()),cells.size());
        assert(in && top==(n<2?200:144));
        int changed=0;
        for(int y=0;y<384;++y)for(int x=0;x<768;++x){
            int i=5*(y/24*32+x/24);
            auto tag=cells[i+1];
            assert(!tag || (tag>>4)==((n>=2?1:0)+(n%2)*2));
            Rgba base=cells[i]==0?Rgba{18,16,36,255}:cells[i]==2?
                Rgba{84,55,73,255}:Rgba{42,50,77,255};
            const auto tile=std::uint32_t(cells[i])|(std::uint32_t(cells[i+2])<<8);
            const auto paint=eidolith::aurora::pixel(x/24,artTop+y/24,x%24,y%24,
                tile,cells[i+3],cells[i+4],1);
            base=over(base,{std::uint8_t(paint>>16),std::uint8_t(paint>>8),
                std::uint8_t(paint),std::uint8_t(paint>>24)});
            const auto tint=blight(8,x,top*24+y,tag);
            auto result=over(base,tint);
            if(!tag)assert(result==base);
            if(result!=base)++changed;
            const unsigned char pixel[]={result.b,result.g,result.r,result.a};
            out.write(reinterpret_cast<const char*>(pixel),4);
        }
        assert(changed>0);
    }
    assert(in.peek()==EOF);
    out.close();assert(out);
    for(int x=-96;x<96;++x)for(int y=-96;y<96;++y){
        assert(blight(8,x,y,255)==Rgba{});
        assert(blight(8,x,y,15)==sample(8,x,y,Corruption::Nullbloom,Age::Awakening));
        assert(blight(8,x,y,63)==sample(8,x,y,Corruption::GildedRot,Age::Ascension));
        assert(blight(8,x,y,17).a<=blight(8,x,y,31).a);
    }
}
