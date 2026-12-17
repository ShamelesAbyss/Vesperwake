#include "../app/src/main/cpp/eidolith_strata_reference.hpp"
#include <cstdio>
#include <string_view>

namespace {
constexpr auto empty = eidolith::strata::Tiles{};
constexpr auto quartz = [] {
    auto tiles=empty;
    tiles[5]=eidolith::strata::lumen;
    return tiles;
}();
using eidolith::strata::pixel;
constexpr bool equal(const eidolith::strata::Rgba& left,const eidolith::strata::Rgba& right) {
    for (std::size_t i=0;i<left.size();++i) if(left[i]!=right[i]) return false;
    return true;
}
static_assert(pixel(empty,-1,1)[3]==0 && pixel(empty,31,31)[3]==255 &&
              pixel(empty,32,1)[3]==0, "clipped scalar reference");
static_assert(pixel(quartz,16,12)[0]>pixel(empty,16,12)[0],
              "lumen lights the near edge of the neighboring tile");
static_assert(equal(pixel(quartz,19,12),pixel(empty,19,12)),
              "lumen light leak vanishes beyond the bounded edge");
static_assert(equal(pixel(quartz,12,10),{246,209,255,255}),
              "crystal tip retains its brightest palette role");
constexpr int nibble(char c) {
    if (c>='0'&&c<='9') return c-'0';
    if (c>='a'&&c<='f') return c-'a'+10;
    if (c>='A'&&c<='F') return c-'A'+10;
    return -1;
}
}

int main(int argc,char** argv) {
    if (argc>2) return 2;
    auto tiles=vesper::atlas::DiagnosticTiles;
    if (argc==2) {
        const std::string_view grid(argv[1]);
        if (grid.size()!=tiles.size()*2) return 2;
        for (std::size_t i=0;i<tiles.size();++i) {
            const auto high=nibble(grid[i*2]), low=nibble(grid[i*2+1]);
            if (high<0 || low<0) return 2;
            tiles[i]=static_cast<std::uint8_t>(high*16+low);
        }
    }
    constexpr int side=eidolith::strata::atlas_side;
    std::array<eidolith::strata::Rgba,side*side> image{};
    for (int y=0;y<side;++y) for (int x=0;x<side;++x)
        image[static_cast<std::size_t>(y*side+x)]=pixel(tiles,x,y);
    static_assert(sizeof(image)==4096);
    return std::fwrite(image.data(),1,sizeof(image),stdout)==sizeof(image) ? 0 : 1;
}
