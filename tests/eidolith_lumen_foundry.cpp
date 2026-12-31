// SPDX-License-Identifier: Apache-2.0
#include "eidolith_wild.hpp"
#include "eidolith_arsenal.hpp"
#include <vector>
#include <cassert>
#include <cstdint>
#include <iterator>
#include <cstdio>

using namespace eidolith::lumen;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};

static bool usesPose(const Q& quad,const foundry::Frame& f) {
    return quad.flags==4 && std::min(quad.u0,quad.u1)==f.x/float(foundry::width) &&
        std::max(quad.u0,quad.u1)==(f.x+f.w)/float(foundry::width) &&
        quad.v0==f.y/float(foundry::height) && quad.v1==(f.y+f.h)/float(foundry::height);
}

// Reassemble the complete atlas rectangle. Every leg row must meet the
// previous row both on screen and in the texture, with no duplicated band.
static bool usesStride(const Q* parts,const foundry::Frame& f,bool hoofed) {
    if(!hoofed)return usesPose(parts[0],f);
    Q whole=parts[0];
    for(unsigned i=1;i<=6;++i) {
        const Q& a=parts[i-1];
        const Q& b=parts[i];
        assert(b.flags==4 && b.u0==whole.u0 && b.u1==whole.u1);
        assert(a.v1==b.v0 && a.y1==b.y0 && b.v1>b.v0 && b.y1>b.y0);
        assert(b.v0==(f.y+f.oy-7+i)/float(foundry::height));
        assert(std::abs((b.x1-b.x0)-(whole.x1-whole.x0))<.0001f);
        assert(b.ta==1 && b.ba==1 && b.tr==1 && b.tg==1 && b.tb==1 && b.br==1 && b.bg==1 && b.bb==1);
    }
    whole.v1=parts[6].v1;
    return usesPose(whole,f);
}

