// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vulkan_ews1.hpp"
#include "../app/src/main/cpp/expedition.hpp"
#include "../app/src/main/cpp/aurora_pixels.h"
#include <algorithm>
#include <fstream>
#include <vector>
#ifdef NDEBUG
#error This test requires assertions
#endif
#include <cassert>
#include <chrono>
#include <iostream>
using namespace eidolith;
using namespace eidolith::aurora;
struct Reference {
    const uint* data;
    uint word(int i) { return data[i]; }
#include "../shaders/expedition.glsl"
};
std::vector<std::uint8_t> read(const std::string& path) {
    std::ifstream f(path,std::ios::binary);
    assert(f);
    return {std::istreambuf_iterator<char>(f),{}};
}
int main(int argc,char** argv) {
    assert(argc>=3);
    auto bank=read(argv[1]);
    assert(bank.size()==4*(448*420+324*156));
    std::vector<uint> data(512*expedition::rows+192*128);
    std::memcpy(data.data()+512,bank.data(),bank.size());
    Reference ref{data.data()};
    expedition::Row row{};
    std::int64_t ns=0;
    std::vector<std::int64_t> samples;
    for(int i=2;i<argc;++i) {
        std::string path=argv[i];
        auto p=read(path+".ews"),e=read(path+".exp");
        assert(p.size()>=68 && e.size()>=112);
        auto key=ews::Revision{ews::u64(&p[8]),ews::u64(&p[16]),ews::u64(&p[24]),
                               ews::u64(&p[32]),ews::u64(&p[40])};
        auto prepare=[&]{return expedition::prepare(p.data(),p.size(),key,e.data(),e.size(),row);};
        e[32]^=1;
        assert(!prepare());
        e[32]^=1;
        assert(e[112]==0);
        e[112]|=4;
        assert(!prepare());
        e[112]=0;
        for(int n=0;n<500;++n) {
            auto start=std::chrono::steady_clock::now();
            const bool accepted=prepare();
            auto elapsed=std::chrono::duration_cast<std::chrono::nanoseconds>(
                std::chrono::steady_clock::now()-start).count();
            assert(accepted);
            ns+=elapsed;samples.push_back(elapsed);
        }
        std::copy(row.begin(),row.end(),data.begin());
        int w=int(row[14]),h=int(row[15]);
        std::ofstream(path+".row",std::ios::binary).write(reinterpret_cast<char*>(row.data()),sizeof(row));
        auto* output=data.data()+512*expedition::rows;
        for(int y=0;y<h;++y) for(int x=0;x<w;++x) output[y*w+x]=ref.expedition(x,y);
        std::ofstream(path+".rgba",std::ios::binary).write(reinterpret_cast<char*>(output),4*w*h);
    }
    std::sort(samples.begin(),samples.end());
    auto at=[&](double q){return samples[static_cast<std::size_t>((samples.size()-1)*q)];};
    std::cout<<"PROFILE native_prepare_ns n="<<samples.size()<<" mean="
             <<ns/samples.size()<<" p50="<<at(.50)<<" p95="<<at(.95)<<"\n";
}
