// SPDX-License-Identifier: Apache-2.0
#include "eidolith_ruins.hpp"
#include "eidolith_wild.hpp"
#include <array>
#include <cassert>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <limits>
struct Instance {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};

static void skyShelves(){
    using namespace eidolith::lumen;
    constexpr unsigned limit=230;
    using Pose=std::array<Instance,limit+1>;
    using Mask=std::array<bool,140*88>;
    std::array<Mask,6> outlines{};
    Pose out{},origin{},legacy{},summit{};
    unsigned peak=0,poses=0;
    // At 20 px per tile the roof and both piers fit entirely. Rasterise
    // the unlit exterior without tint, the dial, the haze or the piers.
    for(int state=0;state<4;++state)for(int shelf=0;shelf<=5;++shelf) {
        Instance q{70,170,20,0,1,-1,40,float(4+state),float(0x534b03),0,-75,180,float(shelf),0,0,0,7};
        unsigned framesize=0;
        for(int t=0;t<240;++t){
            q.y1=float(t);
            out[limit].flags=0xface;
            const unsigned n=drawRuin(q,out.data(),limit,140,180);
            assert(n>0 && n<limit && out[limit].flags==0xface);
            peak=std::max(peak,n);
            ++poses;
            if(!t){
                origin=out;
                framesize=n;
                if(!shelf)legacy=out;
                if(state<2)assert(!std::memcmp(out.data(),legacy.data(),n*sizeof(Instance)));
                if(state>=2){
                    // Haze, both five-stone legs, the lintel and the
                    // original pair of curved supports are unchanged.
                    assert(n>78 && !std::memcmp(out.data(),legacy.data(),78*sizeof(Instance)));
                    if(shelf==5){
                        if(state==2)summit=out;
                        else assert(!std::memcmp(out.data(),summit.data(),n*sizeof(Instance)));
                    }
                }
            }
            assert(n==framesize);
            if(state!=3 || shelf==5)assert(!std::memcmp(out.data(),origin.data(),n*sizeof(Instance)));
            else if(t==40)assert(std::memcmp(out.data(),origin.data(),n*sizeof(Instance))!=0);
            for(unsigned j=0;j<n;++j){
                const auto& a=out[j];
                assert(!a.flags && a.x0<a.x1 && a.y0<a.y1 && a.ta>=0 && a.ta<=1 && a.ba>=0 && a.ba<=1);
                // Only the existing translucent gust may cross the steering
                // channel below the lintel. A summit has no outbound gust.
                if(j>=78 && a.y1>120.f && a.x0<79.f && a.x1>61.f)
                    assert(state==3 && shelf<5 && a.ta==0.f && a.ba<1.f);
                if(t==0 && state==2 && j>=78) {
                    for(int y=int(a.y0+.5f);y<std::min(88,int(a.y1+.5f));++y)
                        for(int x=int(a.x0+.5f);x<int(a.x1+.5f);++x)
                            if(x<36 || x>=104)outlines[shelf][y*140+x]=true;
                }
            }
        }
        for(float offset:{-42.f,0.f,140.f,179.f})for(unsigned cap:{0u,1u,33u,95u,229u,230u}){
            q.x0=offset;
            out[cap].flags=0xface;
            assert(drawRuin(q,out.data(),cap,140,180)<=cap && out[cap].flags==0xface);
        }
    }
    unsigned closest=140*88;
    for(unsigned i=1;i<6;++i)for(unsigned j=0;j<i;++j){
        unsigned difference=0;
        for(unsigned k=0;k<outlines[i].size();++k)
            difference+=outlines[i][k]!=outlines[j][k];
        closest=std::min(closest,difference);
    }
    assert(closest>=100);
    // The lower bell also carries a tier in some worlds. Do not restyle
    // it. Unknown and fractional upper tags retain the round instrument.
    for(float flags:{3.f,7.f,11.f}){
        Instance q{70,170,20,40,1,-1,40,flags,0,0,0,0,0,0,0,0,7};
        auto n=drawRuin(q,origin.data(),limit,140,180);
        for(float tag:{-1.f,.5f,1.f,2.f,3.f,4.f,5.f,6.f,21.f}){
            if(flags==7.f && tag>=1.f && tag<=5.f)continue;
            q.br=tag;
            assert(drawRuin(q,out.data(),limit,140,180)==n);
            assert(!std::memcmp(origin.data(),out.data(),n*sizeof(Instance)));
        }
    }
    printf("Sky shelves %u poses, %u / %u quads, closest outer profiles differ by %u pixels at 20px.\n",
           poses,peak,limit,closest);
}