static void loadedHooves() {
    using namespace foundry;
    // Lower-leg centre and average band weight measured on the actual
    // Foundry walk cells, from oy-3 through oy, alpha >= 32. Units are
    // sixteenths of a tile. Test changes of pose as well as held poses.
    struct Contact {float centre,weight;};
    constexpr Contact goat[]={{-1.4575f,.7859f},{-3.3580f,.7826f},{-.2076f,.8084f},
                              {-.9134f,.8054f},{-.5333f,.8068f},{-3.8172f,.7994f}};
    constexpr Contact deer[]={{.6194f,.8685f},{1.1482f,.8423f},{2.9954f,.8610f},{1.7947f,.8548f}};
    for(int id:{24,26})for(int dir:{-1,1})for(int intent:{1,2,5,6,7})for(float pitch:{12.f,24.f,39.5f}) {
        Playback clock;
        Q out[kAtlasAnimalBudget+1]{};
        out[kAtlasAnimalBudget].flags=0xabbacafeu;
        Q q{0,120,pitch,0,float(id),float(dir),float(intent),0,1,0,19,0,0,0,0,3,8};
        const auto& travel=tracks[bodies[id-4][1]];
        assert(travel.count==(id==24?6:4) && travel.west);
        const auto& idle=tracks[bodies[id-4][0]];
        const float scale=pitch*(id==24?2.25f:2.40f)/42.f;
        const unsigned moving=intent==5?7u:9u;
        auto render=[&](int world,int tick,float camera=0.f){
            clock.begin();
            q.x0=210+camera+world*pitch/16.f;
            q.y1=float(tick%240);
            q.tg=float(((world*int(q.v0))%16+16)%16);
            const auto n=drawWild(q,out,kAtlasAnimalBudget,420,260,&clock);
            assert(out[kAtlasAnimalBudget].flags==0xabbacafeu);
            return n;
        };
        const int start=-32*dir;
        assert(render(start-dir,233)==1);
        const Frame* previous=nullptr;
        float foot=0;
        float stock[16]{},drawn[16]{};
        unsigned held=0;
        for(int i=0;i<16;++i) {
            assert(render(start+i*dir,236+3*i)==moving);
            const auto& f=pose(travel,dir<0,duration(travel)*i/16u);
            assert(usesStride(out,f,true));
            assert(std::abs(out[0].x0+f.ox*scale-q.x0)<.0001f);
            const float floor=q.y0+pitch*.5f;
            for(int j=0;j<6;++j) {
                assert(std::abs(out[j].y1-(floor+(j-6)*scale))<.0001f);
                assert(std::abs(out[j+1].x0-out[j].x0)<.40f*scale);
            }
            assert(std::abs(out[6].y1-(floor+(f.h-f.oy)*scale))<.0001f);
            const float next=out[6].x0+f.ox*scale;
            const float shift=(next-q.x0)*dir*16.f/pitch;
            assert(std::abs(shift)<=1.2501f);
            const auto index=&f-(cells+travel.start+(dir<0?travel.count:0));
            const Contact c=(id==24 ? goat : deer)[index];
            stock[i]=c.centre;
            drawn[i]=c.centre+c.weight*shift;
            if(previous==&f) {
                ++held;
                const float slide=(next-foot)*dir*16.f/pitch;
                assert(slide>=-.0001f && slide<=.7501f);
            }
            previous=&f;
            foot=next;
        }
        assert(held==16u-travel.count);
        for(unsigned pace=1;pace<=4;++pace) {
            float before=0,after=0,peakBefore=0,peakAfter=0;
            for(unsigned i=0;i<16;++i) {
                const unsigned j=(i+pace)%16;
                const float a=float(pace)+stock[j]-stock[i],b=float(pace)+drawn[j]-drawn[i];
                before+=a*a;
                after+=b*b;
                peakBefore=std::max(peakBefore,std::abs(a));
                peakAfter=std::max(peakAfter,std::abs(b));
            }
            assert(after<before && peakAfter<=peakBefore+.0001f);
        }
        const int stop=start+15*dir;
        for(int i=-9;i<=9;++i) {
            assert(render(stop,281,float(i))==moving);
            assert(std::abs(out[6].x0+previous->ox*scale-foot-i)<.0001f);
        }
        assert(render(stop,284)==moving && render(stop,286)==moving);
        assert(render(stop,287)==1 && usesPose(out[0],pose(idle,dir<0,0)));
        q.v0=-q.v0; // Resting on a nonzero phase must survive turning.
        assert(render(stop,290)==1 && usesPose(out[0],pose(idle,dir>0,0)));
        assert(render(stop-dir,293)==moving);
        q.v1=1;
        assert(render(stop-2*dir,296)==1);
        q.tr=0; q.v1=0;
        assert(render(stop-3*dir,299)==1 && usesPose(out[0],pose(travel,dir>0,0)));
    }
}

