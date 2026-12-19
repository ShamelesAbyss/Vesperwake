// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_shale.hpp"
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <fstream>
#include <stdexcept>
#include <vector>

using namespace eidolith::shale;
using Bank = std::vector<std::uint8_t>;
static void require(bool ok, const char* why) {
    if (!ok) throw std::runtime_error(why);
}

int main(int argc, char** argv) try {
    require(argc == 1 || argc == 3, "usage: shale [source.rgba expected.rgba]");
    Bank image(bytes, 0x5a);
    if (argc == 3) {
        std::ifstream stream(argv[1],std::ios::binary);
        stream.read(reinterpret_cast<char*>(image.data()),bytes);
        require(stream && stream.peek() == EOF,"bank size");
    }
    auto original = image;
    require(!bake(nullptr,bytes) && !bake(image.data(),bytes-1) &&
            !bake(image.data(),bytes+1) && image == original,"invalid span modified");
    require(bake(image.data(),bytes),"bake");
    const auto golden = image;
    for (unsigned id=0; id<tileCount; ++id) {
        for (unsigned y=0; y<tile; ++y) for (unsigned x=0; x<tile; ++x) {
            const unsigned at=4*((id/atlasCols*tile+y)*atlasWidth+id%atlasCols*tile+x);
            if (id<first || id>=first+count) {
                require(std::equal(image.begin()+at,image.begin()+at+4,original.begin()+at),"spill");
            } else require(image[at+3]==255,"alpha");
        }
    }
    for (unsigned a=0;a<3;++a) for (unsigned b=0;b<3;++b) {
        for (unsigned mask=0; mask<16; ++mask) for (unsigned p=0;p<24;++p) {
            require(pigment(mask|2,a,23,p)==pigment(mask|8,b,0,p),"horizontal cut");
            require(pigment(mask|4,a,p,23)==pigment(mask|1,b,p,0),"vertical cut");
        }
    }
    std::array<long long,101> ns{};
    for (auto& t:ns) {
        const auto start=std::chrono::steady_clock::now();
        require(bake(image.data(),bytes),"repeat bake");
        t=std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now()-start).count();
        require(image==golden,"not idempotent");
    }
    std::sort(ns.begin(),ns.end());
    if (argc==3) {
        std::ofstream out(argv[2],std::ios::binary);
        out.write(reinterpret_cast<const char*>(image.data()),bytes);
        out.close();
        require(bool(out),"write failed");
    }
    std::printf("PASS 6912 edge comparisons, 192 preserved sprites, bake ns median=%lld p95=%lld\n",ns[50],ns[95]);
    return 0;
} catch (const std::exception& e) {
    std::fprintf(stderr,"%s\n",e.what());
    return 1;
}
