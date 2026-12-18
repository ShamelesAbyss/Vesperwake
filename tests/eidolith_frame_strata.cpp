// SPDX-License-Identifier: Apache-2.0
#include "eidolith_frame_strata.hpp"
#include "eidolith_strata_reference.hpp"
#include <algorithm>
#include <cstdio>
#include <limits>
#include <stdexcept>
#include <string_view>
#include <vector>

namespace {
using Byte=std::uint8_t;
using Rows=vesper::atlas::PushRows;
using Tiles=vesper::atlas::Tiles;

void expect(bool valid,const char* why) {
    if (!valid) throw std::runtime_error(why);
}
void put32(Byte* p,std::int32_t value) {
    const auto bits=static_cast<std::uint32_t>(value);
    for (unsigned i=0;i<4;++i) p[i]=static_cast<Byte>(bits>>(8*i));
}

constexpr int width=6, height=5, cropSide=4;
std::vector<Byte> frame(bool hideOre=true, std::int32_t left=-10, std::int32_t top=100) {
    // Nonzero local crop in a rectangular view with a negative world origin.
    std::array<Byte,16+width*height*2> input{{'E','D','L','1',width,0,height,0}};
    put32(input.data()+8,left);
    put32(input.data()+12,top);
    constexpr std::array<Byte,32> crop{{
        0,0, 1,0, 2,0, 3,0,
        5,0, 4,1, 4,2, 4,0,
        1,0, 2,0, 0,0, 5,0,
        4,0, 0,0, 3,0, 2,0,
    }};
    // Bright Lumen outside the selected crop must not light its border.
    input[16]=4; input[17]=1;
    for (unsigned y=0;y<4;++y)
        std::copy_n(crop.data()+y*8,8,input.data()+16+2*((y+1)*width+1));
    if (!hideOre) input[16+2*(2*width+4)+1]=1;
    std::vector<Byte> out(EIDOLITH_FRAME_V1_MAX_OUTPUT);
    const auto written=eidolith_frame_v1(input.data(),input.size(),out.data(),out.size());
    expect(written>0,"Rust EDL1 -> EDF1 failed");
    out.resize(static_cast<std::size_t>(written));
    return out;
}

void printGrid(const Rows& rows) {
    for (auto tile : vesper::atlas::unpackRows(rows)) std::printf("%02x",static_cast<unsigned>(tile));
    std::puts("");
}

// Manual material grid expected from the EDL1 fixture, not the EDF1 packet.
// Verify every 4×4 placement in the 6×5 rectangle, plus all four one-cell
// overhangs, at the same adversarial world origins.
void verifyBoundaries(bool print) {
    constexpr std::array<Byte,width*height> material{{
        4,0,0,0,0,0,
        0,0,1,2,3,0,
        0,5,4,4,3,0,
        0,1,2,0,5,0,
        0,3,0,3,2,0,
    }};
    constexpr auto low=std::numeric_limits<std::int32_t>::min();
    constexpr auto high=std::numeric_limits<std::int32_t>::max();
    constexpr std::array<std::array<std::int32_t,2>,4> origins{{
        {{-3,-2}}, {{-50,-90}}, {{low,low}}, {{high-width,high-height}},
    }};
    constexpr Rows poison{0xa5a5a5a5,0x17171717,0xfeedba5e,0xfefefefe};
    using eidolith::strata::frameRows;
    for (std::size_t i=0;i<origins.size();++i) {
        const auto left=origins[i][0], top=origins[i][1];
        const auto packet=frame(true,left,top);
        for (int y=0;y<=height-cropSide;++y) {
            for (int x=0;x<=width-cropSide;++x) {
                Tiles expected{};
                for (int row=0;row<cropSide;++row)
                    for (int col=0;col<cropSide;++col)
                        expected[row*cropSide+col]=material[(y+row)*width+x+col];
                auto rows=poison;
                expect(frameRows(packet.data(),packet.size(),left+x,top+y,rows),
                       "fully contained boundary crop rejected");
                expect(vesper::atlas::unpackRows(rows)==expected,
                       "boundary crop shifted, transposed or revealed concealed ore");
                // One complete GPU pass per distinct projection, independent of origin.
                if (print && i==0) printGrid(rows);
            }
        }
        const auto reject=[&](std::int32_t x,std::int32_t y) {
            auto rows=poison;
            expect(!frameRows(packet.data(),packet.size(),x,y,rows),"one-cell overhang accepted");
            expect(rows==poison,"rejected edge crop altered push constants");
        };
        if (left!=low) reject(left-1,top);
        if (top!=low) reject(left,top-1);
        reject(left+width-cropSide+1,top);
        reject(left,top+height-cropSide+1);
    }
}
}

