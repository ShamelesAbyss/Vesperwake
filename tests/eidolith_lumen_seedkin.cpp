// SPDX-License-Identifier: Apache-2.0
#include "eidolith_wild.hpp"
#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <limits>
#include <iterator>
using namespace eidolith::lumen;

struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
constexpr int species[]={18,22,24,26,30,32,38,40,42};
using Frame=std::array<Q,kAtlasAnimalBudget+1>;
using Mask=std::array<bool,32*32>;

// At 16 pixels per young pitch the native runs are exactly pixel aligned.
// Check all toes have a ground plane and no head, ear or tail floats free.
static Mask silhouette(const Frame& art,unsigned n,int id,int action,int tick) {
    Mask mask{};
    int start=-1;
    for(unsigned i=0;i<n;++i) {
        const auto& r=art[i];
        assert(!r.flags && r.ta==1.f && r.ba==1.f);
        assert(0<=r.x0 && r.x0<r.x1 && r.x1<=32);
        assert(0<=r.y0 && r.y0<r.y1 && r.y1<=24);
        for(int y=int(r.y0);y<int(r.y1);++y)
            for(int x=int(r.x0);x<int(r.x1);++x) {
                mask[y*32+x]=true;
                if(y==23) start=y*32+x;
            }
    }
    assert(start!=-1);
    auto unseen=mask;
    std::array<int,32*32> todo{};
    unsigned head=0,tail=0;
    todo[tail++]=start;
    unseen[start]=false;
    while(head<tail) {
        const int k=todo[head++];
        for(int dy=-1;dy<=1;++dy)for(int dx=-1;dx<=1;++dx) {
            const int j=k+dy*32+dx;
            if(k%32+dx>=0 && k%32+dx<32 && j>=0 && j<int(unseen.size()) && unseen[j]){
                unseen[j]=false;
                todo[tail++]=j;
            }
        }
    }
    for(int i=0;i<int(unseen.size());++i) if(unseen[i]) {
        std::fprintf(stderr,"Detached pixel in %d intent %d tick %d at %d,%d\n",
                     id,action,tick,i%32-16,i/32-24);
        assert(false);
    }
    return mask;
}

// Sample the same quads at a compact 20-pixel tile and the existing
// 70% pitch. Each animal should remain identifiable by outline alone.
static Mask compact(Q q,foundry::Playback& playback) {
    q.x1=14;
    q.y0=17;
    Frame art{};
    const auto n=drawWild(q,art.data(),kAtlasAnimalBudget,32,32,&playback);
    assert(n);
    Mask mask{};
    for(unsigned i=0;i<n;++i) {
        const auto& r=art[i];
        for(int y=0;y<32;++y)for(int x=0;x<32;++x)
            if(r.x0<=x+.5f && x+.5f<r.x1 && r.y0<=y+.5f && y+.5f<r.y1)
                mask[y*32+x]=true;
    }
    assert(std::any_of(mask.begin()+23*32,mask.begin()+24*32,[](bool foot){return foot;}));
    return mask;
}

// At the native .70 young pitch one world sixteenth moves the body
// 10/7 source pixels. Locate the dark grounded toes in the real quads
// before any silhouette rasterization, including the signed tile seam.
static void plantedHooves() {
    for(int id:{24,26})for(int action:{1,3})for(int dir:{-1,1}) {
        for(int start:{0,4,8,12,16}) {
            std::array<float,2> low{100,100}, high{-100,-100};
            for(int j=0;j<4;++j) {
                const int distance=start+j;
                Q q{16,16,16,0,float(id),float(dir),float(action),0,1,float(distance%16),19,0,1,0,0,3,8};
                Frame a{};
                const auto n=drawWild(q,a.data(),kAtlasAnimalBudget,32,32);
                assert(n>0 && n<=144);
                std::array<float,2> toes{};
                int count=0;
                for(unsigned i=0;i<n;++i) {
                    const auto& r=a[i];
                    if(r.y1!=24.f)continue;
                    assert(count<2 && r.y0==23.f && r.x1-r.x0==2.f);
                    toes[count++]=r.x0+float(dir*distance)*10.f/7.f;
                }
                assert(count==2);
                std::sort(toes.begin(),toes.end());
                for(int foot=0;foot<2;++foot) {
                    low[foot]=std::min(low[foot],toes[foot]);
                    high[foot]=std::max(high[foot],toes[foot]);
                    assert(high[foot]-low[foot]<.58f);
                }
            }
        }
    }
}

