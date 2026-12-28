// SPDX-License-Identifier: Apache-2.0
// C++17. First argument is the unpacked 512² Lanternfen page, second an optional PPM.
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
constexpr int size=96,foot=88,pitch=18;
Q tree(unsigned host,unsigned key=56620,int species=15,int age=2,int lean=-1,unsigned tick=72) {
    return {size/2,foot,pitch,float(tick),float(age),float(species),3,float(lean),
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
    for(unsigned bad:{lit,west,spent,blocked,1|lit|spent,2|lit|blocked,3|spent|west,65u})
        reject(tree(bad));
    for(unsigned stage:{1,4,5,6,7})reject(tree(1|lit,56620,15,int(stage)));
    for(float id:{q.tr+.5f,4194304.f,std::numeric_limits<float>::quiet_NaN()}) {
        auto v=q;
        v.tr=id;
        reject(v);
    }
    assert(!std::memcmp(f.data(),empty.data(),sizeof(f)));
}
void sweep() {
    unsigned peak=0,draws=0;
    for(int sp=1;sp<=20;++sp)for(unsigned zone=1;zone<=3;++zone)
    for(int age=1;age<=4;++age)for(unsigned state:{0u,west,lit,lit|west,spent,blocked}) {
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

// Flood the opaque texels on the real Lanternfen page. Room for sparse
// spores and fine rootlets, but never a second trunk or floating shelf.
void rooted(const Page& page) {
    constexpr int w=224;
    std::array<unsigned char,w*w> ink{};
    std::vector<int> fill;
    fill.reserve(4096);
    unsigned poses=0;
    for(unsigned zone=1;zone<=3;++zone)for(int age=1;age<=4;++age)
    for(int sp=1;sp<=20;++sp)for(int i=0;i<(age==4?40:12);++i) {
        const unsigned state=(age==1 || age==4)?spent:(i%3==0?lit:i%3==1?lit|west:0u);
        const unsigned key=(i*21289+48563*sp)&65535;
        auto q=tree(zone|state,key,sp,age,age==4?(i<20?1:-1)*(i%20+1):i%2?1:-1,(i*29)%240);
        q.x0=112.f+.125f*(key&7);
        q.y0=156.f+.125f*((key>>4)&7);
        q.x1=i%2?11.2f:13.65f;
        Frame frame{};
        const auto n=expand(q,frame);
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

using Image=std::array<unsigned,size*size>;
Image raster(const Page& page,const Q& q) {
    Frame f{};
    auto n=expand(q,f);
    Image img{};
    for(int j=0;j<size;++j)for(int i=0;i<size;++i) {
        const unsigned pad=std::max(0,66-std::abs(i-size/2)-std::abs(j-size/2));
        img[j*size+i]=j==foot?0x57496b:j>foot?0x282038:0x0e0c20+
            (pad/6<<16)+(pad/5<<8)+pad/2;
    }
    for(unsigned j=0;j<n;++j) {
        const auto& p=f[j];
        for(int y=int(std::ceil(p.y0-.5f));y<int(std::ceil(p.y1-.5f));++y)
        for(int x=int(std::ceil(p.x0-.5f));x<int(std::ceil(p.x1-.5f));++x) {
            if(x<0 || y<0 || x>=size || y>=size)continue;
            const float u=(x+.5f-p.x0)/(p.x1-p.x0),v=(y+.5f-p.y0)/(p.y1-p.y0);
            const int s=int((p.u0+u*(p.u1-p.u0))*512),t=int((p.v0+v*(p.v1-p.v0))*512);
            assert(s>=0 && t>=0 && s<512 && t<512);
            const unsigned char* texel=page.data()+4*(s+512*t);
            const float alpha=p.ta*(p.flags?texel[3]/255.f:1.f);
            const unsigned back=img[y*size+x];
            unsigned rgb=0;
            for(int c=0;c<3;++c) {
                const float shade=c==0?p.tr:c==1?p.tg:p.tb;
                const unsigned shift=unsigned(16-8*c);
                const float out=shade*(p.flags?texel[c]:255)*alpha+((back>>shift)&255)*(1-alpha);
                rgb|=unsigned(out+.5f)<<shift;
            }
            img[y*size+x]=rgb;
        }
    }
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
} // namespace

int main(int argc,char** argv) {
    assert(argc>=2);
    Page page(512*512*4);
    std::ifstream file(argv[1],std::ios::binary);
    file.read(reinterpret_cast<char*>(page.data()),page.size());
    assert(file && file.peek()==std::char_traits<char>::eof());
    malformed();
    sweep();
    rooted(page);
    gallery(page,argc>2?argv[2]:nullptr);
}
