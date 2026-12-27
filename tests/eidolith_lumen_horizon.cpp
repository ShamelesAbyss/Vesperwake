// SPDX-License-Identifier: Apache-2.0
// Build as a C++17 host test with app/src/main/cpp on the include path.
#include "eidolith_vitrial.hpp"
#include <array>
#include <bitset>
#include <cassert>
#include <cstdio>
#include <cstring>

namespace {
using namespace eidolith::lumen;
struct Quad {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Quad)==68);
constexpr unsigned styles[]={0,1,2,3,4,5,7,8};
using Sky=vitrial::Sky<Quad>;
constexpr int w=424,h=192;
using Silhouette=std::bitset<w*h>;
constexpr unsigned allowance=4096-kVistaBudget;
using Records=std::array<Quad,allowance+1>;
static Records first{},replay{};

// Rasterize the actual snapped rectangles without tint or illumination.
// A palette swap, rearranged brush order or an extra interior window must
// never count as a new architecture family.
Silhouette form(unsigned style,bool alternate,unsigned quality,unsigned& peak) {
    auto emit=[&](unsigned limit) {
        Sky s{first.data(),w,h,0,180,16,.8f,.6f,138,.2f,style==1};
        s.region=style;
        s.quality=quality;
        s.limit=limit;
        s.group([&] {
            horizon::Rooftops<Sky>{s,horizon::colors(s),w/2,180,2,summits::grain(139)}
                .draw(alternate);
        });
        return s;
    };
    const auto s=emit(384);
    assert(s.count && !s.dropped && !s.deferred);
    peak=std::max(peak,s.count);
    Silhouette silhouette;
    for(unsigned i=0;i<s.count;++i) {
        const auto& q=first[i];
        assert(q.x0>=0 && q.x1<=w && q.y0>=0 && q.y1<=h);
        assert(q.x1>q.x0 && q.y1>q.y0 && q.flags==0);
        for(int y=int(q.y0);y<int(q.y1);++y)
            for(int x=int(q.x0);x<int(q.x1);++x)silhouette.set(y*w+x);
    }
    assert(silhouette.count()>800);
    first[s.count-1].flags=145;
    const auto shortByOne=emit(s.count-1);
    assert(!shortByOne.count && !shortByOne.dropped && shortByOne.deferred==s.count);
    assert(first[s.count-1].flags==145);
    return silhouette;
}

void forms() {
    static std::array<Silhouette,16> shapes{};
    unsigned peak=0;
    std::size_t smallest=w*h;
    for(unsigned quality : {3u,4u}) {
        unsigned n=0;
        for(unsigned style:styles)for(bool alt:{false,true}) {
            const auto shape=form(style,alt,quality,peak);
            for(unsigned i=0;i<n;++i)smallest=std::min(smallest,(shape^shapes[i]).count());
            shapes[n++]=shape;
        }
        assert(n==16);
    }
    assert(smallest>300);
    std::printf("HORIZON_FORMS_PASS 16 uncolored silhouettes per tier, minimum %zu pixels apart, peak %u records\n",
                smallest,peak);
}

// Compare the actual rooftop geometry at a fixed phase. A tint change
// alone must not pass. Every variant remains one atomic group and the
// clock can stop, wrap and return without any retained particle state.
void weatherline() {
    unsigned cases=0,peak=0;
    for(unsigned style : {0u,2u,3u,4u,5u,8u})for(bool alt : {false,true}) {
        if(style==8 && !alt)continue; // Lighthouse has no gutter.
        for(unsigned quality : {3u,4u})for(unsigned seed : {12u,138u,223u,541u,65535u}) {
            auto draw=[&](Records& out,float storm,float phase) {
                Sky s{out.data(),w,h,0,180,16,phase,.65f,seed,storm,false};
                s.quality=quality;
                s.limit=384;
                s.region=style;
                out[s.limit].flags=221;
                s.group([&] {
                    horizon::Rooftops<Sky>{s,horizon::colors(s),w/2,180,2,summits::grain(seed)}
                        .draw(alt);
                });
                assert(out[s.limit].flags==221 && s.count && !s.dropped && !s.deferred);
                peak=std::max(peak,s.count);
                for(unsigned i=0;i<s.count;++i) {
                    const auto& q=out[i];
                    assert(q.x0>=0 && q.x1<=w && q.y0>=0 && q.y1<=h);
                    if(style==5)assert(q.x0>=w/2-48 && q.x1<=w/2+48);
                    assert(q.ta>=0 && q.ta<=1 && q.ba>=0 && q.ba<=1);
                }
                return s.count;
            };
            // Dry air carries grit over Sunscar, rain feeds the spouts.
            const float active=style==5?0.f:1.f;
            const auto n=draw(first,active,0);
            auto shapeChanged=[&](unsigned count) {
                if(count!=n)return true;
                for(unsigned i=0;i<n;++i) {
                    const auto& a=first[i];
                    const auto& b=replay[i];
                    if(a.x0!=b.x0 || a.y0!=b.y0 || a.x1!=b.x1 || a.y1!=b.y1)return true;
                }
                return false;
            };
            const auto reversed=draw(replay,1-active,0);
            assert(shapeChanged(reversed));
            // With this centered camera, the full grit arc fits, and
            // a rain chain is never culled before it reaches the ledge.
            if(style==5)assert(n==reversed+(quality==4?16u:10u));
            if(style==0 || style==8 || style==4)assert(n>reversed);
            bool moved=false;
            for(unsigned i=1;i<=8;++i)
                moved|=shapeChanged(draw(replay,active,.137f*i));
            assert(moved);
            draw(replay,.5f,6.279f);
            assert(draw(replay,active,0)==n && !std::memcmp(first.data(),replay.data(),n*sizeof(Quad)));
            ++cases;
        }
    }
    std::printf("HORIZON_WEATHER_PASS %u dry-wet pairs, peak %u/384 records\n",cases,peak);
}