static void wildlifeMotion() {
    using namespace foundry;
    Playback clock;
    Q out[kAtlasAnimalBudget]{};
    Q q{210,130,32,0,0,1,1,0,1,0,159,0,0,0,0,3,8};
    auto render=[&](unsigned tick) {
        q.y1=float(tick%240);
        clock.begin();
        const auto n=drawWild(q,out,kAtlasAnimalBudget,420,260,&clock);
        assert(n>=1 && (n<=3 || ((q.u0==24 || q.u0==26) && n==9)) && out[0].flags==4);
        return n;
    };
    auto role=[&](unsigned index) -> const Track& {
        return tracks[bodies[unsigned(q.u0)-4][index]];
    };
    auto uses=[&](unsigned index) {
        const auto& t=role(index);
        const auto start=t.start+(t.west && q.v0<0 ? t.count : 0);
        for (int i=0;i<t.count;++i) if (usesPose(out[0],cells[start+i])) return true;
        return false;
    };
    // A reached air goal isn't a perch. A bat heading for the roof
    // cannot tuck into its roost until the actual arrival snapshot.
    for (float dir:{-1.f,1.f}) {
        q.v0=dir;
        for (int id:{7,8,9,10,11,12,13,20,28,34,36}) {
            q.u0=float(id);
            q.u1=7; q.v1=0;
            render(0);
            assert(uses(1));
            q.v1=1;
            render(3);
            assert(uses(3));
            if (id==34 || id==36) continue;
            q.u1=1;
            render(6);
            assert(uses(1));
            if (id==8 || id==10) {
                q.u1=4;
                render(9);
                const auto& f=pose(role(3),dir<0,0);
                const float scale=(out[0].x1-out[0].x0)/f.w;
                assert(std::abs(out[0].y0+f.oy*scale-146.f)<.001f);
            }
        }
        for (int id:{6,8,16,34}) {
            q.u0=float(id);
            q.u1=1; q.v1=(id==16 || id==34) ? 1.f : 0.f;
            Q prior{};
            unsigned changes=0;
            for (unsigned tick=0;tick<720;++tick) {
                render(tick);
                if (tick>=480) {
                    assert(uses(id==16 ? 3 : 1));
                    changes+=out[0].u0!=prior.u0 || out[0].v0!=prior.v0;
                }
                prior=out[0];
            }
            assert(changes>=3); // still breathing or in flight after eight seconds
        }
        q.v1=0;
        for (int id:{21,22,24,25,26,27,30,32,40,42}) {
            q.u0=float(id); q.u1=1; q.tr=1; q.tg=0;
            assert(render(236)==1); // no evidence of motion yet
            const auto& walk=role(id==22 ? 2 : 1);
            const bool hoofed=id==24 || id==26;
            const unsigned count=(id==21 || id==30) ? 1u : hoofed ? 9u : 3u;
            for (unsigned step=1;step<=16;++step) {
                q.tg=float(step%16);
                const unsigned tick=236+step*3;
                assert(render(tick)==count);
                assert(usesStride(out,pose(walk,dir<0,duration(walk)*(step%16)/16),hoofed));
                for (unsigned j=hoofed?7u:1u;j<count;++j) {
                    assert(!out[j].flags && out[j].y0>=130 && out[j].y1<=146);
                    assert(dir>0 ? out[j].x1<210 : out[j].x0>210);
                }
                q.x0+=12;
                assert(render(tick+1)==count);
                assert(usesStride(out,pose(walk,dir<0,duration(walk)*(step%16)/16),hoofed));
                q.x0-=12;
            }
            assert(render(290)==1 && uses(0)); // grazing pause, goal remains ahead
            q.tg=3;
            assert(render(293)==count);
            q.tr=0;
            assert(render(296)==1);
            const auto still=out[0];
            q.tg=12;
            assert(render(332)==1 && out[0].u0==still.u0 && out[0].v0==still.v0);
        }
        q.tr=1; q.u1=5;
        for (int id:{21,25}) {
            q.u0=float(id); q.tg=0;
            render(0); q.tg=3;
            assert(render(3)==1 && uses(3)); // crouched stalk, no scuff
        }
        for (int id:{15,17}) {
            q.u0=float(id); q.u1=5;
            for (unsigned tick=0;tick<240;++tick) {
                assert(render(tick)==2 && out[1].flags==4);
                assert(out[1].x0>=194 && out[1].x1<=226);
                assert(out[1].y0>=114 && out[1].y1<=146);
            }
            q.u1=1;
            assert(render(0)==1);
        }
    }
    std::puts("WILDLIFE_PASS flight, roost, shelter, stalks, water signs, measured gait and rest");
}