static void pearlBeacon(){
    using namespace eidolith::lumen;
    constexpr unsigned limit=170;
    using Pose=std::array<Instance,limit+1>;
    Pose out{},initial{},broken{};
    unsigned peak=0,brokenSize=0;
    for(int depth:{4,5,6})for(int side:{-1,1,0})for(int state=0;state<4;++state){
        // side 0 fills the entire depth strip to exercise the upper bound.
        Instance q{520,380,20,0,3,-1,-float(depth),float(state),0,0,0,0,0,0,0,0,7};
        unsigned water=0;
        float* packed[]={&q.tr,&q.tg,&q.tb,&q.ta,&q.br,&q.bg,&q.bb};
        for(int j=0;j<14;++j)if(!side || (j-6)*side>-3){
            *packed[j/2]+=float(depth<<((j%2)*8));
            water+=5;
        }
        unsigned shell=0;
        for(int tick=0;tick<240;++tick){
            q.y1=float(tick);
            out[limit].flags=0xfade;
            const unsigned n=drawRuin(q,out.data(),limit,1040,850);
            assert(n<limit && n>water && out[limit].flags==0xfade);
            peak=std::max(peak,n);
            if(!tick){
                initial=out;
                shell=n-water;
                if(state==0){brokenSize=shell;broken=out;}
                if(state==1){
                    assert(shell==brokenSize);
                    assert(!std::memcmp(broken.data(),out.data(),shell*sizeof(Instance)));
                }
            }
            // Exclude the two haze quads and the independently moving sea.
            assert(n==shell+water);
            for(unsigned i=2;i<shell;++i)assert(out[i].x1<=520 || out[i].x0>520);
            bool moved=std::memcmp(out.data(),initial.data(),shell*sizeof(Instance))!=0;
            assert(moved==(state==3 && tick!=0));
        }
    }
    printf("TRL1 pearl beacon peak %u / %u across both coasts and a full depth strip\n",peak,limit);
}