int main(int argc,char** argv) try {
    constexpr Tiles expected{0,1,2,3, 5,4,4,3, 1,2,0,5, 3,0,3,2};
    constexpr Rows expectedPacked{0x03020100,0x03040405,0x05000201,0x02030003};
    if (argc==2 && std::string_view(argv[1])=="--boundary-grids") {
        verifyBoundaries(true);
        return 0;
    }
    const auto packet=frame();
    Rows rows{};
    using eidolith::strata::frameRows;
    expect(frameRows(packet.data(),packet.size(),-9,101,rows),"valid nonzero crop rejected");
    expect(rows==expectedPacked && vesper::atlas::unpackRows(rows)==expected,"unexpected push constants");
    using eidolith::strata::pixel;
    expect(pixel(expected,12,10)==eidolith::strata::Rgba{246,209,255,255},"visible crystal tip wrong");
    const auto revealed=frame(false);
    Rows revealedRows{};
    expect(frameRows(revealed.data(),revealed.size(),-9,101,revealedRows),"revealed crop rejected");
    const auto revealedTiles=vesper::atlas::unpackRows(revealedRows);
    expect(revealedTiles[7]==4 && expected[7]==3,"hidden Lumen leaked or revealed Lumen was not projected");
    expect(pixel(revealedTiles,28,10)==eidolith::strata::Rgba{246,209,255,255} &&
           pixel(expected,28,10)!=pixel(revealedTiles,28,10),"concealed ore lit up as visible crystal");

    const auto reject=[&](const Byte* bytes,std::size_t size,std::int32_t x,std::int32_t y) {
        expect(!frameRows(bytes,size,x,y,rows),"invalid diagnostic frame/crop accepted");
        expect(rows==expectedPacked,"invalid packet changed push constants");
    };
    reject(nullptr,packet.size(),-9,101);
    reject(packet.data(),packet.size(),100,100); // disjoint
    reject(packet.data(),packet.size(),-11,101); // partially contained
    reject(packet.data(),packet.size(),INT32_MAX,101);
    reject(packet.data(),packet.size(),-9,INT32_MIN);
    for (std::size_t n=0;n<packet.size();++n) reject(packet.data(),n,-9,101);
    auto bad=packet;
    bad.push_back(0);
    reject(bad.data(),bad.size(),-9,101);
    const auto rejectMutated=[&](std::size_t index,Byte byte){
        bad=packet;
        bad[index]=byte;
        reject(bad.data(),bad.size(),-9,101);
    };
    rejectMutated(3,'2');     // future ABI
    rejectMutated(5,1);       // oversized dimension
    rejectMutated(16,29);     // wrong dense count
    rejectMutated(20,1);      // wrong first offset
    rejectMutated(22,0);      // wrong material batch length
    rejectMutated(34,255);    // invalid material cannot enter shader path
    rejectMutated(64,255);    // bad draw index
    bad=packet;
    put32(bad.data()+8,INT32_MAX-4);
    reject(bad.data(),bad.size(),INT32_MAX-4,101);

    if (argc==2 && (std::string_view(argv[1])=="--strata-grid" ||
                    std::string_view(argv[1])=="--revealed-grid")) {
        const auto& selected=std::string_view(argv[1])=="--revealed-grid" ? revealedRows : rows;
        printGrid(selected);
    } else if (argc==1) {
        verifyBoundaries(false);
        std::puts("EIDOLITH_FRAME_STRATA_PASS: actual Rust frame, crop/ABI, ore concealment and no-write rejection");
        std::puts("EIDOLITH_FRAME_STRATA_BOUNDARY_PASS: 24 exact boundary crops, 14 no-write overhang rejections");
    } else return 2;
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr,"%s\n",error.what());
    return 1;
}