int main() {
    using namespace foundry;
    loadedHooves();
    wildlifeMotion();
    static_assert(width==1792 && height==2048);
    std::vector<uint8_t> page(width * height * 4u, 0xa5);
    arsenal::uploadEquipment<width,height>(page.data());
    size_t written=0;
    for (unsigned y=0; y<height; ++y) for (unsigned x=0; x<width; ++x) {
        const auto* p=page.data()+(y*width+x)*4u;
        const bool inside=y<512 && x>=512;
        if (inside && written<std::size(arsenal::ink) &&
            (arsenal::ink[written]>>12)==y*arsenal::shelf+(x-512)) {
            const auto v=arsenal::ink[written++];
            assert(p[0]==((v>>8)&15)*17 && p[1]==((v>>4)&15)*17 &&
                   p[2]==(v&15)*17 && p[3]==255);
        } else {
            assert(p[0]==0xa5 && p[1]==0xa5 && p[2]==0xa5 && p[3]==0xa5);
        }
    }
    assert(written==std::size(arsenal::ink) && written>20000);
    // The combined upload fills only previously unused habitat pixels.
    auto combined=page;
    arsenal::upload<width,height>(combined.data());
    size_t added=0;
    for (unsigned y=0; y<height; ++y) for (unsigned x=0; x<width; ++x) {
        const unsigned offset=(y*width+x)*4;
        const bool sign=x>=512 && y>=480 && y<512;
        if (sign && added<std::size(habitat::dots) &&
            (habitat::dots[added]>>16)==(y-480)*1280+(x-512)) {
            const unsigned c=habitat::dots[added++];
            assert((combined[offset]>>3)==((c>>11)&31) && (combined[offset+1]>>2)==((c>>5)&63));
            assert((combined[offset+2]>>3)==(c&31) && combined[offset+3]==255);
        } else {
            for(unsigned i=0;i<4;++i) assert(page[offset+i]==combined[offset+i]);
        }
    }
    assert(added==std::size(habitat::dots) && added>4000);
    bool visited[std::size(habitat::frames)]{};
    for (int kind:{12,14,16,18,20,22,24,26,28,30,32,38,40,42}) {
        for(int act:{0,1,3,6,11}) {
            const auto c=habitat::sign(kind,act).clip;
            const bool aquatic=kind==14 || kind==16;
            assert(bool(c.count)==(aquatic ? act<=7 : act==11));
            if (!c.count) continue;
            for(unsigned tick=0;tick<240;++tick) {
                const auto& f=habitat::frame(c,tick,159,true);
                visited[&f-habitat::frames]=true;
                assert(&f==&habitat::frame(c,tick+240,159,true));
                assert(&habitat::frame(c,tick,159,false)==&habitat::frames[c.first]);
                Q q{210,130,32,float(tick),float(kind),1,float(act),0,1,0,159,0,0,0,0,3,8};
                Q a{},b{};
                assert((habitat::draw<width,height>(q,a)));
                q.v0=-1;
                assert((habitat::draw<width,height>(q,b)));
                assert(a.flags==4 && a.u0==b.u1 && a.u1==b.u0 && a.v0==b.v0);
                assert(a.x0<a.x1 && a.y0<a.y1 && std::abs(a.x1+b.x0-420)<.001f);
                assert(a.u0*width>=512 && a.u1<=1 && a.v0*height>=480 && a.v1*height<=512);
                assert(aquatic ? a.y0>=114 && a.y1<=146 : a.y1<=146);
            }
        }
    }
    for (bool v:visited) assert(v);
    for (const auto& f:habitat::frames) {
        unsigned opaque=0;
        for (int y=-1;y<=f.h;++y) for (int x=-1;x<=f.w;++x) {
            const unsigned i=((480+f.y+y)*width+512+f.x+x)*4+3;
            if (y<0 || x<0 || y==f.h || x==f.w) assert(combined[i]==0xa5);
            opaque+=combined[i]==255;
        }
        assert(opaque>2);
    }
    std::printf("HABITAT_PASS %zu opaque texels, %zu poses, gutters, mirroring, wrap and reduced motion\n",
                added,std::size(habitat::frames));
    Q equipment{0,0,1,1,3.5f,0,1,1,1,1,1,1,1,1,1,1,4};
    const auto mirrored=scene(equipment);
    assert(mirrored.u0==1 && mirrored.u1*width==512 && mirrored.v1*height==512);
    std::printf("ARSENAL_PAGE_PASS %zu texels in %ux%u, scene and bodies untouched\n",written,width,height);
    static_assert(std::size(bodies)==40);
    Q sceneQuad{0,0,1,1,.25f,.125f,.5f,1,1,1,1,1,1,1,1,1,4};
    auto mapped=scene(sceneQuad);
    assert(std::abs(mapped.u0*width-128)<.001f && std::abs(mapped.v1*height-512)<.001f);
    sceneQuad.flags=3;
    assert(scene(sceneQuad).v1==1);
    for (const auto& table:bodies) for (auto i:table) assert(i<std::size(tracks));
    for (const auto& t:tracks) {
        assert(t.count>0 && t.start+t.count*(1u+t.west)<=std::size(cells));
        for (unsigned side=0;side<=t.west;++side) {
            uint32_t ms=0;
            for (unsigned i=0;i<t.count;++i) {
                auto& f=cells[t.start+i+side*t.count];
                assert(f.w && f.h && f.x+f.w<width && f.y+f.h<height && f.y>512);
                assert(f.end>ms);
                assert(&pose(t,side,ms)==&f);
                assert(&pose(t,side,f.end-1)==&f);
                ms=f.end;
            }
            assert(&pose(t,side,ms)==&pose(t,side,t.loop ? 0 : ms-1));
        }
    }
    Playback clock;
    static_assert(std::size(bosses)==10);
    for (const auto& row:bosses) for (auto i:row) assert(i<std::size(tracks));
    for (unsigned id=1;id<=10;++id) {
        for (unsigned phase=1;phase<=5;++phase) for (int wave:{-1,1}) {
            for (unsigned tick=0;tick<300;++tick) {
                clock.begin();
                Q q{10,15,110,115,0,0,1,1,1,.8f,.6f,1,float(id),float(phase),
                    float(wave)*float(299-tick),float(wave)*float(1+tick%240),14};
                assert(clock.duel(q) && q.flags==4);
                assert(q.u0>0 && q.u1<=1.f && q.v0>512.f/height && q.v1<1.f);
                assert(q.x1>q.x0 && q.y1>q.y0 && q.br==q.tr && q.ba==1.f);
            }
        }
    }
    Q malformed{};
    assert(!clock.duel(malformed));
    malformed.br=std::nanf("");
    assert(!clock.duel(malformed));
    static_assert(std::size(market)==2);
    assert(!clock.keeper(malformed));
    for (unsigned role=0;role<=1;++role) for (unsigned mode=0;mode<3;++mode) {
        const auto& t=tracks[market[role][mode]];
        assert(t.count==6 && t.west);
        for (float dir:{-1.f,1.f}) {
            Playback counter;
            unsigned poses=0;
            for (unsigned step=0;step<300;++step) {
                counter.begin();
                Q q{140,120,20,float((231+step)%240),float(role),dir,float(mode),1,1,1,1,1,1,1,1,1,15};
                Q invalid=q;
                invalid.u1=std::nanf("");
                assert(!counter.keeper(invalid));
                invalid=q;
                invalid.u0=2;
                assert(!counter.keeper(invalid));
                assert(counter.keeper(q) && q.flags==4);
                assert(q.x0<140 && q.x1>140 && q.y0>75 && q.y0<96 && q.y1>=120 && q.y1<126);
                for (unsigned i=0;i<t.count;++i) {
                    const auto& f=cells[t.start+(dir<0 ? t.count : 0)+i];
                    if (q.u0==float(f.x)/width && q.v0==float(f.y)/height) poses|=1u<<i;
                }
                if (!t.loop && step>120) {
                    const auto& f=pose(t,dir<0,duration(t));
                    assert(q.u0==float(f.x)/width && q.v0==float(f.y)/height);
                }
            }
            assert(poses==63);
        }
    }
    Q out[kAtlasAnimalBudget]{};
    for (int id=4;id<=43;++id) {
        bool changed=false;
        for (int action=0;action<=12;++action) {
            for (float facing:{-1.f,1.f}) {
                Q first{};
                for (int tick=0;tick<330;++tick) {
                    clock.begin();
                    Q q{210,130,24,float(tick%240),float(id),facing,float(action),0,
                        1,0,123,0,0,0,0,3,8};
                    const unsigned count=drawWild(q,out,kAtlasAnimalBudget,420,260,&clock);
                    assert(count>=1 && count<=kAtlasAnimalBudget && out[0].flags==4);
                    assert(out[0].v0>=512.f/height && out[0].v1<1.f);
                    assert(out[0].x1>out[0].x0 && out[0].y1>out[0].y0);
                    if (action==8 || action==9) assert(count>1 && !out[1].flags);
                    if (habitat::sign(id,action).clip.count) {
                        assert(count==(action==11 ? 4u : 2u) && out[count-1].flags==4);
                        if(action==11) assert(out[1].flags==0 && out[2].flags==0);
                    }
                    if (!tick) first=out[0];
                    else changed|=out[0].u0!=first.u0 || out[0].v0!=first.v0;
                    q.x0=-500;
                    assert(drawWild(q,out,kAtlasAnimalBudget,420,260,&clock)==0);
                }
            }
        }
        assert(changed);
    }
    std::printf("Foundry playback verified: %zu tracks, %zu poses, 343200 visitors, 30000 duels, 3600 market draws\n",
                std::size(tracks), std::size(cells));
}