int main(){
    using namespace eidolith::lumen;
    skyShelves();
    pearlBeacon();
    std::array<Instance,kTrailAllowance+1> out{};
    // The second bell and its route pennant use the existing TRL1 budget.
    unsigned bellPeak=0;
    for(int side:{-1,1})for(int tier:{4,8})for(int state=0;state<4;state++){
        std::array<Instance,kTrailAllowance+1> idle{};
        for(int tick=0;tick<240;tick++) {
            Instance q{320,354,32,float(tick),1,-1,40,float(state+tier),0,float(side*3),0,0,0,0,0,0,7};
            out.fill({});
            unsigned n=drawRuin(q,out.data(),400,640,400);
            assert(n>0 && n<=400 && !out[n].flags && out[n].x1==0);
            bellPeak=std::max(bellPeak,n);
            if(!tick)idle=out;
            if(tier==4 && state==3 && tick==31)assert(std::memcmp(idle.data(),out.data(),sizeof(out)));
            for(unsigned j=0;j<n;j++){
                assert(out[j].x1>out[j].x0 && out[j].y1>out[j].y0 && std::isfinite(out[j].x1));
            }
            for(unsigned cap:{0u,1u,12u,56u}) {
                out[cap].flags=0xface;
                assert(drawRuin(q,out.data(),cap,640,400)<=cap);
                assert(out[cap].flags==0xface);
            }
        }
    }
    printf("3840 tower poses, peak %u of 400 quads\n",bellPeak);
    out.fill({});
    // A distant site must not superimpose rectangular skyline silhouettes
    // over the existing hand-painted range and conifers.
    static_assert(kAtlasAnimalBudget<=kReedBudget);
    using Mask=std::array<unsigned char,48*48>;
    std::array<Mask,40> silhouettes{};
    unsigned peakAnimal=0,poses=0,closest=48*48;
    int first=0,second=0;
    for(int id=4;id<=43;++id){
        for(int sign:{-1,1})for(int act=0;act<=12;act++)for(int motion:{0,1})for(int stop:{0,1}){
            std::array<Instance,kAtlasAnimalBudget+1> still{};
            for(int tick=0;tick<240;tick+=7){
                std::array<Instance,kAtlasAnimalBudget+1> a{};
                Instance q{24,24,20,float(tick),float(id),float(sign),float(act),float(stop),float(motion),
                           float(tick%16),0,0,0,0,0,3,8};
                a.back().flags=0xaced;
                assert(!drawWild(q,a.data(),kAtlasAnimalBudget-1,48,48) && a[0].x1==0);
                unsigned n=drawWild(q,a.data(),kAtlasAnimalBudget,48,48);
                assert(n>0 && n<=kAtlasAnimalBudget && a.back().flags==0xaced);
                peakAnimal=std::max(peakAnimal,n);
                ++poses;
                const bool measure=sign==1 && act==1 && !motion && !stop && tick==0;
                if(tick==0)still=a;
                if(!motion||stop||act==8)assert(!std::memcmp(a.data(),still.data(),sizeof(a)));
                for(unsigned j=0;j<n;j++){
                    const auto& b=a[j];
                    assert(!b.flags&&b.x1>b.x0&&b.y1>b.y0&&b.x0>=0&&b.x1<=48&&b.y0>=0&&b.y1<=48);
                    assert(b.ta>0&&b.ta<=1&&b.ba>0&&b.ba<=1);
                    if(measure)for(int y=int(b.y0+.5f);y<int(b.y1+.5f);y++)
                        for(int x=int(b.x0+.5f);x<int(b.x1+.5f);x++)silhouettes[id-4][y*48+x]=1;
                }
                if(act==8||act==9)assert(a[n-1].y0<=9 && a[n-1].ta==1);
            }
        }
        for(int prev=4;prev<id;++prev){
            unsigned diff=0;
            for(unsigned j=0;j<48*48;j++)diff+=silhouettes[id-4][j]!=silhouettes[prev-4][j];
            if(diff<closest){closest=diff;first=prev;second=id;}
        }
    }
    printf("%u poses, peak %u / %u. Nearest neutral pair %d and %d differ by %u pixels at 20px.\n",
           poses,peakAnimal,kAtlasAnimalBudget,first,second,closest);
    fflush(stdout);
    assert(closest>=10);
    {
        Instance q{24,24,20,10,4,1,1,0,1,3,0,0,0,0,0,3,8};
        for(auto field:{&q.u0,&q.v0,&q.u1,&q.v1,&q.tr,&q.tg,&q.tb,&q.y1,&q.ba}){
            auto saved=*field;
            for(float invalid:{-2.f,44.5f,std::numeric_limits<float>::quiet_NaN()}){
                *field=invalid;
                assert(!drawWild(q,out.data(),kAtlasAnimalBudget,48,48));
            }
            *field=saved;
        }
    }
    // Revision 3 accepts an optional WLF1 mark, including the final
    // representable variant. It changes plumage even with motion reduced.
    for(int id:{12,18,20,21,28,29}){
        std::array<Instance,kAtlasAnimalBudget> still{},other{};
        Instance q{24,24,20,0,float(id),1,1,0,0,0,1,0,0,0,0,3,8};
        assert(drawWild(q,still.data(),kAtlasAnimalBudget,48,48));
        q.tb=2;
        assert(drawWild(q,other.data(),kAtlasAnimalBudget,48,48));
        assert(std::memcmp(still.data(),other.data(),sizeof(still)));
        q.tb=32769;
        assert(!drawWild(q,other.data(),kAtlasAnimalBudget,48,48));
        for(int key:{1,2,3,4,77,32768})for(int action:{1,4,7,8,9}){
            q.u1=float(action);
            q.tb=float(key);
            for(int motion:{0,1})for(int stop:{0,1}){
                q.tr=float(motion);q.v1=float(stop);
                for(int t:{0,13,55,89,150,239}){
                    q.y1=float(t);q.tg=float(t%16);
                    unsigned n=drawWild(q,other.data(),kAtlasAnimalBudget,48,48);
                    assert(n&&n<=kAtlasAnimalBudget);
                    if(!t)still=other;
                    if(!motion||stop||action==8)
                        assert(!std::memcmp(still.data(),other.data(),sizeof(Instance)*n));
                    if(action==8||action==9)assert(other[n-1].y0<=9&&other[n-1].ta==1);
                    for(unsigned j=0;j<n;j++)
                        assert(other[j].x0>=0&&other[j].x1<=48&&other[j].y0>=0&&other[j].y1<=48);
                }
            }
        }
    }
    // Same pigment, different homes. Wing beats separate in motion, yet
    // a resting or warned animal never picks a time-dependent phase.
    {
        std::array<Instance,kAtlasAnimalBudget> a{},b{};
        Instance q{24,24,20,0,20,1,1,0,0,0,1,0,0,0,0,3,8};
        for(float motion:{0.f,1.f}){
            q.tr=motion;
            q.tb=1;
            unsigned n=drawWild(q,a.data(),kAtlasAnimalBudget,48,48);
            q.tb=5;
            assert(n&&n==drawWild(q,b.data(),kAtlasAnimalBudget,48,48));
            assert((std::memcmp(a.data(),b.data(),sizeof(Instance)*n)!=0)==(motion!=0));
        }
    }
    // The same stationary body must remain legible when the ecological
    // pose changes without advancing the time or signed stride.
    for(int id:{21,22,24,26,27,29,30}) {
        std::array<Instance,kAtlasAnimalBudget> ordinary{},posed{};
        Instance q{24,24,20,0,float(id),1,1,1,0,0,0,0,0,0,0,3,8};
        assert(drawWild(q,ordinary.data(),kAtlasAnimalBudget,48,48));
        for(int action:{4,5,7}) {
            q.u1=float(action);
            posed.fill({});
            assert(drawWild(q,posed.data(),kAtlasAnimalBudget,48,48));
            assert(std::memcmp(ordinary.data(),posed.data(),sizeof(ordinary)));
        }
    }
    unsigned marshPeak=0;
    for(int t=0;t<240;t++)for(int side:{-1,1})for(int wade:{0,1})for(int motion:{0,1}){
        const int step=t<66?0:t<90?t-66:t<=150?24:t<175?174-t:0;
        const int dx=(16*step+12)/24;
        const int up=(16*(24-step)+12)/24+(step*(24-step)*13+72)/144;
        const int bits=dx|(up<<5)|(wade<<11)|((t>=90&&t<=150)?4096:0);
        Instance a{420,300,36,float(t),18,float(side),13,float(bits),float(motion),0,0,0,0,0,0,2,8};
        std::array<Instance,kReedBudget+1> reed{};
        assert(!drawWild(a,reed.data(),kReedBudget-1,1040,850));
        auto count=drawWild(a,reed.data(),kReedBudget,1040,850);
        assert(count>130 && count<kReedBudget && reed[count].x0==0);
        marshPeak=std::max(count,marshPeak);
        for(unsigned i=0;i<count;++i){
            auto& r=reed[i];
            assert(r.flags==0 && r.x1>r.x0 && r.y1>r.y0 && r.ta>0);
        }
        a.v1=4113;
        assert(!drawWild(a,reed.data(),kReedBudget,1040,850));
        a.v1=float(bits);a.ba=1;
        assert(!drawWild(a,reed.data(),kReedBudget,1040,850));
    }
    printf("Candle Frog and Bog Heron: %u / %u\n",marshPeak,kReedBudget);
    for(int kind=1;kind<=3;++kind){
        Instance distant{-900,380,18,0,float(kind),0,0,0,0,0,0,0,0,0,0,0,7};
        assert(drawRuin(distant,out.data(),400,1040,850)==2);
        for(unsigned i=0;i<2;i++)assert(out[i].x0==0&&out[i].x1==1040&&
            out[i].ta<=.25f&&out[i].ba<=.25f);
    }
    for(int zone=1;zone<=3;++zone){
        Instance q{0,0,24,0,float(zone+3),0,0,0,0,0,0,0,0,0,0,1,7};
        unsigned peak=0;
        for(float width:{400.f,1080.f,2208.f})for(float height:{410.f,1920.f})
        for(float pitch:{12.f,32.f,88.f})for(float col:{-255.5f,-143.f,-1.f,0.f,81.5f,255.5f}){
            q.x0=col;
            q.y0=col;
            q.x1=pitch;
            for(unsigned cap:{0u,1u,7u,31u,kDeepAllowance,400u}){
                out[cap].flags=999;
                const auto n=drawRuin(q,out.data(),cap,width,height);
                assert(n<=cap&&n<=kDeepAllowance&&out[cap].flags==999);
                if(cap>=kDeepAllowance)assert(n>1);
                for(unsigned i=0;i<n;++i){
                    auto& a=out[i];
                    assert(a.flags==0&&a.x1>a.x0&&a.y1>a.y0&&a.x1>0&&a.y1>0);
                    assert(a.x0<width&&a.y0<height&&a.ta>=0&&a.ta<=1&&a.ba>=0&&a.ba<=1);
                }
                peak=std::max(peak,n);
            }
        }
        // Shallow excavations must never cover the visible sky.
        q.v0=.37f;
        q.x0=0;q.y0=0;q.x1=24;
        auto shallow=drawRuin(q,out.data(),400,1200,800);
        assert(shallow>1);
        auto still=out;
        for(unsigned j=0;j<shallow;++j) assert(out[j].y0>=296.f);
        q.y1=71;
        assert(drawRuin(q,out.data(),400,1200,800)==shallow);
        assert(std::memcmp(still.data(),out.data(),sizeof(Instance)*shallow)!=0);
        q.v0=1.1f;
        assert(!drawRuin(q,out.data(),400,1200,800));
        q.v0=0;q.y1=0;
        q.x0=-64;
        auto n=drawRuin(q,out.data(),400,1440,960);
        auto copy=out;
        q.x0+=256;
        assert(drawRuin(q,out.data(),400,1440,960)==n);
        assert(!std::memcmp(copy.data(),out.data(),sizeof(Instance)*n));
        q.ba=0;
        assert(!drawRuin(q,out.data(),400,1440,960));
        q.ba=1;
        q.y0=257;
        assert(!drawRuin(q,out.data(),400,1440,960));
        q.y0=12;
        q.x1=28;
        const auto start=std::chrono::steady_clock::now();
        unsigned total=0;
        constexpr unsigned samples=12000;
        for(unsigned tick=0;tick<samples;++tick){
            q.x0=float(tick%2048)*.125f;
            total+=drawRuin(q,out.data(),400,1440,960);
        }
        const auto ns=std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now()-start).count();
        printf("TRL1 deep %d peak %u / %u, %.1f quads, host emitter %.1f ns/frame\n",
               zone,peak,kDeepAllowance,double(total)/samples,double(ns)/samples);
    }
    for(int kind=1;kind<=3;++kind){
        unsigned peak=0;
        for(int tick=0;tick<240;tick++)for(int intent=1;intent<=7;intent++)for(int dir:{-1,1}){
            Instance a{500,320,20,float(tick),float(kind),float(dir),float(intent),1,0,0,0,0,0,0,0,1,8};
            out[48].flags=999;
            assert(drawWild(a,out.data(),47,1040,850)==0);
            auto n=drawWild(a,out.data(),48,1040,850);
            assert(n>0&&n<=48&&out[48].flags==999);
            peak=std::max(n,peak);
            a.ba=2;
            assert(!drawWild(a,out.data(),48,1040,850));
        }
        printf("WLD1 %d peak %u / 48\n",kind,peak);
    }
    for(int kind=1;kind<=3;kind++){
        unsigned peak=0;
        for(int tick=0;tick<240;++tick)for(int state=0;state<4;++state){
            Instance site{520,380,18,float(tick),float(kind),kind==2?12.f:-1.f,
                kind==3?-3.f:9.f,float(state),513,513,513,513,513,513,513,50,7};
            for(unsigned cap:{0u,7u,109u,kTrailAllowance}){
                out[cap].flags=999;
                const unsigned n=drawRuin(site,out.data(),cap,1040,850);
                assert(n<=cap && out[cap].flags==999);
                for(unsigned i=0;i<n;i++){
                    auto& q=out[i];
                    assert(q.flags==0 && q.x1>q.x0 && q.y1>q.y0 && q.ta>=0 && q.ba<=1);
                }
                peak=std::max(peak,n);
            }
            site.x1=std::numeric_limits<float>::quiet_NaN();
            assert(!drawRuin(site,out.data(),kTrailAllowance,1040,850));
        }
        assert(peak>100&&peak<kTrailAllowance);
        printf("family %d peak %u / %u\n",kind,peak,kTrailAllowance);
    }
}
