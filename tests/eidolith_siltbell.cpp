// SPDX-License-Identifier: Apache-2.0
// C++17 -Iapp/src/main/cpp. Pass an optional PPM path for the host plate.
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
using eidolith::lumen::drawWild;
using eidolith::lumen::siltbell::draw;
using eidolith::lumen::siltbell::kBudget;
using eidolith::lumen::siltbell::kGlow;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68 && kBudget==144 && kGlow==16 && kBudget<=eidolith::lumen::kReedBudget);
constexpr int W=96,H=110,floorY=66,tile=16;
using Frame=std::array<Q,kBudget+2>;
using Image=std::array<unsigned,W*H>;

Q command(int stage,int side,int level,unsigned phase,bool reduced,bool front) {
    // The origin is the center of the seal at the surface of the ledge.
    return {float(W/2-side*8),floorY,tile,float(phase),float(stage),float(side),float(level),0,
            float(!reduced),0,0,0,0,0,0,front?15.f:14.f,eidolith::lumen::kWildCommand};
}
unsigned direct(Q* dst,unsigned room,const Q& q) {
    return draw(dst,room,W,H,q.x0,q.y0,q.x1,int(q.u0),int(q.v0),int(q.u1),
                unsigned(q.y1),q.tr==0,q.ba==15);
}
void admission(bool front) {
    const unsigned budget=front?kGlow:kBudget;
    Frame guard{};
    std::memset(guard.data(),0x5a,sizeof(guard));
    auto f=guard;
    const auto q=command(4,1,500,79,false,front);
    auto reject=[&](const Q& bad){assert(!drawWild(bad,f.data(),budget,W,H));};
    assert(!drawWild<Q>(q,nullptr,budget,W,H) && !direct(nullptr,budget,q));
    for(int stage=-1;stage<=6;++stage)for(int side=-2;side<=2;++side)
    for(int level:{-1,0,1,500,999,1000,1001}) {
        const auto test=command(stage,side,level,0,true,front);
        const bool valid=std::abs(side)==1 && stage>=0 && stage<=5 &&
            (stage==5?level==1000:stage==4?level>=0 && level<1000:level==0);
        if(!valid) {
            reject(test);
            assert(!direct(f.data(),budget,test));
        } else for(unsigned room=0;room<budget;++room) {
            assert(!drawWild(test,f.data(),room,W,H) && !direct(f.data(),room,test));
        }
    }
    for(auto field:{&Q::u0,&Q::v0,&Q::u1,&Q::tr,&Q::y1}) {
        auto bad=q;
        bad.*field+=.5f;
        reject(bad);
    }
    for(float v:{std::numeric_limits<float>::quiet_NaN(),std::numeric_limits<float>::infinity(),
                 -65537.f,65537.f}) {
        for(auto field:{&Q::x0,&Q::y0,&Q::x1,&Q::y1,&Q::u0,&Q::v0,&Q::u1,&Q::tr}) {
            auto bad=q;
            bad.*field=v;
            reject(bad);
        }
        assert(!drawWild(q,f.data(),budget,v,H) && !drawWild(q,f.data(),budget,W,v));
    }
    assert(!drawWild(q,f.data(),budget,0,H) && !drawWild(q,f.data(),budget,W,0));
    auto bad=q;
    bad.tr=2;reject(bad);
    bad=q;bad.y1=-1;reject(bad);
    bad.y1=240;reject(bad);assert(!direct(f.data(),budget,bad));
    bad=q;bad.x1=.99f;reject(bad);
    bad.x1=2049;reject(bad);
    for(float u:{1.f,23.75f,2048.f}) {
        auto edge=q;
        edge.x1=u;
        edge.x0=-3*u;reject(edge);
        edge.x0=W+3*u;reject(edge);
        edge.x0=q.x0;edge.y0=-2*u;reject(edge);
        edge.y0=H+3*u;reject(edge);
    }
    assert(!std::memcmp(f.data(),guard.data(),sizeof(f)));
    for(float u:{1.f,23.75f,2048.f}) {
        auto edge=q;
        edge.x1=u;
        for(float x:{1-3*u,W+3*u-1}) {
            edge.x0=x;
            assert(drawWild(edge,f.data(),budget,W,H)>0);
        }
        edge.x0=q.x0;
        for(float y:{1-2*u,H+3*u-1}) {
            edge.y0=y;
            assert(drawWild(edge,f.data(),budget,W,H)>0);
        }
    }
}

