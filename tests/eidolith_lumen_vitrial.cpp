// SPDX-License-Identifier: Apache-2.0
#include "eidolith_vitrial.hpp"
#include <cassert>
#include <cstdio>
#include <limits>
#include <cstring>

using namespace eidolith::lumen;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);
static_assert(512+1536+400+224+352+3*88+kVistaBudget<=4096);
Q marker(float eye,float ground,float unit,float tick,unsigned seed,bool glass,bool rain,float day) {
    return Q{eye,ground,unit,tick,day,float(rain),float(glass),float(seed),0,0,0,0,0,0,0,1,kVistaCommand};
}
static void modern(Q& q,float cover) {
    q.tg=.19f;q.tb=.24f;q.ta=.55f;q.br=cover;q.bb=1.f;
}
static void continuity() {
    Q first[kVistaBudget]{}, next[kVistaBudget]{};
    auto q=marker(13,463,22,145,782,false,false,.3599f);
    q.u1=4;
    modern(q,.39f);
    auto draw=[&](Q record,Q* out){return drawVitrial(record,out,kVistaBudget,1024,824);};
    const auto n=draw(q,first);
    assert(n>0);
    // Rain boolean and the old twilight threshold may flip at a seam.
    q.v0=1;
    assert(draw(q,next)==n && std::memcmp(first,next,n*sizeof(Q))==0);
    q.u0=.3601f;
    assert(draw(q,next)==n);
    for(unsigned i=0;i<n;++i) {
        assert(first[i].x0==next[i].x0 && first[i].x1==next[i].x1 &&
               first[i].y0==next[i].y0 && first[i].y1==next[i].y1);
        for(float Q::*field:{&Q::tr,&Q::tg,&Q::tb,&Q::ta,&Q::br,&Q::bg,&Q::bb,&Q::ba})
            assert(std::abs(first[i].*field-next[i].*field)<=2.01f/255);
    }
    q.u0=.3599f;
    q.tg=.9f;
    assert(draw(q,next)==n && std::memcmp(first,next,n*sizeof(Q))!=0);
    modern(q,1.f);
    assert(draw(q,next)!=n || std::memcmp(first,next,n*sizeof(Q))!=0);
    for(float Q::*field:{&Q::tg,&Q::tb,&Q::ta,&Q::br,&Q::bb}) {
        for(float bad:{-1.f,1.001f,std::numeric_limits<float>::quiet_NaN()}) {
            auto invalid=q;
            invalid.*field=bad;
            assert(!draw(invalid,next));
        }
    }
}
static void galleries() {
    Q plain[kVistaBudget]{}, layered[kVistaBudget+1]{}, replay[kVistaBudget]{};
    layered[kVistaBudget].flags=241;
    std::array<uint8_t,128*128> levels{};
    unsigned ncases=0,peak=0;
    for (int i=0;i<288;++i) {
        const int w=i%3==0 ? 588 : i%3==1 ? 1040 : 1482;
        const int h=i%3==0 ? 1198 : i%3==1 ? 714 : 1340;
        const float u=i%3==0 ? 33.8f : i%3==1 ? 26.9f : 34.31f;
        const float ox=-u-.1f*(i%11), oy=-u-.11f*(i%13);
        const int cols=int(w/u)+4, rows=int(h/u)+4;
        const karst::Exposure field{levels.data(),std::size_t(cols*rows),cols,rows,ox,oy};
        const int base=rows/2+(i%9)-5;
        for(int r=0;r<rows;++r)for(int c=0;c<cols;++c) {
            const unsigned roof=(i%2==0) ? unsigned(base) : unsigned(base+(c/4)%4);
            levels[r*cols+c]=uint8_t(unsigned(r)>=roof ? 0x80u : 0u);
        }
        auto q=marker((i-140)*257.125f,base*u+oy,u,float(i*5),unsigned(i*103),false,false,.54f);
        if(i%2)modern(q,.45f);
        for(int style=0;style<=8;++style){
            if(style==6) continue;
            q.u1=float(style);
            const auto n=drawVitrial(q,plain,kVistaBudget,float(w),float(h));
            const auto total=drawVitrial(q,layered,kVistaBudget,float(w),float(h),field);
            assert(n>0 && n<=total && total<kVistaBudget && total-n<=karst::kLimit);
            assert(layered[kVistaBudget].flags==241);
            assert(std::memcmp(plain,layered,n*sizeof(Q))==0);
            if(style>=7) assert(total==n);
            if(style==3 && i%3==0) assert(total>n+65);
            for(unsigned j=n;j<total;++j) {
                const auto& a=layered[j];
                assert(a.flags==0 && a.x1>a.x0 && a.x0>=0 && a.x1<=w && a.y0<a.y1);
                // Compare every overlapped column with a linear search,
                // independent of the native binary-search clip.
                for(int c=0;c<cols;++c){
                    if(a.x1<=std::floor(ox+c*u) || a.x0>=std::floor(ox+(c+1)*u))continue;
                    int r=0;
                    while(r<rows && !(levels[r*cols+c]&0x80u)) ++r;
                    assert(r<rows && a.y0>=std::floor(oy+r*u));
                }
            }
            // Changing every light, bounce and visibility nibble has no
            // influence on a silhouette. The sky-exposure bit alone counts.
            for(int j=0;j<cols*rows;++j)levels[j]^=0x7fu;
            assert(total==drawVitrial(q,replay,kVistaBudget,float(w),float(h),field));
            assert(std::memcmp(layered,replay,total*sizeof(Q))==0);
            auto invalid=field;
            invalid.count--;
            assert(n==drawVitrial(q,replay,kVistaBudget,float(w),float(h),invalid));
            peak=std::max(peak,total-n);
            ++ncases;
        }
    }
    // Moving the window's crop by one whole cell at a fixed camera
    // must not move the scene, even when the exposure grade is uneven.
    int cols=36, rows=35;
    karst::Exposure first{levels.data(),levels.size(),cols,rows,-52.f,-52.f};
    auto shifted=first;
    shifted.x-=26.f;
    shifted.y-=26.f;
    auto camera=marker(-31.625f,218,26,10,374,false,false,.53f);
    camera.u1=3;
    auto classify=[&](int shift) {
        for(int r=0;r<rows;++r) for(int c=0;c<cols;++c)
            levels[r*cols+c]=r-shift>10+((c-shift+72)%9)/3 ? 128u : 0u;
    };
    classify(0);
    const auto still=drawVitrial(camera,layered,kVistaBudget,588,730,first);
    classify(1);
    assert(still==drawVitrial(camera,replay,kVistaBudget,588,730,shifted));
    assert(std::memcmp(layered,replay,still*sizeof(Q))==0);
    // Pressure and malformed inputs omit the background detail as a unit.
    const auto q=marker(16,256,23,16,1693,false,false,.52f);
    const auto count=drawVitrial(q,plain,kVistaBudget,530,476);
    levels.fill(0);
    karst::Exposure field{levels.data(),levels.size(),28,24,-5,-7};
    assert(count==drawVitrial(q,replay,kVistaBudget,530,476,field));
    levels.fill(0xff);
    field.cols=129;
    assert(count==drawVitrial(q,replay,kVistaBudget,530,476,field));
    field.cols=28;
    field.x=std::numeric_limits<float>::infinity();
    assert(count==drawVitrial(q,replay,kVistaBudget,530,476,field));
    std::printf("KARST_PASS %u scene cases, peak %u/%u added within %u\n",
        ncases,peak,karst::kLimit,kVistaBudget);
}
static void glassworks() {
    Q still[kVistaBudget]{}, moving[kVistaBudget]{};
    unsigned peak=0, cases=0;
    for(int i=-720;i<720;++i) for(int shape=0;shape<3;++shape) {
        const float w=shape==0 ? 588.f : shape==1 ? 1482.f : 2304.f;
        const float h=shape==0 ? 1198.f : shape==1 ? 1340.f : 890.f;
        const float u=std::min(26.f,h*.038f);
        const unsigned seed=unsigned(i*97)&65535u;
        vitrial::Sky<Q> sky{still,w,h,0,h,u,0,.5f,seed,false,false};
        const float stride=std::max(w*.411f,13.7f*u);
        const float travel=i*.013f;
        underways::glassworks(sky,underways::ink[6],u,stride,travel,0);
        // Three visible pots, at most 35 primitives per pot. The
        // remainder of the background has the terrain budget untouched.
        const unsigned n=sky.count;
        assert(n>0 && n<=105);
        peak=std::max(peak,n);
        sky.dst=moving;
        sky.count=0;
        underways::glassworks(sky,underways::ink[6],u,stride,travel,0);
        assert(n==sky.count && !std::memcmp(still,moving,n*sizeof(Q)));
        sky.count=0;
        sky.t=1;
        underways::glassworks(sky,underways::ink[6],u,stride,travel,0);
        assert(sky.count!=n || std::memcmp(still,moving,n*sizeof(Q)));
        ++cases;
    }
    std::printf("GLASSWORKS_PASS %u cases, peak %u/105 records\n",cases,peak);
}
int main() {
    continuity();
    glassworks();
    galleries();
    Q out[kVistaBudget+1]{}, replay[kVistaBudget]{};
    out[kVistaBudget].flags=123;
    Q q=marker(23,417,22,64,65535,true,true,.32f);
    assert(!drawVitrial(q,out,kVistaBudget-1,1024,824));
    assert(!drawVitrial(q,static_cast<Q*>(nullptr),kVistaBudget,1024,824));
    assert(!drawVitrial(q,out,kVistaBudget,0,824));
    const auto baseline=drawVitrial(q,out,kVistaBudget,1024,824);
    assert(baseline>280 && baseline<=kVistaBudget);
    q.y1+=36;
    const auto moved=drawVitrial(q,replay,kVistaBudget,1024,824);
    assert(moved!=baseline || std::memcmp(out,replay,sizeof(Q)*baseline)!=0);
    for(float Q::*field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::u1,&Q::v1,&Q::tr,&Q::ba}) {
        Q broken=q;
        broken.*field=std::numeric_limits<float>::quiet_NaN();
        assert(!drawVitrial(broken,out,kVistaBudget,1024,824));
    }
    for(float bad:{-1.f,1.5f,6.f,21.f,23.f}) {
        auto invalid=q;
        invalid.u1=bad;
        assert(!drawVitrial(invalid,out,kVistaBudget,1024,824));
    }
    unsigned cases=0, peak=0, kiln=0;
    for(unsigned style:{0,1,2,3,4,5,7,8,9,10,11,12,13,14,15,16,17,18,19,20}) for(unsigned s=0;s<128;s++) for(unsigned i=0;i<96;i++){
        const float w= i%3==0 ? 541.f : i%3==1 ? 1482.f : 2304.f;
        const float h= i%3==0 ? 1199.f : i%3==1 ? 1340.f : 890.f;
        auto record=marker((int(s)-64)*871.5f,h*(.22f+.008f*i),14.f+.58f*i,
                           float((s*443+i*17)%1440),(s*101+i*29)%65536,i%4!=0,i%2==0,i*.01f);
        if(s%2)modern(record,float(i%25)/24.f);
        record.u1=float(style);
        record.tr=(int(i)-47)*11.1f;
        const unsigned n=drawVitrial(record,out,kVistaBudget,w,h);
        if(n==kVistaBudget)std::fprintf(stderr,"saturated style %u seed %u i %u\n",style,s,i);
        assert(n>0 && n<kVistaBudget && out[kVistaBudget].flags==123);
        assert(n==drawVitrial(record,replay,kVistaBudget,w,h));
        assert(std::memcmp(out,replay,n*sizeof(Q))==0);
        for(unsigned j=0;j<n;j++){
            const auto& a=out[j];
            assert(a.x0<a.x1 && a.y0<a.y1 && a.x1>0 && a.x0<w && a.y1>0 && a.y0<h);
            assert(a.flags==0);
            for(float c:{a.tr,a.tg,a.tb,a.ta,a.br,a.bg,a.bb,a.ba})assert(c>=0 && c<=1);
        }
        if(style==15)kiln=std::max(kiln,n);
        if(n>peak)peak=n;
        cases++;
    }
    std::printf("INFERNUM_PASS peak %u/%u\n",kiln,kVistaBudget);
    std::printf("VITRIAL_SKY_PASS %u cases, peak %u/%u\n",cases,peak,kVistaBudget);
    return 0;
}
