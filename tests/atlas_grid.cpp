#include "../app/src/main/cpp/atlas_grid.hpp"

#include <cstdio>

int main() {
    using namespace vesper::atlas;
    if(unpackRows(DiagnosticRows)!=DiagnosticTiles) return 1;
    for(std::size_t position=0;position<DiagnosticTiles.size();++position) {
        for(unsigned id=0;id<256;++id) {
            auto input=DiagnosticTiles;
            input[position]=static_cast<std::uint8_t>(id);
            const auto packed=packRows(input);
            if(unpackRows(packed)!=input) return 2;
            // Independent word/lane oracle, as used in GLSL: position (x,y) -> shift 8*x.
            const unsigned lane=static_cast<unsigned>(position%Side);
            if(((packed[position/Side]>>(8u*lane))&0xffu)!=id) return 3;
        }
    }
    std::puts("ATLAS_GRID_PACKING_PASS: all 256 IDs in each of 16 lanes, retained diagnostic grid");
}
