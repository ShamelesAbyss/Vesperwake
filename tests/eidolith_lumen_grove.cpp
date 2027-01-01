// SPDX-License-Identifier: Apache-2.0
#include "eidolith_grove.hpp"
#include "eidolith_hearth.hpp"
#include <array>
#include <bitset>
#include <cassert>
#include <cstdio>
#include <limits>
#include <fstream>
#include <vector>
struct Instance {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
template<int w,int h>
static auto treeInk(Instance tree,const std::vector<unsigned char>& page){
    using namespace eidolith::lumen;
    std::array<Instance,kTreeBudget> batch{};
    const auto n=drawTree(tree,batch.data(),kTreeBudget,float(w),float(h));
    std::bitset<w*h> bits;
    for(unsigned j=0;j<n;++j){
        const auto& p=batch[j];
        for(int y=int(std::ceil(p.y0-.5f));y<int(std::ceil(p.y1-.5f));++y){
            for(int x=int(std::ceil(p.x0-.5f));x<int(std::ceil(p.x1-.5f));++x){
                assert(x>=0 && y>=0 && x<w && y<h);
                if(p.flags==4 && !page.empty()){
                    const float a=(x+.5f-p.x0)/(p.x1-p.x0), b=(y+.5f-p.y0)/(p.y1-p.y0);
                    const int u=int((p.u0+(p.u1-p.u0)*a)*512);
                    const int v=int((p.v0+(p.v1-p.v0)*b)*512);
                    assert(u>=0 && u<512 && v>=0 && v<512);
                    if(page[4*(v*512+u)+3]<128)continue;
                }
                bits.set(y*w+x);
            }
        }
    }
    const int root=(int(tree.y0)-1)*w+int(tree.x0);
    assert(bits.test(root));
    return bits;
}

// Flood from the actual root after nearest-neighbor alpha sampling.
// Small flecks on the snowy and fan-shaped tips are intentional, but
// a whole disconnected section of branch or foliage is not.
static void rooted(const std::vector<unsigned char>& page,bool wet=false){
    static constexpr int w=1104,h=704;
    std::vector<int> stack;
    stack.reserve(16*1024);
    unsigned poses=0;
    auto check=[&](int sp,int age,unsigned key,int lean,int tick,float pitch,bool tight=false){
        const Instance q{w*.5f+(key&7)*.125f,h-152.f+((key>>5)&7)*.125f,pitch,float(tick),
            float(age),float(sp),3,float(lean),float(key),0,0,0,0,wet?1.f:0.f,0,1,9};
        auto ink=treeInk<w,h>(q,page);
        const auto clear=[&](int p){
            stack.clear();
            stack.push_back(p);
            ink.reset(p);
            for(std::size_t i=0;i<stack.size();++i){
                const int at=stack[i];
                assert(at%w>0 && at%w<w-1 && at>=w && at<(h-1)*w);
                for(int y=-1;y<=1;++y)for(int x=-1;x<=1;++x){
                    const int next=at+y*w+x;
                    if(ink.test(next)){
                        ink.reset(next);
                        stack.push_back(next);
                    }
                }
            }
        };
        clear((int(q.y0)-1)*w+int(q.x0));
        if(tight)assert(ink.none());
        const auto limit=std::size_t(.1f*pitch*pitch);
        if(ink.count()>limit) for(int i=0;i<w*h;++i) if(ink.test(i)){
            clear(i);
            assert(stack.size()<=limit);
        }
        ++poses;
    };
    constexpr float pitches[]={9.75f,11.2f,13.65f,16.1f,18.55f,26.92f,34.31f};
    for(int sp=1;sp<=20;++sp)for(int age=1;age<=4;++age){
        unsigned state=54821371u;
        for(int i=0;i<(age==4?40:8);++i) {
            state=state*1664525u+1013904223u;
            const int sign=i<20 ? 1 : -1;
            check(sp,age,state>>16,age==4 ? sign*(1+i%20) : (i%2?1:-1),
                  i*47%240,pitches[(sp+i+age)%7]);
        }
    }
    check(16,1,28378,-1,236,11.2f); // thin sapling
    check(8,4,47318,-10,103,13.65f); // transparent willow tip
    check(11,4,61260,-14,171,13.65f); // larch
    check(15,4,39799,20,33,18.55f); // horizontal bellcap
    // No loose flecks on the three fruiting crowns. Include both leans,
    // fractional origins and the original 32px wet poplar and cistern cases
    // where thin detached strokes survived the rectangle overlap checks.
    const unsigned before=poses;
    unsigned key=54821371u;
    for(int sp:{2,12,10})for(int lean:{-1,1}){
        key=key*1664525u+1013904223u;
        for(int age:{2,3})for(float pitch:{9.75f,11.2f,13.65f,18.55f,32.f})
        for(int tick:{0,60,120,180})check(sp,age,key>>16,lean,tick,pitch,true);
    }
    std::printf("PETIOLE_ROOT_PASS %u %s %s poses without loose pixels\n",
                poses-before,wet?"wet":"dry",page.empty()?"bounds":"alpha");
    if(wet) {
        std::printf("EDEN_RAIN_ROOT_PASS %u fractional %s poses\n",poses,page.empty()?"bounds":"alpha");
        return;
    }
    std::printf("GRV1_ROOT_PASS %u fractional %s poses\n",poses,page.empty()?"bounds":"alpha");
}

// The normal run measures geometric overlap. To measure real alpha,
// decompress app/src/main/assets/prisma/lanternfen.rgba.gz and pass that
// raw 512x512 RGBA file as the first argument to this executable.
static void crowns(const char* path){
    std::vector<unsigned char> page;
    if(path) {
        page.resize(512*512*4);
        std::ifstream file(path,std::ios::binary);
        file.read(reinterpret_cast<char*>(page.data()),page.size());
        assert(file && file.peek()==std::char_traits<char>::eof());
    }
    static constexpr int pitch=18,w=16*pitch;
    rooted(page);
    rooted(page,true);
    for(int sp:{9,13,8}){
        unsigned key=54821371u;
        auto next=[&](){key=key*1664525u+1013904223u;return key>>16;};
        double coverage=0;
        for(int i=0;i<96;i++){
            const auto f=next(),m=next();
            Instance a{w/2-2*pitch,w-pitch,pitch,float((i*7)%240),2,float(sp),3,
                       (f&1u)?1.f:-1.f,float(f),0,0,0,0,0,0,1,9};
            Instance b=a;
            b.x0+=4*pitch;b.tr=float(m);b.v1=(m&1u)?1.f:-1.f;
            auto near=treeInk<w,w>(a,page),far=treeInk<w,w>(b,page);
            // Keep substantial cover while breaking up continuous bands.
            assert(near.count()>pitch*pitch*5);
            coverage+=double((near&far).count())/std::min(near.count(),far.count());
        }
        const double mean=100*coverage/96.;
        std::printf("GRV1 species %d mean %s overlap %.2f%% for 96 pairs\n",
                    sp,path?"opaque":"bounds",mean);
        assert(mean<(path ? 8.0 : 16.0));
    }
}

// Hold GRV1 fixed and translate only the view. Check all emitted leaves,
// including the 239 -> 0 tick seam and the two wet and dry crown shapes.
static void eden() {
    using namespace eidolith::lumen;
    using Batch=std::array<Instance,kTreeBudget+1>;
    unsigned poses=0;
    for(int species=1;species<=20;species++)for(int age=1;age<=3;age++)
    for(unsigned seed: {0u,2899u,39091u,65535u}) {
        const Instance tree{350,480,24,0,float(age),float(species),3,
                            seed%2?-1.f:1.f,float(seed),0,0,0,0,0,0,1,9};
        auto expand=[](Instance t,Batch& b) {
            b.back().flags=919;
            const auto n=drawTree(t,b.data(),kTreeBudget,900,700);
            assert(n>0 && n<=kTreeBudget && b.back().flags==919);
            return n;
        };
        Batch first{},pan{},wet{},end{};
        auto t=tree;
        const auto n=expand(t,first);
        t.x0+=64;
        t.y0-=48;
        assert(expand(t,pan)==n);
        t=tree;
        t.bg=1.f;
        assert(expand(t,wet)==n);
        t=tree;
        t.y1=239;
        assert(expand(t,end)==n);
        bool coloured=false,lowered=false;
        for(unsigned i=0;i<n;i++) {
            const auto &a=first[i],&b=pan[i],&w=wet[i],&e=end[i];
            assert(a.flags==b.flags && a.flags==w.flags && a.flags==e.flags);
            assert(a.tr==b.tr && a.tg==b.tg && a.tb==b.tb && a.u0==b.u0 && a.u1==b.u1);
            assert(std::abs(b.x0-a.x0-64)<.001f && std::abs(b.x1-a.x1-64)<.001f);
            assert(std::abs(b.y0-a.y0+48)<.001f && std::abs(b.y1-a.y1+48)<.001f);
            assert(std::abs(e.x0-a.x0)<.6f && std::abs(e.y0-a.y0)<.6f);
            if(i<4)assert(w.x0==a.x0 && w.y0==a.y0 && w.x1==a.x1 && w.y1==a.y1);
            if(a.flags==4 && a.v0==282.f/512) {
                coloured|=a.tr!=w.tr || a.tg!=w.tg || a.tb!=w.tb;
                lowered|=w.y0>a.y0;
            }
        }
        assert(coloured && lowered);
        ++poses;
    }
    std::printf("EDEN_CANOPY_PASS %u rooted compositions, pan, rain and wind wrap\n",poses);
}

// Only Rust decides when the last log is taken. Check the matching
// stump before and after collection, with both falls and both skies.
static void coppice(){
    using namespace eidolith::lumen;
    using Batch=std::array<Instance,kTreeBudget+1>;
    unsigned peak=0, samples=0;
    for(int i=1;i<=20;i++)for(int key:{0,1,42,1776,32768,65535}){
        Instance q{200,300,48,0,6,float(i),0,1,float(key),0,0,0,0,0,0,1,9};
        auto paint=[&](Batch& dst){
            dst.back().flags=937;
            auto n=drawTree(q,dst.data(),kTreeBudget,640,480,true);
            assert(n && n<=kTreeBudget && dst.back().flags==937);
            peak=std::max(n,peak);
            ++samples;
            return n;
        };
        Batch cut{},east{},west{},pan{},steps{};
        auto stump=paint(cut);
        q.u0=5;
        auto pile=paint(east);
        q.v1=-1;
        assert(paint(west)==pile && pile>stump);
        q.x0+=63;
        q.y0-=25;
        q.bg=1;
        q.y1=239;
        assert(paint(pan)==pile);
        unsigned knots=0;
        bool wetter=false;
        auto close=[](float a,float b){return std::abs(a-b)<.001f;};
        for(unsigned j=0;j<pile;j++){
            auto &r=east[j],&l=west[j],&p=pan[j];
            assert(close(p.x0-l.x0,63) && close(p.x1-l.x1,63));
            assert(close(p.y0-l.y0,-25) && close(p.y1-l.y1,-25));
            assert(close(r.y0,l.y0) && close(r.y1,l.y1));
            if(j<stump){
                auto &s=cut[j];
                assert(r.x0==s.x0 && r.x1==s.x1 && r.y0==s.y0 && r.y1==s.y1);
                assert(r.tr==s.tr && r.tg==s.tg && r.tb==s.tb && r.flags==s.flags);
                continue;
            }
            assert(close(l.x0+r.x1,400) && close(l.x1+r.x0,400));
            assert(r.x0>=200 && r.x1<=200+2*48 && r.y1<=300);
            if(r.flags){
                assert(r.flags==4 && l.u1==r.u0 && l.u0==r.u1);
                ++knots;
            }
            wetter|=l.tr!=p.tr || l.tg!=p.tg || l.tb!=p.tb;
        }
        assert(knots==3 && wetter);
        q.u0=7;
        auto n=paint(steps);
        bool tread=false;
        for(unsigned j=0;j<n;j++){
            auto& a=steps[j];
            assert(a.x0>=q.x0-24 && a.x1<=q.x0+24 && a.y0>=q.y0-48 && a.y1<=q.y0+.001f);
            tread|=close(a.y1,q.y0) && close(a.x1-a.x0,48);
        }
        assert(tread);
    }
    std::printf("COPPICE_PASS %u poses, peak %u/%u, pickup, mirror, pan, rain, step contact\n",
                samples,peak,kTreeBudget);
}

// Follow the same four leaf joints through a complete wind loop. Check
// contact against the opaque core, including the wet, fully extended tip.
static void pendants(){
    using namespace eidolith::lumen;
    using Batch=std::array<Instance,kTreeBudget+1>;
    unsigned poses=0;
    for(float pitch:{9.75f,11.2f,24.f})
    for(int sp:{2,10,12})for(int age:{2,3})for(unsigned key:{0u,127u,2899u,65535u}){
        Batch dry{},wet{};
        auto attached=[](const Instance& a,const Instance& b){
            return a.x1>b.x0 && b.x1>a.x0 && a.y1>b.y0 && b.y1>a.y0;
        };
        float lo[4]={99,99,99,99},hi[4]={};
        for(int tick=0;tick<240;tick++){
            Instance tree{350,480,pitch,float(tick),float(age),float(sp),3,
                          key%2?-1.f:1.f,float(key),0,0,0,0,0,0,1,9};
            for(Batch* b:{&dry,&wet}){
                tree.bg=b==&wet ? 1.f:0.f;
                b->back().flags=951;
                const unsigned n=drawTree(tree,b->data(),kTreeBudget,900,700,true);
                assert(n==57 && b->back().flags==951);
                for(unsigned j=0;j<4;j++){
                    const auto* stem=b->data()+36+6*j;
                    const auto& core=*(stem-2);
                    assert(core.flags==0 && (stem-1)->flags==4 && stem->flags==4);
                    assert(attached(core,stem[0]) && attached(stem[0],stem[1]) &&
                           attached(stem[1],stem[2]));
                    // The tip must cover a pixel centre on both axes.
                    const auto& tip=stem[2];
                    assert(std::ceil(tip.x0-.5f)<std::ceil(tip.x1-.5f));
                    assert(std::ceil(tip.y0-.5f)<std::ceil(tip.y1-.5f));
                    const float h=stem[2].y1-stem->y0;
                    if(b==&wet){
                        assert(h>=dry[38+6*j].y1-dry[36+6*j].y0-.001f);
                        assert(stem[2].tb>stem[2].tr && stem[2].tb>dry[38+6*j].tb);
                        lo[j]=std::min(lo[j],h);
                        hi[j]=std::max(hi[j],h);
                    }
                }
                ++poses;
            }
        }
        for(int j=0;j<4;j++)assert(hi[j]-lo[j]>pitch/6.f);
    }
    std::printf("PETIOLE_PASS %u wet and dry poses, four attached sprays, 57/60 instances\n",poses);
}
int main(int argc,char** argv){
    pendants();
    coppice();
    eden();
    crowns(argc>1 ? argv[1] : nullptr);
    using eidolith::lumen::drawTree;
    using namespace eidolith::lumen;
    std::array<Instance,kHearthBudget+1> house{};
    for(int style=19;style<=22;style++)for(int tick=0;tick<240;tick++){
        Instance q{270,400,26,float(tick),float(style),float(tick),0,0,0,0,0,0,0,0,0,1,10};
        house.back().flags=999;
        assert(!drawHearth(q,house.data(),kHearthBudget-1,540,1200));
        const auto count=drawHearth(q,house.data(),kHearthBudget,540,1200);
        assert(count>50 && count<=kHearthBudget && house.back().flags==999);
        for(unsigned j=0;j<count;++j){
            const auto& p=house[j];
            assert(p.x0<p.x1 && p.y0<p.y1 && !p.flags && p.ta>=0 && p.ta<=1);
        }
        q.flags=9; assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        q.flags=10; q.u0+=.5f; assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        q.u0=22; q.x0=std::numeric_limits<float>::infinity();
        assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
    }
    for(int mask=0;mask<1024;mask++)for(int tick:{0,35,129,239}){
        Instance q{270,400,26,float(tick),22,255,float(mask),0,0,0,0,0,0,0,0,1,10};
        house.back().flags=999;
        const auto n=drawHearth(q,house.data(),kHearthBudget,540,1200);
        assert(n==70+(mask?8+std::bitset<10>(mask).count():0));
        assert(n<=kHearthBudget && house.back().flags==999);
        for(unsigned i=0;i<n;++i){
            const auto& p=house[i];
            assert(p.x0<p.x1 && p.y0<p.y1 && !p.flags && p.ta>=0 && p.ta<=1);
        }
        q.u0=21;
        if(mask)assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        q.u0=22;
        for(float bad:{-1.f,.5f,1024.f}){
            q.u1=bad;
            assert(!drawHearth(q,house.data(),kHearthBudget,540,1200));
        }
    }
    puts("960 cabin frames and 4096 victory-mask poses, guards and bounds");
    unsigned peak=0;
    std::array<Instance,kTreeBudget+1> out{};
    // Ignore palette and texture identity. Even with one shared age, lean,
    // tick and root key every family must occupy a distinct coarse outline.
    std::array<std::bitset<96*96>,20> masks{};
    for(int species=0;species<20;++species){
        Instance tree{48,90,7,0,2,float(species+1),3,1,4321,0,0,0,0,0,0,1,9};
        const unsigned count=drawTree(tree,out.data(),kTreeBudget,96,96);
        int knots=0;
        for(unsigned j=0;j<count;++j){
            const auto& q=out[j];
            if(q.flags==4 && q.v0==320.f/512.f && q.v1==342.f/512.f)++knots;
            for(int y=0;y<96;++y)for(int x=0;x<96;++x)
                if(q.x0<=x&&x<q.x1&&q.y0<=y&&y<q.y1)masks[species].set(y*96+x);
        }
        assert(knots==2);
        for(int prev=0;prev<species;++prev)
            assert((masks[species]^masks[prev]).count()>24);
        tree.v0+=.5f;
        assert(!drawTree(tree,out.data(),kTreeBudget,96,96));
    }
    puts("20 distinct tree geometry masks at fixed age and variation");
    for(int i=1;i<=20;i++)for(int stage=1;stage<=7;stage++)
    for(int dir:{-1,1})for(int frame=1;frame<=20;frame++){
        Instance a{540,460,26,float(frame*11),float(stage),float(i),2,float(frame*dir),32717,0,0,0,0,0,0,1,9};
        out[kTreeBudget].flags=999;
        assert(!drawTree(a,out.data(),kTreeBudget-1,1040,850));
        auto n=drawTree(a,out.data(),kTreeBudget,1040,850);
        assert(n>0&&n<=kTreeBudget&&out[kTreeBudget].flags==999);
        peak=std::max(n,peak);
        std::array<Instance,kTreeBudget+1> atlas{};
        atlas.back().flags=999;
        assert(drawTree(a,atlas.data(),kTreeBudget,1040,850,true)==n);
        assert(atlas.back().flags==999);
        for(unsigned j=0;j<n;j++){
            auto q=out[j];
            const auto& mapped=atlas[j];
            assert(mapped.flags==q.flags && mapped.x0==q.x0 && mapped.y0==q.y0 &&
                   mapped.x1==q.x1 && mapped.y1==q.y1 && mapped.ta==q.ta && mapped.ba==q.ba);
            // Keep both ends and the handedness of every cut, including
            // mirrored branches. No UV may escape into the actor cells.
            auto pixel=[](float old,float value,unsigned size){
                assert(std::abs(old*512.f-value*size)<0.001f);
                assert(value>=0.f && value*size<512.f);
            };
            pixel(q.u0,mapped.u0,foundry::width);
            pixel(q.v0,mapped.v0,foundry::height);
            pixel(q.u1,mapped.u1,foundry::width);
            pixel(q.v1,mapped.v1,foundry::height);
            assert(q.x0<=q.x1 && q.y0<=q.y1);
            assert(q.flags==0||q.flags==4);
            assert(q.ta==1.f && q.ba==1.f);
            if(q.flags==4)assert(q.u0>=0&&q.u0<=1&&q.u1<=1&&q.u1>=0&&q.v0>=0&&q.v1<=1);
        }
        a.ba=2;
        assert(!drawTree(a,out.data(),kTreeBudget,1040,850));
        a.ba=1;a.u0=std::numeric_limits<float>::quiet_NaN();
        assert(!drawTree(a,out.data(),kTreeBudget,1040,850));
    }
    printf("RRT1 legacy + combined UV parity, 5600 poses peak %u / 60 per tree\n",peak);
}