// WLF1 publishes displacement every third tick. A grazer can pause with
// an outstanding goal, even as the camera or the animal turns around.
static void grazingPause() {
    for (int id:{24,26}) for(int dir:{-1,1}) {
        foundry::Playback shared,adultOnly;
        Frame young{},adult{},control{};
        auto show=[&](int tick,int x,int face,int camera,int soles,bool arrived=false,bool animate=true) {
            shared.begin();
            adultOnly.begin();
            const auto phase=[](int v){return float((v%16+16)%16);};
            Q q{float(32+camera),24,16,float(tick%240),float(id),float(face),1,float(arrived),
                float(animate),phase(x*face),19,0,1,0,0,3,8};
            const auto n=drawWild(q,young.data(),kAtlasAnimalBudget,64,64,&shared);
            assert(n>0 && n<=144 && !young[0].flags);
            int count=0;
            for(unsigned i=0;i<n;++i)if(young[i].y1==32) {
                assert(young[i].y0==31 && young[i].x1-young[i].x0==2);
                ++count;
            }
            assert(count==soles);
            // The same species and home may also identify an adult with
            // a different step. Neither cursor may disturb the other.
            q.br=0; q.tr=1; q.v1=0; q.tg=phase(tick);
            const auto a=drawWild(q,adult.data(),kAtlasAnimalBudget,64,64,&shared);
            const auto b=drawWild(q,control.data(),kAtlasAnimalBudget,64,64,&adultOnly);
            assert(a && a==b && adult[0].flags==4 && !std::memcmp(adult.data(),control.data(),a*sizeof(Q)));
        };
        const int stop=-27;
        show(216,stop-6*dir,dir,0,2);
        show(219,stop-3*dir,dir,0,2);
        show(222,stop,dir,0,2);
        for(int camera=-8;camera<=8;++camera)show(222,stop,dir,camera,2);
        show(225,stop,dir,1,2);
        show(227,stop,dir,3,2);
        show(228,stop,dir,4,4);
        show(231,stop,-dir,6,4); // facing changes signed phase, not displacement
        show(234,stop,dir,0,4);
        show(237,stop,dir,0,4);
        show(240,stop+3*dir,dir,0,2);
        show(243,stop+6*dir,dir,0,4,true);
        show(246,stop+6*dir,-dir,0,4);
        show(249,stop+3*dir,-dir,0,2);
        show(252,stop,-dir,0,4,false,false);
        show(255,stop-3*dir,-dir,0,2);
        // Two quiet beats straddling the 240-tick animation wrap.
        show(477,stop,dir,0,2);
        show(480,stop,dir,0,2);
        show(483,stop,dir,0,4);
    }
}

int main() {
    plantedHooves();
    grazingPause();
    foundry::Playback playback;
    unsigned peak=0,frames=0;
    Q q{16,16,16,0,26,1,1,0,1,0,19,0,1,0,0,3,8};
    Frame out{};
    const auto live=[&]() {
        playback.begin();
        out.back().flags=0xabbacafeu;
        unsigned n=drawWild(q,out.data(),kAtlasAnimalBudget,32,32,&playback);
        assert(out.back().flags==0xabbacafeu);
        peak=std::max(peak,n);
        return n;
    };
    assert(!drawWild(q,out.data(),kAtlasAnimalBudget-1,32,32,&playback));
    assert(out.front().x0==0);
    for(float invalid:{-1.f,.5f,2.f,std::numeric_limits<float>::quiet_NaN()}) {
        q.br=invalid;
        assert(!live());
    }
    for(int id=4;id<=43;++id) {
        q.u0=float(id);
        q.br=0;
        assert(live() && out[0].flags==4); // identical pitch is still an adult
        q.br=1;
        const bool allowed=std::find(std::begin(species),std::end(species),id)!=std::end(species);
        assert((live()>0)==allowed);
    }
    std::array<Mask,9> shapes{};
    unsigned total=0,closest=1024;
    for(int id:species) {
        q.u0=float(id); q.br=1;
        q.tr=0; q.v0=1; q.v1=0; q.u1=0;
        const auto neutral=compact(q,playback);
        for(unsigned i=0;i<total;++i) {
            unsigned diff=0;
            for(unsigned p=0;p<neutral.size();++p) diff+=neutral[p]!=shapes[i][p];
            closest=std::min(closest,diff);
            assert(diff>=7);
        }
        shapes[total++]=neutral;
        for(int action=0; action<=12; ++action)for(float arrived:{0.f,1.f}) {
            q.v1=arrived;
            q.u1=float(action);
            Frame still{},first{},west{};
            unsigned frozen=0;
            bool changed=false;
            for(int tick=0;tick<240;++tick) {
                q.y1=float(tick);
                q.tg=float(tick%16);
                q.tr=0;
                const unsigned held=live();
                if(!tick) {still=out;frozen=held;}
                assert(frozen==held && !std::memcmp(still.data(),out.data(),held*sizeof(Q)));
                q.tr=1;
                unsigned n=live();
                ++frames;
                assert(n>0 && n<=kAtlasAnimalBudget && !out.front().flags);
                if(!tick) first=out;
                else {
                    // Feeding carries a separate habitat companion, whose
                    // flapping is independent of whether the grazer arrived.
                    const auto body=n-(action==11 ? 1u:0u);
                    changed|=std::memcmp(first.data(),out.data(),sizeof(Q)*body)!=0;
                }
                if(action==11) {
                    assert(out[n-1].flags==4); // preserve Foundry habitat cues
                    --n;
                }
                const unsigned cue=action==8?3u:action==9?15u:action==11 || action==12?2u:0u;
                assert(n>cue);
                silhouette(out,n-cue,id,action,tick);
                q.v0=-1;
                const auto mirrored=drawWild(q,west.data(),kAtlasAnimalBudget,32,32);
                q.v0=1;
                assert(mirrored==n);
                for(unsigned j=0;j<n;++j) {
                    const auto& l=west[j];const auto& r=out[j];
                    assert(std::abs(l.x0+r.x1-32)<.0001f && std::abs(l.x1+r.x0-32)<.0001f);
                    assert(l.y0==r.y0 && l.y1==r.y1 && l.tr==r.tr && l.tg==r.tg && l.tb==r.tb);
                }
            }
            if(!arrived && (action==1 || action==3)) assert(changed);
            if(arrived || action==4 || action==8 || action==9) assert(!changed);
        }
    }
    assert(peak<=144);
    std::printf("Seedkin: %u species, %u native poses, peak %u/%u quads, nearest compact pair %u px apart\n",
                total,frames,peak,kAtlasAnimalBudget,closest);
}
