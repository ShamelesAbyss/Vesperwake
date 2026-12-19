// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/aurora.hpp"
#include <algorithm>
#include <array>
#include <cassert>
#include <chrono>
#include <fstream>
#include <iostream>
#include <string>
#include <vector>
using namespace eidolith::aurora;
int main(int argc,char** argv) {
    if(argc!=2) return 2;
    const std::string dir=std::string(argv[1])+"/";
    std::array<uint,4+34*22> in{};
    std::vector<uint> out(768*480);
    std::array<long long,40> samples{},chunks{};
    // Support loss must remove every rooted pixel. Placement replaces the
    // background immediately. No coating over resolved ore or bedrock.
    std::array<uint,9> neighborhood{};
    std::array<uint,576> air{},decorated{},restored{};
    auto bake=[&](auto& dst,bool full=true) {
        return prepare(-1,-1,3,3,neighborhood.data(),9,dst.data(),576,full);
    };
    assert(bake(air));
    for(int support : {1,7}) {
        neighborhood[support]=1;
        assert(bake(decorated) && decorated!=air);
        neighborhood[support]=0;
        assert(bake(restored) && restored==air);
    }
    for(uint opaque : {4u,5u}) {
        neighborhood[4]=opaque;
        assert(bake(restored));
        assert(std::all_of(restored.begin(),restored.end(),[](uint argb){return argb==0;}));
    }
    neighborhood[4]=3;
    assert(bake(decorated,false) && decorated!=air);
    auto previous=decorated;
    neighborhood[4]=6;
    assert(!bake(decorated) && decorated==previous);
    assert(!prepare(0,0,3,3,neighborhood.data(),8,decorated.data(),576,false));
    assert(!prepare(0,0,3,3,neighborhood.data(),9,decorated.data(),575,false));
    for(int n=1;n<=40;++n) {
        auto suffix=std::to_string(n)+".bin";
        std::ifstream f(dir+"frame-"+suffix,std::ios::binary);
        f.read(reinterpret_cast<char*>(in.data()),sizeof in);
        assert(f && f.peek()==EOF && in[2]==34 && in[3]==22);
        int left=int(in[0]),top=int(in[1]);
        auto start=std::chrono::steady_clock::now();
        bool ok=prepare(left,top,34,22,in.data()+4,in.size()-4,out.data(),out.size(),true);
        samples[n-1]=std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now()-start).count();
        assert(ok);
        std::ofstream layer(dir+"layer-"+suffix,std::ios::binary);
        layer.write(reinterpret_cast<const char*>(out.data()),out.size()*4);
        layer.close(); assert(layer);
        // Rebuild an offset crop independently to expose camera and chunk seams.
        std::array<uint,100> crop{};
        for(int i=0;i<10;++i) std::copy_n(&in[4+(i+5)*34+7],10,&crop[i*10]);
        std::array<uint,192*192> patch{};
        start=std::chrono::steady_clock::now();
        assert(prepare(left+7,top+5,10,10,crop.data(),100,patch.data(),patch.size(),true));
        chunks[n-1]=std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now()-start).count();
        for(int i=0;i<192;++i) assert(std::equal(&patch[i*192],patch.data()+(i+1)*192,
            &out[(i+120)*768+168]));
    }
    std::sort(chunks.begin(),chunks.end());
    std::cout<<"8x8 chunk ns p50 "<<chunks[19]<<" p95 "<<chunks[37]<<"\n";
    std::sort(samples.begin(),samples.end());
    std::cout<<"40 crops exact, host prep ns p50 "<<samples[19]<<" p95 "<<samples[37]<<"\n";
}