// The last visible opaque mark must identify the correct soil cell. Probe
// from the seal along the directed bank, with height measured up from it.
void guidance(const Q* data,unsigned count,const Q& q) {
    const auto pixel=[&](int along,int up) {
        const float x=q.x0+q.v0*(along+.5f),y=q.y0-up-.5f;
        for(unsigned j=count;j>0;--j) {
            const auto& p=data[j-1];
            if(x<p.x0 || x>=p.x1 || y<p.y0 || y>=p.y1)continue;
            if(p.ta!=1 || p.tr!=p.br || p.tg!=p.bg || p.tb!=p.bb)return 0u;
            auto code=[](float c){return unsigned(c*255+.5f);};
            return code(p.tr)<<16|code(p.tg)<<8|code(p.tb);
        }
        return 0u;
    };
    constexpr unsigned pearl=0xf3fff4,amber=0xffba63;
    const int stage=int(q.u0);
    assert(pixel(4,21)==pearl);
    if(q.ba!=15)return;
    const int t=q.tr==0?36:int(q.y1);
    assert(pixel(15,stage==0?10-(t%30)*3/30:9-(t%30)*9/30)==pearl);
    if(stage<4) {
        const int col=stage==3?0:16;
        const int base=(stage==1 || stage==2)?-16:0;
        const int tip=base+std::abs(30-t%60)/10;
        assert(pixel(col-5,base-5)==(stage==2?amber:pearl));
        assert(pixel(col+5,base-5)==(stage==2?amber:pearl));
        if(stage==2)assert(pixel(col,tip-7)==pearl);
        else assert(pixel(col-2,tip+2)==pearl);
    } else {
        // SIL1 reports the real cup depth independently of visual phase.
        // No surface is visible for an empty pan, even on the breach tick.
        const int h=(16*int(q.u1)+999)/1000;
        for(int depth=1;depth<=16;++depth)
            assert((pixel(18,-depth)==0x85ffdfu)==(h!=0 && depth==17-h));
    }
}

unsigned render(Frame& f,const Q& q) {
    const bool front=q.ba==15;
    const unsigned budget=front?kGlow:kBudget;
    Frame fence{};
    std::memset(fence.data(),0x5a,sizeof(fence));
    f=fence;
    const auto n=drawWild(q,f.data()+1,budget,W,H);
    const unsigned expected=front?(q.u0<4?(q.u0==2?15u:13u):(q.u1>0?11u:8u)):(q.u0<4?97u:101u);
    assert(n==expected && n<budget);
    assert(!std::memcmp(f.data(),fence.data(),sizeof(Q)));
    assert(!std::memcmp(f.data()+1+n,fence.data()+1+n,(f.size()-1-n)*sizeof(Q)));
    Frame native{};
    assert(direct(native.data(),budget,q)==n);
    assert(!std::memcmp(native.data(),f.data()+1,n*sizeof(Q)));
    for(unsigned j=1;j<=n;++j) {
        const auto& a=f[j];
        assert(a.x0>=q.x0-24 && a.x0<a.x1 && a.x1<=q.x0+24);
        assert(a.y0>=floorY-48 && a.y0<a.y1 && a.y1<=floorY+(front?32:0));
        assert(!a.flags && !a.u0 && !a.u1 && !a.v0 && !a.v1);
        assert(a.ta>0 && a.ta<=1 && a.ta==a.ba);
        for(float c:{a.tr,a.tg,a.tb,a.br,a.bg,a.bb})assert(c>=0 && c<=1);
    }
    guidance(f.data()+1,n,q);
    return n;
}