// The third tier retains the original twenty-stone faces. Reapply the
// inlay one stone at a time and compare the entire paint stack per pixel
// to the high tier, including translucent material order at tiny scales.
// Center on pier zero of seed 1 so one intact arch fills the view with
// no banners or adjacent arches falling across its outer columns.
void seams() {
    using Image=std::array<unsigned,320*384>;
    static Image reference{},merged{};
    const horizon::SkyPaint paint{0,0xffff0000,0xff00ff00,0xff0000ff,0};
    assert(summits::grain(1)%3==1);
    unsigned saved=0;
    for(unsigned i=0;i<384;++i) {
        const float unit=1.f+i*.115f;
        const float span=unit*6.65f;
        const int width=int(span)-2,height=int(unit*8)+5;
        const float shift=(int(i%17)-8)*.1f;
        const float eye=float((.5-1./85+shift/span)/.015);
        const float base=7.25f*unit+3+(i%9)*.111f;
        const float opacity=(i%2)?1.f:.375f;
        auto draw=[&](Image& image,unsigned tier) {
            image.fill(0);
            Sky s{first.data(),float(width),float(height),eye,base,unit,0,.6f,1,0,false};
            s.quality=tier;s.opacity=opacity;
            horizon::aqueduct(s,paint,unit,[](float,float,unsigned){});
            if(tier==3) {
                const summits::Drift road(.015*eye+1./85,s.w,span);
                const float left=road.edge(0,span),deck=base-7.25f*unit;
                assert(road.first==0 && left<=0 && left+span>=s.w);
                for(int j=0;j<20;++j)if(j<5 || j>14)
                    s.bar(left+j*(span/20),deck+.44f*unit,left+(j+1)*(span/20),
                          deck+.55f*unit,horizon::tone(paint.lee,194));
            }
            assert(!s.dropped && !s.deferred);
            for(unsigned n=0;n<s.count;++n) {
                const auto& q=first[n];
                const unsigned mark=q.ta!=q.ba ? 4 : q.tr>0 ? 1 : q.tg>0 ? 2 : 3;
                assert(q.ta==(mark==2 || mark==4 ? 194.f/255 : 1.f)*opacity);
                for(int y=std::max(0,int(q.y0));y<std::min(height,int(q.y1));++y)
                    for(int x=std::max(0,int(q.x0));x<std::min(width,int(q.x1));++x) {
                        auto& pixel=image[y*width+x];
                        assert(pixel<0x10000000u);
                        pixel=(pixel<<4)|mark;
                    }
            }
            return s.count;
        };
        const auto before=draw(reference,3);
        const auto after=draw(merged,4);
        assert(reference==merged && after<=before);
        saved+=before-after;
    }
    assert(saved>2000);
    std::printf("HORIZON_JOINTS_PASS 384 identical paint stacks, %u fewer records\n",saved);
}

// Isolate architecture and its supporting terraces to measure their cost
// and exercise both edges of a view, signed travel and a return after fold.
void sweep() {
    unsigned peak=0,total=0,attempted=0,emitted=0,culled=0;
    for(unsigned style:styles)for(unsigned quality:{3u,4u}) {
        bool moving=false,changes=false;
        for(int j=0;j<256;++j) {
            const float width=j%3==0 ? 541.f : j%3==1 ? 1482.f : 2304.f;
            const float unit=11.f+(j%15)*2.5f;
            const float eye=(j-128)*74.875f;
            const float storm=(j%11)*.1f;
            const float time=j*.02454369f;
            const auto seed=(j*173u)&65535u;
            auto render=[&](Records& out,float pos,float span,float phase,float rain) {
                out.back().flags=713;
                Sky s{out.data(),span,1024,pos,680,unit,phase,.6f,seed,rain,style==1};
                s.region=style;
                s.limit=allowance;
                s.quality=quality;
                horizon::landmarks(s,horizon::colors(s),unit);
                assert(s.count<=allowance && out.back().flags==713);
                assert(!s.dropped && !s.deferred);
                return s;
            };
            const auto a=render(first,eye,width,time,storm);
            auto same=[&](const Sky& b) {
                return b.count==a.count &&
                    std::memcmp(first.data(),replay.data(),a.count*sizeof(Quad))==0;
            };
            render(replay,-eye,1200,time,storm);
            const auto b=render(replay,eye,width,time,storm);
            assert(same(b) && a.culled==b.culled);
            if(!moving)moving=!same(render(replay,eye,width,time+.7f,storm));
            if(!changes)changes=!same(render(replay,eye,width,time,1.f-storm));
            peak=std::max(peak,a.count);
            ++total;
            attempted+=a.count+a.culled+a.deferred+a.dropped;
            emitted+=a.count;
            culled+=a.culled;
        }
        assert(changes && moving);
    }
    assert(attempted==emitted+culled);
    std::printf("HORIZON_ROUTE_PASS %u return views, peak %u, %u attempted %u emitted %u culled, 0 deferred 0 dropped\n",
                total,peak,attempted,emitted,culled);
}
}

int main() {
    forms();
    weatherline();
    seams();
    sweep();
}
