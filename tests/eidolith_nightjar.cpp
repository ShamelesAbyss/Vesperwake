// SPDX-License-Identifier: Apache-2.0
// C++17 host test, -Iapp/src/main/cpp. Optional argument: a PPM contact sheet.
#include "eidolith_wild.hpp"
#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>

namespace {
using namespace eidolith::lumen::nightjar;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
using Frame=std::array<Q,kBudget+1>;
using Image=std::array<unsigned,64*64>;
constexpr Pose poses[]={Pose::Flight,Pose::Bank,Pose::Perch,Pose::Call,Pose::Depart};

// Sample the same top-left coverage as solid Vulkan quads. A single art
// pixel is exactly one sample at the compact 16px pitch.
Image raster(const Frame& frame,unsigned n) {
    Image image{};
    for(unsigned i=0;i<n;++i) {
        const auto& q=frame[i];
        assert(q.flags==0 && !q.u0 && !q.u1 && !q.v0 && !q.v1);
        assert(q.x0>=0 && q.y0>=0 && q.x1<=64 && q.y1<=64 && q.x1>q.x0 && q.y1>q.y0);
        assert(q.tr==q.br && q.tg==q.bg && q.tb==q.bb && q.ta==q.ba && q.ta>0);
        auto channel=[](float f) {
            assert(f>=0 && f<=1);
            return unsigned(f*255.f+.5f);
        };
        const auto color=channel(q.ta)<<24|channel(q.tr)<<16|channel(q.tg)<<8|channel(q.tb);
        auto edge=[](float f){return int(std::ceil(f-.5f));};
        for(int y=edge(q.y0);y<edge(q.y1);++y)for(int x=edge(q.x0);x<edge(q.x1);++x)
            image[y*64+x]=color;
    }
    return image;
}

void checkBody(const Image& image,Pose p,float pitch=16) {
    unsigned area=0,copper=0,flash=0,toes=0;
    int left=64,right=0;
    for(int y=0;y<64;++y)for(int x=0;x<64;++x) {
        const auto ink=image[y*64+x];
        if(!ink)continue;
        ++area;
        copper+=ink==0xffff8743;
        flash+=ink==0xffddfff6;
        if(p==Pose::Perch || p==Pose::Call) {
            assert(y<32);
            if(y==31 && ink==0xffff8743)++toes;
        }
        left=std::min(left,x);
        right=std::max(right,x);
    }
    assert(area>=150 && copper>=4 && flash>=2);
    if(p==Pose::Perch || p==Pose::Call)assert(toes==2);
    if(p==Pose::Flight || p==Pose::Bank) {
        const int span=right-left+1;
        assert(span>=1.5f*pitch && span<=2*pitch);
    }
    if(p==Pose::Call)assert(right>45);
    if(p==Pose::Depart)assert(left<12);
}

void sweep() {
    Frame frame{},back{},wrap{},still{},command{};
    unsigned peak=0,frames=0;
    std::array<Image,5> rest{};
    unsigned index=0;
    for(auto pose:poses) {
        const auto count=draw(still.data(),kBudget,64,64,32,32,16,1,0,true,pose);
        rest[index]=raster(still,count);
        for(unsigned i=0;i<index;++i)assert(rest[i]!=rest[index]);
        ++index;
        bool animated=false;
        for(unsigned t=0;t<240;++t)for(bool reduce:{false,true}) {
            auto emit=[&](Frame& out,unsigned tick,int facing) {
                out.back().flags=0xabcde;
                unsigned n=draw(out.data(),kBudget,64,64,32,32,16,facing,tick,reduce,pose);
                assert(n && n<=kBudget && out.back().flags==0xabcde);
                ++frames;
                return n;
            };
            const auto n=emit(frame,t,1);
            // The same revision-4 descriptor as Nightjar.kt in a WLD1 slot.
            Q q{32,32,16,float(t),float(pose),1,0,0,reduce?0.f:1.f,0,0,0,0,0,0,4,8};
            const auto dispatched=eidolith::lumen::drawWild(q,command.data(),kBudget,64,64);
            assert(dispatched==n && !std::memcmp(command.data(),frame.data(),n*sizeof(Q)));
            ++frames;
            peak=std::max(peak,n);
            const auto west=emit(back,t,-1);
            const auto loop=emit(wrap,t+240,1);
            assert(west==n && loop==n && !std::memcmp(frame.data(),wrap.data(),n*sizeof(Q)));
            const auto east=raster(frame,n), reflected=raster(back,n);
            for(int y=0;y<64;++y)for(int x=0;x<64;++x)
                assert(east[64*y+x]==reflected[64*y+63-x]);
            checkBody(east,pose);
            if(reduce)assert(count==n && !std::memcmp(still.data(),frame.data(),n*sizeof(Q)));
            animated|=east!=rest[index-1];
        }
        assert(animated);
    }
    std::printf("NIGHTJAR_PASS %u frames, peak %u/%u quads\n",frames,peak,kBudget);
}

void admission() {
    Frame out{};
    auto emit=[&](float x,float y,float u) {
        return draw(out.data(),kBudget,64,64,x,y,u,1,0,false,Pose::Bank);
    };
    assert(!draw(out.data(),kBudget-1,64,64,32,32,16,1,0,false,Pose::Bank));
    assert(!draw(out.data(),kBudget,64,64,32,32,16,1,0,false,Pose(5)));
    assert(!draw<Q>(nullptr,kBudget,64,64,32,32,16,1,0,false,Pose::Bank));
    for(float v:{-250.f,4096.f,std::numeric_limits<float>::quiet_NaN(),
                 std::numeric_limits<float>::infinity()}) {
        assert(!emit(v,32,16) && !emit(32,v,16) && !emit(32,32,v));
    }
    const Q good{32,32,16,9,1,1,0,0,1,0,0,0,0,0,0,4,8};
    for(auto field:{&Q::u0,&Q::v0,&Q::y1,&Q::tr}) {
        Q bad=good;
        for(float invalid:{.5f,7'500.f,std::numeric_limits<float>::quiet_NaN()}) {
            bad.*field=invalid;
            assert(!eidolith::lumen::drawWild(bad,out.data(),kBudget,64,64));
        }
    }
    Frame blank{};
    assert(!std::memcmp(out.data(),blank.data(),sizeof(out)));
    const auto n=emit(32.25f,32.5f,23.75f);
    assert(n);
    checkBody(raster(out,n),Pose::Bank,23.75f);
}

// Optional art review. Rows show the wingbeat, the lantern and glide
// poses, then all five reduced-motion states facing the other way.
void sheet(const char* path) {
    struct Sample {Pose pose;unsigned tick;};
    constexpr Sample cells[][5]={
        {{Pose::Flight,0},{Pose::Flight,6},{Pose::Flight,9},{Pose::Flight,12},{Pose::Flight,15}},
        {{Pose::Perch,35},{Pose::Call,7},{Pose::Bank,18},{Pose::Bank,45},{Pose::Depart,16}},
        {{Pose::Depart,0},{Pose::Bank,0},{Pose::Flight,0},{Pose::Call,0},{Pose::Perch,0}}};
    constexpr unsigned sky[]={0xb98899,0x638ba0,0x454475};
    constexpr unsigned dusk[]={0xffc88e,0xb0d9cd,0x9c769e};
    constexpr int w=50,h=40,scale=4;
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<w*5*scale<<' '<<h*3*scale<<"\n255\n";
    for(int r=0;r<3;++r) {
        std::array<Image,5> row{};
        for(int c=0;c<5;++c) {
            auto [p,t]=cells[r][c];
            Frame f{};
            int dir=r==2?-1:1;
            int dx=p==Pose::Depart?8*dir:0;
            int dy=p==Pose::Perch || p==Pose::Call?9:0;
            unsigned n=draw(f.data(),kBudget,64,64,32.f+dx,32.f+dy,16,dir,t,r==2,p);
            row[c]=raster(f,n);
        }
        for(int y=0;y<h;++y)for(int i=0;i<scale;++i)for(const auto& image:row)
            for(int x=0;x<w;++x) {
                unsigned ink=image[(12+y)*64+7+x],a=ink>>24;
                for(int j=0;j<scale;++j)for(int k:{16,8,0}) {
                    unsigned bg=(((sky[r]>>k)&255)*(h-y)+((dusk[r]>>k)&255)*y)/h;
                    out.put(char((a*((ink>>k)&255)+(255-a)*bg)/255));
                }
            }
    }
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission();
    sweep();
    if(argc==2)sheet(argv[1]);
}