void sweep() {
    unsigned peak[2]{},visits=0;
    for(int stage=0;stage<6;++stage)for(bool reduced:{false,true})for(bool front:{false,true}) {
        Frame first{},right{},left{};
        bool moved=false;
        const int level=stage==4?500:stage==5?1000:0;
        for(unsigned tick=0;tick<240;++tick) {
            const auto n=render(right,command(stage,1,level,tick,reduced,front));
            assert(render(left,command(stage,-1,level,tick,reduced,front))==n);
            for(unsigned j=1;j<=n;++j) {
                auto mirrored=right[j];
                mirrored.x0=W-right[j].x1;
                mirrored.x1=W-right[j].x0;
                assert(!std::memcmp(&mirrored,&left[j],sizeof(Q)));
            }
            if(!tick)first=right;
            else if(std::memcmp(first.data(),right.data(),sizeof(first)))moved=true;
            peak[front]=std::max(peak[front],n);
            visits+=2;
        }
        assert(moved!=reduced);
        if(reduced) {
            render(right,command(stage,1,level,36,false,front));
            assert(!std::memcmp(first.data(),right.data(),sizeof(first)));
        }
    }
    for(int level=0;level<=1000;++level)for(int side:{-1,1}) {
        Frame f{};
        render(f,command(level==1000?5:4,side,level,unsigned(level)%240,false,true));
    }
    assert(visits==11520);
    std::printf("SILTBELL_PASS %u mirrored layer samples, 1001 depths, rear %u/%u, front %u/%u\n",
        visits,peak[0],kBudget,peak[1],kGlow);
}
// A host-only clay bank and water tint expose both the target cell and
// the changing fill. All shell, spout and guide pixels come from drawWild.
unsigned mix(unsigned a,unsigned b,int alpha) {
    unsigned c=0;
    for(int k:{0,8,16}) c|=(((a>>k&255)*(255-alpha)+(b>>k&255)*alpha+127)/255)<<k;
    return c;
}
unsigned cave(int x,int y) {
    const int edge=std::min(x,W-1-x);
    const int depth=std::max(0,y-floorY);
    if(depth>0)return mix(0x241833,0x0a0c1e,depth*5);
    const int arch=12+std::max(0,34-edge)+(x/3*13+7)%9;
    if(y<arch-7)return 0x0c0e24;
    if(y<arch)return 0x191731;
    if(y>54+(x/6*9+5)%6 && edge<24)return 0x161731;
    if(y>47+(x/4*9+1)%8 && edge<21)return 0x1c2746;
    if((x*13+y*239+x*y*7)%163==1)return 0x69b4b6;
    return mix(0x11132b,0x345677,std::max(0,195-3*std::abs(W/2-x)-4*std::abs(y-55)));
}
unsigned bank(unsigned bg,int x,int y,int stage,int level) {
    const int row=y-floorY;
    const bool seal=x>=32 && x<48, cup=x>=48 && x<64;
    const int seed=(x*47+y*23+x*y*37)%101;
    if(row<0) {
        if(x<48 && row>=-32) {
            if(row==-32 && x<28)return x%7<3?0x54c2c6:0x2e748d;
            if(x<28 && (seed<6 || row==-31))return mix(bg,0x70f1cf,110);
            return mix(bg,0x156d96,52);
        }
        return bg;
    }
    const int depth=(16*level+999)/1000;
    if((seal && stage>=4 && row<16) || (cup && stage>0 && row<16)) {
        if(row<16-depth)return bg;
        return mix(bg,seed<7?0x65b9c0:0x196799,232-row*5);
    }
    if(cup && stage>=2 && row>=16 && row<32) {
        if(stage==2)return bg;
        if(row==16)return 0x99aacc;
        if(row==17 || x==48)return 0x596680;
        if(row==31 || x==63)return 0x1d213b;
        return seed<12?0x657493:seed>90?0x373a57:0x454b6a;
    }
    if(row==0 || (row==16 && (seal || cup)))return seed%4?0xd2825f:0xac5557;
    if(row==1 || (row==17 && (seal || cup)))return 0x804153;
    if(row%16==15 || x%16==0)return 0x332035;
    return mix(seed<8?0xa6514f:seed<20?0x643044:seed>93?0x48283c:0x7a3846,0x191329,row*4);
}
void raster(Image& im,int stage,int side,int level,unsigned tick) {
    for(int y=0;y<H;++y)for(int x=0;x<W;++x)im[y*W+x]=cave(x,y);
    for(bool front:{false,true}) {
        if(front)for(int y=0;y<H;++y)for(int x=0;x<W;++x) {
            auto& c=im[y*W+x];
            c=bank(c,side>0?x:W-1-x,y,stage,level);
        }
        Frame frame{};
        const auto n=render(frame,command(stage,side,level,tick,false,front));
        for(unsigned j=1;j<=n;++j) {
            const auto& a=frame[j];
            for(int y=int(a.y0);y<int(a.y1);++y) {
                const float t=(y+.5f-a.y0)/(a.y1-a.y0);
                for(int x=int(a.x0);x<int(a.x1);++x) {
                    auto& dst=im[y*W+x];
                    auto channel=[&](int shift,float top,float bottom) {
                        const float src=(top+(bottom-top)*t)*255.f;
                        return unsigned(src*a.ta+(dst>>shift&255)*(1-a.ta)+.5f)<<shift;
                    };
                    dst=channel(16,a.tr,a.br)|channel(8,a.tg,a.bg)|channel(0,a.tb,a.bb);
                }
            }
        }
    }
    for(int y=0;y<H;++y)for(int x=0;x<W;++x) {
        const int d=std::min({x,y,W-1-x,H-1-y});
        if(d<2 || y<14)im[y*W+x]=0x101124;
        else if(d==2 || y==14)im[y*W+x]=0x473750;
    }
}

