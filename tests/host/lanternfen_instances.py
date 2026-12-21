# SPDX-License-Identifier: Apache-2.0
"""Build the platform-independent sections of the exact Android renderer in a host harness."""
from pathlib import Path
import sys

source = Path('app/src/main/cpp/eidolith_lumen_vk.cpp').read_text()


def between(a,b):
    i = source.index(a)
    return source[i:source.index(b,i)]


Path(sys.argv[1]).write_text("""
#include <iostream>
#include <chrono>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <vector>
#include "eidolith_ruins.hpp"
#include "eidolith_wild.hpp"
#include "eidolith_grove.hpp"
using namespace eidolith::lumen;
#include <stdexcept>
""" + Path('app/src/main/cpp/eidolith_lumen_font.hpp').read_text().replace('#pragma once','') + "\n" + between('constexpr int32_t kTilePx','void transitionImage(') + """
struct Host {
    int atlas_gpu_w=448,atlas_gpu_h=420;
""" + between('    struct PendingFrame {','    mutable std::mutex') +
    between('    uint32_t buildQuadInstances(', '    void workerRenderFrame(') + """
};
int main(int argc, char** argv) {
    const auto glyphs=eidolith::lumen::font::rasterizeAtlasRgba();
    std::ofstream font(std::string(argv[0])+".font",std::ios::binary);
    font.write(reinterpret_cast<const char*>(glyphs.data()),glyphs.size());
    if(!font.good()) return 1;
    for(int i=1;i<argc;++i) {
        std::ifstream in(argv[i],std::ios::binary);
        in.exceptions(std::ios::badbit | std::ios::failbit);
        Host::PendingFrame f;
        auto read=[&](auto& v){in.read(reinterpret_cast<char*>(&v),sizeof(v));};
        read(f.cols); read(f.rows); read(f.origin_x); read(f.origin_y); read(f.tile_pitch_px);
        read(f.view_w); read(f.view_h); read(f.sky_top_argb); read(f.sky_horizon_argb); read(f.daylight);
        if(f.cols<1||f.rows<1||f.cols>128||f.rows>128) return 2;
        f.terrain_ids.resize(f.cols*f.rows);
        f.light_levels.resize(f.terrain_ids.size());
        for(auto& id:f.terrain_ids) read(id);
        for(auto& level:f.light_levels) read(level);
        for(auto* q:{&f.bg_quads,&f.fg_quads}){
            uint32_t n; read(n);
            if(n>kMaxOverlayQuads) return 3;
            q->resize(n);
            for(auto& item:*q) read(item);
        }
        std::vector<QuadInstance> quads(kMaxInstances);
        Host renderer;
        unsigned n=0;
        std::vector<double> samples;
        for(int k=0;k<250;k++){
            auto start=std::chrono::steady_clock::now();
            n=renderer.buildQuadInstances(quads.data(),f);
            auto dt=std::chrono::steady_clock::now()-start;
            if(k>=50) samples.push_back(std::chrono::duration<double,std::micro>(dt).count());
        }
        std::sort(samples.begin(),samples.end());
        std::cout << argv[i] << " builder median us " << samples[100] << std::endl;
        std::ofstream out(std::string(argv[i])+".quads",std::ios::binary);
        out.write(reinterpret_cast<const char*>(quads.data()),n*sizeof(QuadInstance));
        if(!out.good()) return 4;
    }
}
""")
