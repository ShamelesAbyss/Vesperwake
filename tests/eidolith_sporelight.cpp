// SPDX-License-Identifier: Apache-2.0
// C++17. Arguments: unpacked 512² Lanternfen page, optional Sporelight and Lacewing PPMs.
#include "eidolith_grove.hpp"
#include <array>
#include <cassert>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>
#include <vector>

namespace {
using namespace eidolith::lumen;
using namespace eidolith::lumen::sporelight;
struct Q { float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba; unsigned flags; };
static_assert(sizeof(Q)==68 && kTreeBudget==60);
using Frame=std::array<Q,kTreeBudget+1>;
using Page=std::vector<unsigned char>;
constexpr int size=96,foot=88,defaultPitch=18;
Q tree(unsigned host,unsigned key=56620,int species=15,int age=2,int lean=-1,unsigned tick=72) {
    return {size/2,foot,defaultPitch,float(tick),float(age),float(species),3,float(lean),
        float((host<<16)|key),0,0,0,0,0,0,1,9};
}
unsigned expand(const Q& q,Frame& frame,bool combined=false) {
    frame.back().flags=0xabcd;
    auto n=drawTree(q,frame.data(),kTreeBudget,size,size,combined);
    assert(n && n<=kTreeBudget && frame.back().flags==0xabcd);
    return n;
}
void malformed() {
    Frame f{},empty{};
    auto reject=[&](Q q) {assert(!drawTree(q,f.data(),kTreeBudget,size,size));};
    const auto q=tree(1);
    assert(!drawTree<Q>(q,nullptr,kTreeBudget,size,size));
    assert(!drawTree(q,f.data(),kTreeBudget-1,size,size));
    for(unsigned bad:{lit,west,spent,blocked,1|lit|spent,2|lit|blocked,3|spent|west,
                      relay,1|relay,relay|lit,1|relay|west,3|relay|lit|spent,
                      2|relay|lit|blocked,3|relay|lit|128u})
        reject(tree(bad));
    for(unsigned stage:{1,4,5,6,7}) {
        reject(tree(1|lit,56620,15,int(stage)));
        reject(tree(1|lit|relay,56620,15,int(stage)));
    }
    for(float id:{q.tr+.5f,4194304.f,tree(1|relay|lit).tr+.5f,8388608.f,
                  std::numeric_limits<float>::quiet_NaN()}) {
        auto v=q;
        v.tr=id;
        reject(v);
    }
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
}
void sweep() {
    unsigned peak=0,draws=0;
    for(int sp=1;sp<=20;++sp)for(unsigned zone=1;zone<=3;++zone)
    for(int age=1;age<=4;++age)for(unsigned state:{0u,west,lit,lit|west,spent,blocked,lit|relay,lit|west|relay}) {
        if((age==1 || age==4) && state!=spent)continue;
        for(int lean:{-1,1})for(unsigned t=0;t<240;++t) {
            auto q=tree(zone|state,(t*32771u+4889*sp)&65535,sp,age,
                        lean*(age==4?int(t%20+1):1),t);
            q.x1=t%2?9.75f:34.31f;
            q.u1=t%3?3.f:1.f;
            Frame f{},m{};
            const auto n=expand(q,f);
            assert(expand(q,m,true)==n);
            peak=std::max(peak,n);
            draws+=2;
            for(unsigned j=0;j<n;++j) {
                const auto& a=f[j];
                assert(a.x0<a.x1 && a.y0<a.y1 && (a.flags==0 || a.flags==4));
                assert(a.x0>q.x0-9*q.x1 && a.x1<q.x0+9*q.x1 && a.y0>q.y0-9*q.x1 && a.y1<q.y0+4*q.x1);
                assert(a.ta>0 && a.ta<=1 && a.ta==a.ba);
                const auto mapped=foundry::scene(a);
                assert(!std::memcmp(&mapped,&m[j],sizeof(Q)));
                for(float coord:{a.u0,a.u1,a.v0,a.v1})assert(coord>=0.f && coord<=1.f);
            }
            // Expose the same chipped notch during all 20 fall frames.
            if(age!=1) {
                auto other=q;
                other.u1=q.u1==3.f?1.f:3.f;
                assert(expand(other,m)==n);
                int notches=0;
                for(unsigned j=0;j<n;++j)if(std::memcmp(&m[j],&f[j],sizeof(Q))) {
                    ++notches;
                    assert(!m[j].flags && std::abs(std::abs(m[j].x1-f[j].x1)-.25f*q.x1)<.001f);
                }
                assert(notches==1);
            }
        }
    }
    std::printf("SPORELIGHT_PASS %u dual-atlas draws, peak %u/%u\n",draws,peak,kTreeBudget);
}

void lightPass() {
    WingLight<Q> light;
    Frame full{},wall{};
    std::array<Q,WingLight<Q>::limit+1> glow{},expected{};
    glow.back().flags=0xface;
    for(unsigned i=0;i<17;++i) {
        const auto q=tree((i%3+1)|lit|relay|(i%2?west:0),i*119,1+i,2+i%2,1,13*i);
        const auto all=expand(q,full,i%2);
        const auto n=drawTree(q,wall.data(),kTreeBudget,size,size,i%2,&light);
        assert(n+(i<16?14:0)==all && !std::memcmp(full.data(),wall.data(),n*sizeof(Q)));
        if(i<16)std::copy_n(full.data()+n,14,expected.data()+i*14);
    }
    assert(light.count==light.limit && !light.emit(glow.data(),light.limit-1));
    assert(light.count==light.limit && !glow.front().ta);
    assert(light.emit(glow.data(),light.limit)==light.limit);
    assert(!std::memcmp(expected.data(),glow.data(),light.limit*sizeof(Q)));
    assert(!light.count && !light.emit(glow.data(),light.limit) && glow.back().flags==0xface);
    for(const auto h:{lit,lit|west,blocked,spent,relay}) {
        const auto q=tree(1|h);
        drawTree(q,wall.data(),kTreeBudget,size,size,false,&light);
        assert(!light.count);
    }
    // A projected Velvetdeep must keep identical relay geometry and light
    // on both the standalone sheet and the Vulkan scene atlas.
    for(int layer:{0,1})for(unsigned side:{0u,west})for(int phase=0;phase<240;phase++){
        auto q=tree(1|lit|relay|side,phase);
        const auto count=expand(q,full,layer);
        q.tg=1.f;
        const auto cuts=drawTree(q,wall.data(),kTreeBudget,size,size,layer,&light);
        assert(!cuts && count>=14);
        assert(light.emit(glow.data(),light.limit)==14);
        assert(!std::memcmp(full.data()+count-14,glow.data(),14*sizeof(Q)));
        assert(drawTree(q,wall.data(),kTreeBudget,size,size,layer)==14);
        assert(!std::memcmp(wall.data(),glow.data(),14*sizeof(Q)));
        auto quiet=tree(1|lit|side,phase);
        quiet.tg=1.f;
        assert(!drawTree(quiet,wall.data(),kTreeBudget,size,size,layer,&light) && !light.count);
    }
    std::puts("VELVETDEEP_FLIGHT_PASS 960 full and deferred relay frames");
    std::puts("WING_LIGHT_PASS 16 linked crowns, 224 cuts, overflow fallback, one discharge");
}
void flight() {
    unsigned pairs=0;
    for(unsigned zone=1;zone<=3;++zone)for(int age:{2,3})for(float pitch:{9.75f,34.31f}) {
        float lastX=0,lastZ=0,low=3,high=0,open=0;
        Frame still{};
        for(unsigned t=0;t<=240;++t) {
            auto q=tree(zone|lit|relay,65535,8,age,1,t%240);
            q.x1=pitch;
            Frame east{},westward{},donor{};
            const auto n=expand(q,east);
            assert(n==60);
            // The live crowns, axe mark and permanent timber match the
            // directly lit, unlinked host. Only the shelf changes.
            auto other=q;
            other.tr-=float(relay<<16);
            assert(expand(other,donor)==n);
            assert(!std::memcmp(east.data(),donor.data(),(n-19)*sizeof(Q)));
            // Both roots are just outside the camera. Their moth can
            // still cross the visible edge, on the same point in its arc.
            q.x0=-pitch*.5f;
            assert(expand(q,donor)==n);
            q.x0=size+pitch*.5f;
            q.tr+=float(west<<16);
            assert(expand(q,westward)==n);
            for(unsigned i=n-14;i<n;++i) {
                const auto& p=donor[i];
                const auto& w=westward[i];
                assert(p.x0>-.5f*pitch && p.x1<2.5f*pitch);
                assert(p.y0>=foot-1.94f*pitch && p.y1<=foot-1.10f*pitch);
                assert(std::abs(size-p.x0-w.x1)<.001f && std::abs(size-p.x1-w.x0)<.001f);
                assert(p.y0==w.y0 && p.y1==w.y1 && p.ta==w.ta);
                if(p.flags && i!=n-12) {
                    assert(p.ta<1.f && p.u0==w.u1 && p.u1==w.u0);
                }
            }
            const auto& body=east[n-3];
            const float x=((body.x0+body.x1)*.5f-size/2)/pitch;
            const float z=(foot-(body.y0+body.y1)*.5f)/pitch;
            const float span=(east[n-9].x1-east[n-9].x0)/pitch;
            low=std::min(x,low);
            high=std::max(x,high);
            if(!t) {
                still=east;
                assert(std::abs(x-1.5f)<.001f && span>.45f);
                open=span;
            } else {
                assert(std::abs(x-lastX)<.025f && std::abs(z-lastZ)<.012f);
                if(t==8)assert(span<.5f*open);
                if(t==240)assert(!std::memcmp(still.data(),east.data(),n*sizeof(Q)));
            }
            lastX=x;
            lastZ=z;
            ++pairs;
        }
        assert(low<.7f && high>2.3f);
    }
    std::printf("LACEWING_PASS %u mirrored pairs, corridor, stroke and still pose\n",pairs);
}

// Flood the opaque texels on the real Lanternfen page. Room for sparse
// spores and fine rootlets, but never a second trunk or floating shelf.
void rooted(const Page& page) {
    constexpr int w=224;
    std::array<unsigned char,w*w> ink{};
    std::vector<int> fill;
    fill.reserve(4096);
    unsigned poses=0;
    for(unsigned zone=1;zone<=3;++zone)for(int age=1;age<=4;++age)
    for(int sp=1;sp<=20;++sp)for(int i=0;i<(age==4?40:age==1?12:24);++i) {
        const unsigned state=(age==1 || age==4)?spent:i>=12?(lit|relay|(i%2?west:0u)):
            (i%3==0?lit:i%3==1?lit|west:0u);
        const unsigned key=(i*21289+48563*sp)&65535;
        auto q=tree(zone|state,key,sp,age,age==4?(i<20?1:-1)*(i%20+1):i%2?1:-1,(i*29)%240);
        q.x0=112.f+.125f*(key&7);
        q.y0=156.f+.125f*((key>>4)&7);
        q.x1=i%2?11.2f:13.65f;
        Frame frame{};
        // The visitor is intentionally detached. Flood the tree right
        // through the attached shelf in both linked directions.
        const auto n=expand(q,frame)-((state&relay)?14u:0u);
        ink.fill(0);
        for(unsigned j=0;j<n;++j) {
            const auto& a=frame[j];
            if(a.ta<.85f)continue;
            for(int y=int(std::ceil(a.y0-.5f));y<int(std::ceil(a.y1-.5f));++y)
            for(int x=int(std::ceil(a.x0-.5f));x<int(std::ceil(a.x1-.5f));++x) {
                assert(x>0 && y>0 && x<w-1 && y<w-1);
                if(a.flags==4) {
                    const float u=(x+.5f-a.x0)/(a.x1-a.x0),v=(y+.5f-a.y0)/(a.y1-a.y0);
                    const int s=int((a.u0+u*(a.u1-a.u0))*512),t=int((a.v0+v*(a.v1-a.v0))*512);
                    if(page[4*(s+t*512)+3]<128)continue;
                }
                ink[x+y*w]=1;
            }
        }
        auto remove=[&](int index) {
            fill.clear();fill.push_back(index);
            ink[index]=0;
            for(std::size_t j=0;j<fill.size();++j)
            for(int dy=-1;dy<=1;++dy)for(int dx=-1;dx<=1;++dx) {
                const int k=fill[j]+dy*w+dx;
                if(ink[k]) {fill.push_back(k);ink[k]=0;}
            }
        };
        const int seed=(int(q.y0)-1)*w+int(q.x0);
        assert(ink[seed]);
        remove(seed);
        for(int j=0;j<w*w;++j)if(ink[j]) {
            remove(j);
            const auto limit=std::size_t(.1f*q.x1*q.x1);
            if(fill.size()>limit)
                std::fprintf(stderr,"detached %zu zone %u age %d species %d i %d at %d,%d\n",fill.size(),zone,age,sp,i,j%w,j/w);
            assert(fill.size()<=limit);
        }
        ++poses;
    }
    std::printf("SPORELIGHT_ROOT_PASS %u fractional poses\n",poses);
}

template<int w,int h> using Pixels=std::array<unsigned,w*h>;
template<int w,int h>
void backdrop(Pixels<w,h>& img,int floor) {
    for(int j=0;j<h;++j)for(int i=0;i<w;++i) {
        const unsigned pad=std::max(0,66-std::abs(i-w/2)-std::abs(j-h/2));
        img[j*w+i]=j==floor?0x57496b:j>floor?0x282038:0x0e0c20+
            (pad/6<<16)+(pad/5<<8)+pad/2;
    }
}
template<int w,int h>
void composite(Pixels<w,h>& img,const Page& page,const Q& q) {
    Frame f{};
    auto n=expand(q,f);
    for(unsigned j=0;j<n;++j) {
        const auto& p=f[j];
        for(int y=int(std::ceil(p.y0-.5f));y<int(std::ceil(p.y1-.5f));++y)
        for(int x=int(std::ceil(p.x0-.5f));x<int(std::ceil(p.x1-.5f));++x) {
            if(x<0 || y<0 || x>=w || y>=h)continue;
            const float u=(x+.5f-p.x0)/(p.x1-p.x0),v=(y+.5f-p.y0)/(p.y1-p.y0);
            const int s=int((p.u0+u*(p.u1-p.u0))*512),t=int((p.v0+v*(p.v1-p.v0))*512);
            assert(s>=0 && t>=0 && s<512 && t<512);
            const unsigned char* texel=page.data()+4*(s+512*t);
            const float alpha=p.ta*(p.flags?texel[3]/255.f:1.f);
            const unsigned back=img[y*w+x];
            unsigned rgb=0;
            for(int c=0;c<3;++c) {
                const float shade=c==0?p.tr:c==1?p.tg:p.tb;
                const unsigned shift=unsigned(16-8*c);
                const float out=shade*(p.flags?texel[c]:255)*alpha+((back>>shift)&255)*(1-alpha);
                rgb|=unsigned(out+.5f)<<shift;
            }
            img[y*w+x]=rgb;
        }
    }
}
using Image=Pixels<size,size>;
Image raster(const Page& page,const Q& q) {
    Image img{};
    backdrop<size,size>(img,foot);
    composite<size,size>(img,page,q);
    return img;
}
void gallery(const Page& page,const char* path) {
    // Tiny 142 viewport IDs from the ledges at (-19,44), (-22,44),
    // (-132,66) and (-155,72). Dormant, lit and spent from left to right.
    constexpr int scale=4;
    constexpr unsigned keys[]={56620,16088,18520,12843};
    constexpr unsigned zones[]={1,1,2,3};
    std::ofstream file;
    if(path) {
        file.open(path,std::ios::binary);
        file<<"P6\n"<<size*scale*3<<' '<<size*scale*4<<"\n255\n";
    }
    for(int row=0;row<4;++row) {
        const unsigned zone=zones[row];
        std::array<Image,3> cells;
        for(int i=0;i<3;++i) {
            const unsigned state=i==0?0:i==1?lit:spent;
            auto q=tree(zone|state,keys[row],row<2?15:18,2,row==3?1:-1);
            if(row>=2)q.u1=4;
            if(i==2)--q.u1;
            cells[i]=raster(page,q);
            if(i)assert(cells[i]!=cells[i-1]);
        }
        if(path)for(int y=0;y<size;++y)for(int dy=0;dy<scale;++dy)
            for(const auto& img:cells)for(int x=0;x<size;++x)
                for(int k=0;k<scale;++k)for(int shift:{16,8,0})
                    file.put(char((img[y*size+x]>>shift)&255));
    }
    if(path)assert(file.good());
}

// Host render of the Tiny 142 Bellcaps at (-22,44) and (-19,44), then
// equivalent Sand and Crystal fixtures. Full lane, approach and return.
void laceGallery(const Page& page,const char* path) {
    constexpr int w=172,h=108,scale=3;
    std::ofstream file;
    if(path) {
        file.open(path,std::ios::binary);
        file<<"P6\n"<<w*scale*3<<' '<<h*scale*3<<"\n255\n";
    }
    std::array<Pixels<w,h>,3> cells{};
    for(unsigned zone=1;zone<=3;++zone) {
        const bool mirror=zone==2;
        for(int i=0;i<3;++i) {
            const unsigned tick=i==0?0:i==1?54:160;
            const float u=i==0?20.f:63.f;
            const int floor=i==0?99:149;
            auto& cell=cells[i];
            backdrop<w,h>(cell,floor);
            for(int side:{-1,1}) {
                const unsigned host=zone|lit|(mirror?west:0u)|((side<0)!=mirror?relay:0u);
                auto q=tree(host,side<0?16088:56620,zone==1?15:18,2,-1,tick);
                q.x0=w*.5f+side*1.5f*u;
                q.y0=float(floor);
                q.x1=u;
                composite<w,h>(cell,page,q);
            }
        }
        assert(cells[1]!=cells[2]);
        if(path)for(int y=0;y<h;++y)for(int dy=0;dy<scale;++dy)
            for(const auto& img:cells)for(int x=0;x<w;++x)
                for(int k=0;k<scale;++k)for(int shift:{16,8,0})
                    file.put(char((img[y*w+x]>>shift)&255));
    }
    if(path)assert(file.good());
}
} // namespace

int main(int argc,char** argv) {
    assert(argc>=2);
    Page page(512*512*4);
    std::ifstream file(argv[1],std::ios::binary);
    file.read(reinterpret_cast<char*>(page.data()),page.size());
    assert(file && file.peek()==std::char_traits<char>::eof());
    malformed();
    sweep();
    lightPass();
    flight();
    rooted(page);
    gallery(page,argc>2?argv[2]:nullptr);
    laceGallery(page,argc>3?argv[3]:nullptr);
}