constexpr int cols=3*W,rows=2*H+36;
using Plate=std::array<unsigned,cols*rows>;
void text(Plate& paper,int x,int y,const char* label,unsigned c) {
    constexpr char keys[]="ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    const char* glyphs[]={"25755","65656","34443","65556","74647","74644","34553","55755","72227",
        "11152","55655","44447","57755","57775","25552","65644","25573","65655","34216","72222",
        "55557","55552","55775","55255","55222","71247","75557","26227","71747","71717","55711",
        "74717","74757","71122","75757","75717"};
    for(;*label;++label,x+=4)if(*label!=' ') {
        const auto key=std::strchr(keys,*label);
        assert(key && x+2<cols && y+4<rows);
        for(int r=0;r<5;++r)for(int bit=0;bit<3;++bit)
            if((glyphs[key-keys][r]-'0')&(4>>bit))paper[(y+r)*cols+x+bit]=c;
    }
}
void sheet(const char* path) {
    constexpr int scale=5;
    Plate paper{};
    paper.fill(0x101124);
    constexpr unsigned gold=0xffc47c,foam=0x9be7d9,bone=0xf4e0c4;
    text(paper,6,7,"VESPERWAKE",bone);
    text(paper,59,7,"S I L T B E L L",gold);
    text(paper,234,7,"HOST RENDER",foam);
    text(paper,6,rows-11,"NATIVE CAVE ART",foam);
    text(paper,234,rows-11,"TEST TERRAIN",gold);
    for(int x=130;x<222;++x)paper[9*cols+x]=0x54445b;
    for(int x=78;x<222;++x)paper[(rows-9)*cols+x]=0x54445b;
    for(int r=-4;r<=4;++r) {
        paper[9*cols+176+r]=std::abs(r)>1?0xa96250:gold;
        paper[(9+r)*cols+176]=std::abs(r)>1?0xa96250:bone;
        paper[(9+r)*cols+180-std::abs(r)]=foam;
        paper[(9+r)*cols+172+std::abs(r)]=foam;
    }
    const char* labels[]={"DIG CUP","CUT BASE","SET STONE","CUT SEAL","FILLING","FULL PAN"};
    const unsigned ticks[]={21,47,79,102,114,222};
    for(int stage=0;stage<6;++stage) {
        Image im{};
        raster(im,stage,stage<3?1:-1,stage==5?1000:stage==4?500:0,ticks[stage]);
        const int x=(stage%3)*W,y=19+(stage/3)*H;
        for(int r=0;r<H;++r)std::copy_n(im.data()+r*W,W,paper.data()+(y+r)*cols+x);
        char number[]={'0',char('1'+stage),0};
        text(paper,x+5,y+5,number,stage==2 || stage==3?gold:foam);
        text(paper,x+20,y+5,labels[stage],bone);
        if(stage>=4)text(paper,x+63,y+5,"2 FLINT",gold);
    }
    std::ofstream out(path,std::ios::binary);
    out<<"P6\n"<<cols*scale<<' '<<rows*scale<<"\n255\n";
    for(int y=0;y<rows;++y)for(int dy=0;dy<scale;++dy)
        for(int x=0;x<cols;++x)for(int dx=0;dx<scale;++dx)for(int k:{16,8,0})
            out.put(char((paper[y*cols+x]>>k)&255));
    out.close();
    assert(out.good());
}
} // namespace

int main(int argc,char** argv) {
    admission(false);
    admission(true);
    sweep();
    if(argc>1)sheet(argv[1]);
}
