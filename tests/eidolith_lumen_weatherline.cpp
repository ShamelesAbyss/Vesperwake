// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vitrial.hpp"
#include <array>
#include <cassert>
#include <cstdio>
#include <cstring>

using namespace eidolith::lumen;
namespace {
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
using Sky=std::array<Q,kVistaBudget+1>;
Q climate(int style,unsigned seed,float eye) {
    // Command 11, with modern weather, regional tint, frozen presentation.
    return Q{eye,327,20,0,.7f,0,float(style),float(seed),0,.32f,.55f,.67f,0,0,1,1,kVistaCommand};
}
unsigned render(Q q,Sky& sky,float w,float h=800) {
    sky.back().flags=31337;
    const auto n=drawVitrial(q,sky.data(),kVistaBudget,w,h);
    assert(n>0 && n<kVistaBudget && sky.back().flags==31337);
    return n;
}

bool occupied(const Q& a,int x,int y) {
    return a.ta==1 && a.ba==1 && a.x0<=x && x<a.x1 && a.y0<=y && y<a.y1;
}

void profile() {
    Sky sky{};
    // The same sandstone window must frame the lower sky on a folded
    // screen and an expanded one, with a solid lintel and both piers.
    for(int w : {541,640,1482,2304}) {
        auto q=climate(5,0,-1.f/.012f);
        const auto n=render(q,sky,float(w));
        auto solid=[&](int x,int y) {
            for(unsigned i=0;i<n;++i)if(occupied(sky[i],x,y))return true;
            return false;
        };
        const int center=w/2;
        const int pier=int(w*.098f);
        assert(solid(center,196));
        assert(solid(center-pier,223) && solid(center+pier,223));
        assert(!solid(center,223));
    }
    // At constant tile scale the same section of the snowy ridge must
    // stay behind the hero, even when the detail budget changes its pitch.
    int highest=327, lowest=0;
    for(int i=-80;i<=80;++i) {
        auto q=climate(4,113,(float(i)+.25f)/.39f);
        int previous=0;
        for(int w : {541,640,1482,2304}) {
            const auto n=render(q,sky,float(w));
            int top=327;
            for(unsigned j=0;j<n;++j) {
                const Q& a=sky[j];
                if(a.y1==327 && occupied(a,w/2,326)) top=std::min(top,int(a.y0));
            }
            assert(top<255 && (previous==0 || previous==top));
            previous=top;
            highest=std::min(highest,top);
            lowest=std::max(lowest,top);
        }
    }
    assert(lowest-highest>105);
}

// A tiny rightward pan across zero or a signed band boundary can move
// an opaque edge left by one pixel. It cannot replace a formation.
void smoothPan() {
    Sky sky{};
    for(int style : {4,5}) {
        auto row=[&](float eye) {
            const auto n=render(climate(style,0,eye),sky,640);
            std::array<bool,640> mask{};
            for(unsigned j=0;j<n;++j) {
                const auto& a=sky[j];
                if(style==4 && a.y1!=327)continue;
                const int l=std::max(0,int(a.x0)),r=std::min(640,int(a.x1));
                // At y=223 the disc ends above the arch and the dunes
                // begin below it. For ice take only the underlying face.
                if(occupied(a,l,style==4 ? 156 : 223))
                    std::fill(mask.begin()+l,mask.begin()+r,true);
            }
            return mask;
        };
        for(int i=-36;i<=36;++i) {
            const float at=style==4 ? i/.39f : i/.012f;
            const auto previous=row(at-.002f),next=row(at+.002f);
            for(int x=0;x<639;++x)
                assert(next[x]==previous[x] || next[x]==previous[x+1]);
        }
    }
}

void transit() {
    Sky still{},next{};
    unsigned samples=0;
    for(int style : {4,5}) {
        unsigned peak=0;
        for(int i=-128;i<128;++i) {
            const int size=(i+128)%3;
            const int w=size==0 ? 541 : size==1 ? 1482 : 2304;
            const int h=size==0 ? 1199 : size==1 ? 1340 : 890;
            auto q=climate(style,unsigned(i*7919)&65535u,i*154781.75f);
            q.y0=std::floor(h*.58f);
            q.x1=(i+128)%2 ? 20.f : 35.f;
            const auto n=render(q,still,float(w),float(h));
            peak=std::max(n,peak);
            std::array<bool,2304> bottom{};
            for(unsigned j=0;j<n;++j) {
                const auto& a=still[j];
                const auto left=std::max(0,int(a.x0));
                const auto right=std::min(w,int(a.x1));
                if(occupied(a,left,int(q.y0)-1)) std::fill(bottom.begin()+left,bottom.begin()+right,true);
            }
            assert(std::all_of(bottom.begin(),bottom.begin()+w,[](bool b){return b;}));

            // A real time advance moves the flurries and dust. Transparent
            // transitions must fade those same pixels, without re-seeding.
            auto moved=q;
            moved.y1=119;
            assert(render(moved,next,float(w),float(h))!=n || std::memcmp(still.data(),next.data(),n*sizeof(Q)));
            moved=q;
            moved.bg=.5f;
            assert(render(moved,next,float(w),float(h))==n);
            for(unsigned j=0;j<n;++j) {
                Q expected=still[j];
                expected.ta*=.5f;
                expected.ba*=.5f;
                assert(!std::memcmp(&expected,&next[j],sizeof(Q)));
            }
            // Pan across a signed origin or a far-off cell, interrupt with a
            // rainy night and return. No previously visited strip is retained.
            moved.x0=-q.x0+31.25f;
            moved.br=1;
            moved.u0=.1f;
            render(moved,next,float(w),float(h));
            assert(render(q,next,float(w),float(h))==n && !std::memcmp(still.data(),next.data(),n*sizeof(Q)));
            ++samples;
        }
        std::printf("SKYLINE_REGION %d peak %u/%u\n",style,peak,kVistaBudget);
    }
    std::printf("SKYLINE_PASS %u fade and reversal cases\n",samples);
}
}
int main() {
    profile();
    smoothPan();
    transit();
}
