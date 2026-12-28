// SPDX-License-Identifier: Apache-2.0
// g++ -std=c++17 -O2 -Iapp/src/main/cpp tests/host/overtones_gallery.cpp -o app/build/chord-gallery
// app/build/chord-gallery app/build/chord.ppm
// ffmpeg -i app/build/chord.ppm -frames:v 1 docs/horizon/overtones.png
//
// CHN1 portrait. The bell caps, moth, three bronze mouths, travelling
// sparks and iron marker are the production WLD1 command. The rocky
// cutaway and Lumen housing are test scenery, not Android evidence.
#include "eidolith_wild.hpp"
#include "eidolith_lumen_font.hpp"
#include <array>
#include <cassert>
#include <cstdio>
#include <fstream>

namespace {
using namespace eidolith::lumen;
constexpr unsigned ink=0x101123, paper=0xffe9cb, brass=0xffbe73, mint=0x95e8dc;
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
static_assert(sizeof(Q)==68);

unsigned mix(unsigned a,unsigned b,int opacity) {
    unsigned rgb=0;
    for(int k:{0,8,16})
        rgb|=(((a>>k&255)*(255-opacity)+(b>>k&255)*opacity+127)/255)<<k;
    return rgb;
}

template<int W,int H>
struct Canvas {
    std::array<unsigned,W*H> pixels{};
    void rect(int x,int y,int w,int h,unsigned rgb,int a=255) {
        for(int j=std::max(0,y);j<std::min(H,y+h);++j)
            for(int i=std::max(0,x);i<std::min(W,x+w);++i) {
                auto& p=pixels[j*W+i];
                p=a==255?rgb:mix(p,rgb,a);
            }
    }
    void glow(int x,int y,int radius,unsigned rgb,int strength) {
        for(int j=-radius;j<=radius;++j)for(int i=-radius;i<=radius;++i) {
            const int a=radius*radius-i*i-j*j;
            if(a>0)rect(x+i,y+j,1,1,rgb,strength*a/(radius*radius));
        }
    }
    void text(int x,int y,const char* s,unsigned tint,int stride=6) {
        for(;*s;++s,x+=stride) {
            const auto glyph=font::glyphForIndex(font::codepointToIndex(*s));
            for(int j=0;j<7;++j)for(int i=0;i<5;++i)
                if(glyph.rows[j]&(16>>i))rect(x+i,y+j,1,1,tint);
        }
    }
    void save(const char* path,int scale) const {
        std::ofstream file(path,std::ios::binary);
        file<<"P6\n"<<W*scale<<' '<<H*scale<<"\n255\n";
        for(int y=0;y<H;++y)for(int a=0;a<scale;++a)
            for(int x=0;x<W;++x)for(int b=0;b<scale;++b)
                for(int s:{16,8,0})file.put(char((pixels[y*W+x]>>s)&255));
        assert(file.good());
    }
};

// Tiny 142. A twenty-pixel tile preserves every one-pixel glint. Camera
// bounds are [36.5,48.5), with the natural bore at column 42.
constexpr int w=240,h=92,pitch=20;
using Cut=Canvas<w,h>;
constexpr int center(int x) { return (x-36)*pitch; }
constexpr int top(int y) { return 16+(y-14)*pitch; }
unsigned grain(int x,int y) {
    unsigned h0=unsigned(x)*1103515245u+unsigned(y)*2654435761u;
    h0^=h0>>16;
    h0*=2246822519u;
    return h0^(h0>>13);
}
bool wall(int x,int y) {
    if(y<14)return x!=42;
    if(y>=17)return true;
    if(x>=39 && x<=45)return false;
    return !(x==38 && y>=15) && !(x==37 && y==16);
}
void stone(Cut& c,int x,int y) {
    const int left=center(x)-10,t=top(y);
    const bool ceiling=!wall(x,y+1),floor=!wall(x,y-1);
    const unsigned face=mix(0x27213e,0x5c5364,grain(x,y)%108);
    for(int j=0;j<20;++j)for(int i=0;i<20;++i) {
        const int a=left+i,b=t+j;
        const auto noise=grain(a,b);
        const int bed=(b+(a+32)/5+int(grain(a/6,b/4)%3)+64)%6;
        unsigned color=bed==0?mix(face,ink,72):bed==1?mix(face,0xa699af,40):face;
        if(noise%13<3)color=mix(color,noise%5?ink:0xc49589,52);
        if(i==0 || i==19 || j==0 || j==19)color=mix(color,0x0e1027,116);
        if(floor && j<3)color=j==0?0x8f8292:j==1?0x675a78:0x484564;
        if(ceiling && j>16)color=j==19?0x16152f:0x3a375a;
        if(i<2 && !wall(x-1,y))color=i==0?0x635c77:0x464367;
        if(i>17 && !wall(x+1,y))color=i==19?0x635c77:0x464367;
        c.rect(a,b,1,1,color);
    }
}
void ore(Cut& c,int x,int y,bool iron) {
    const unsigned rim=iron?0xaffcfd:0xffce86,shade=iron?0x266389:0x814143;
    const unsigned body=iron?0x60bbd3:0xdc7059;
    for(int n=0;n<4;++n) {
        const int l=center(x)-7+3*n,t=top(y)+9+(n%2?3:-1);
        c.rect(l-1,t-1,5,5,0x1b203e);
        c.rect(l,t,4,3,shade);
        c.rect(l+1,t-1,3,3,body);
        c.rect(l+1,t-1,2,1,rim);
    }
}
void lamp(Cut& c,int x,int y) {
    c.glow(x,y,28,0xf98d54,50);
    c.glow(x,y,14,0xffc266,96);
    c.rect(x-1,y-10,2,5,ink);
    c.rect(x-3,y-8,6,2,0xa75747);
    c.rect(x-5,y-6,10,12,ink);
    c.rect(x-6,y-5,12,1,0xffb764);
    c.rect(x-4,y-4,8,8,0xff884c);
    c.rect(x-3,y-3,6,6,0xffcd72);
    c.rect(x-1,y-3,2,5,0xfffee0);
    c.rect(x-5,y+4,10,1,0xffb764);
    c.rect(x-4,y-6,8,1,0x903c49);
    c.rect(x-3,y-6,5,1,0xd87946);
    c.rect(x-1,y+6,2,2,0xffb764);
    c.rect(x-2,y+5,4,1,0x934044);
    c.rect(x-4,y-4,1,8,0xb36344);
    c.rect(x+3,y-4,1,8,0xb36344);
    for(int i:{-1,1}) {
        c.rect(x+3*i,y-5,1,1,0xffecaa);
        c.rect(x+3*i,y+4,1,1,0xffecaa);
    }
    c.rect(x-2,y-1,4,2,0xfffee0);
    c.rect(x,y-2,1,2,0xffffff);
}
// A broken arch beyond the sounding chamber. Keep this plate static so
// differences in motion are entirely native, even in the smallest crop.
void recess(Cut& c) {
    c.glow(85,60,37,0x437891,126);
    for(int i=0;i<22;++i) {
        const int x=63+int(grain(i,97)%55);
        const int y=46+int(grain(i,20)%20);
        c.rect(x,y,i%6+2,1,0x95abbb,32);
    }
    for(int side:{-1,1}) {
        auto stone=[&](int u,int v,int span,int height,unsigned color) {
            c.rect(85+(side>0?u:-u-span),v,span,height,color);
        };
        for(int j=0;j<7;++j) {
            const int d=2+2*j, y=32+j*(j+1)/3;
            stone(d,y,3,5+j/2,0x161932);
            stone(d,y,1,4+j/2,0x282746);
            stone(d,y+1,1,1,0x584065);
        }
        for(int j=0;j<4;++j) {
            stone(14,39+j*9,8,8,0x20203f);
            stone(14,39+j*9,1,8,0x344064);
        }
        stone(12,43,11,3,0x171a36);
        stone(12,43,11,1,0x3d4569);
        stone(16,43,4,18,0x181934);
        stone(23,55,10,16,0x191b34);
        stone(20,66,14,5,0x22223e);
        for(int i=0;i<4;++i) {
            stone(i*3,61+i*2,4,12,0x1a1a39);
            stone(i*3,61+i*2,3,1,0x333652);
        }
    }
    // Key block broken away at the crown.
    for(int i=0;i<3;++i) {
        c.rect(65+3*i,31+i*3,13-3*i,8,0x191b35);
        c.rect(65+3*i,31+i*3,13-3*i,1,0x393856);
        c.rect(92,31+i*3,13-3*i,8,0x191b35);
        c.rect(92,31+i*3,13-3*i,1,0x393856);
    }
    c.rect(83,54,3,7,0x1a1a39);
    c.rect(84,54,1,6,0x4e5474);
    c.rect(82,55,5,1,0x545673);
}
Cut cavern() {
    Cut c;
    for(int y=0;y<h;++y)c.rect(0,y,w,1,mix(0x0e0d24,0x27385a,y*2));
    // Two planes of broken columns in the distant gallery.
    for(int x=0;x<w;++x) {
        const int tooth=int(grain(x/4,5)%11)+int(grain(x/17,0)%14);
        c.rect(x,0,1,16+tooth,0x14162d);
        c.rect(x,70-tooth/2,1,30,0x191932);
        if(x%41<5)c.rect(x,0,1,77,0x10132b,117);
        if(x%17==3)c.rect(x,32+int(grain(x,7)%28),1,1,0x8be3db,135);
    }
    recess(c);
    c.glow(center(42),22,25,0x2b6783,83);
    for(int i=0;i<32;++i) {
        const int x=int(grain(i,150)%140)+50;
        const int depth=5+int(grain(150,i)%16);
        if(x<110 || x>130) {
            c.rect(x,16,3,depth/3,0x15152c);
            c.rect(x,16,1,depth,0x24223e);
            c.rect(x,16+depth,1,1,0x4b627e);
        }
    }
    for(int x=20;x<200;++x) {
        const int lip=72-int(grain(x/4,32)%4);
        c.rect(x,lip,1,76-lip,0x121429);
        if(grain(x,77)%7==0)c.rect(x,lip-2,1,4,0x171831);
    }
    for(int y=13;y<=17;++y)for(int x=36;x<=48;++x)
        if(wall(x,y))stone(c,x,y);
    ore(c,37,15,false);
    ore(c,46,15,true);
    ore(c,46,16,true);
    for(int i=0;i<3;++i) {
        const int x=center(i==2?37:38),y=top(i?16:15)+10;
        c.glow(x,y,21,0xe76d45,39);
        c.rect(x-8,y+5,16,2,0x251932);
    }
    c.glow(center(43),top(14)+26,40,0x08aabb,58);
    c.glow(center(46),top(15)+10,21,0x3ab2cf,38);
    for(int x=55;x<189;++x) {
        const int d=std::abs(x-center(43));
        if(grain(x/2,3)%7==0) {
            c.rect(x,75,1,2,0x4f697e);
            if(grain(x,100)%2)c.rect(x,74,1,1,0x598298);
        }
        if(d<26)c.rect(x,76,1,1,0x61f3df,(26-d)*6);
    }
    lamp(c,center(45),top(14)+10);
    return c;
}
unsigned rgb(float r,float g,float b) {
    auto q=[](float c){return unsigned(std::lround(c*255));};
    return q(r)<<16|q(g)<<8|q(b);
}
Cut expose(const Cut& background,unsigned tick) {
    Q packet{center(43),top(14),pitch,float(tick),2,0,3,-8,1,3,1,0,0,0,0,9,8};
    std::array<Q,chandelier::kBudget> quads{};
    const auto count=drawWild(packet,quads.data(),quads.size(),w,h);
    assert(count>0 && count<=quads.size());
    Cut result=background;
    unsigned lips=0,sparks=0;
    for(unsigned i=0;i<count;++i) {
        const auto& q=quads[i];
        assert(q.flags==0 && q.x0>=0 && q.x1<=w && q.y0>=0 && q.y1<=h);
        const unsigned high=rgb(q.tr,q.tg,q.tb),low=rgb(q.br,q.bg,q.bb);
        if(high==0xffce76)++lips;
        if(high==0xfff2a4)++sparks;
        for(int y=int(q.y0);y<q.y1;++y) {
            const float t=(y+.5f-q.y0)/(q.y1-q.y0);
            result.rect(int(q.x0),y,int(q.x1-q.x0),1,mix(high,low,int(t*255+.5f)),
                        int((q.ta+t*(q.ba-q.ta))*255+.5f));
        }
    }
    assert(lips==3 && sparks==3);
    std::printf("Tiny 142 tick=%u parts=%u lips=%u sparks=%u\n",tick,count,lips,sparks);
    return result;
}

using Page=Canvas<516,376>;
void panel(Page& p,const Cut& c,int l,int t,int scale) {
    p.rect(l-2,t-2,w*scale+4,h*scale+4,0x494063);
    p.rect(l-1,t-1,w*scale+2,h*scale+2,ink);
    for(int j=0;j<h;++j)for(int i=0;i<w;++i)
        p.rect(l+i*scale,t+j*scale,scale,scale,c.pixels[j*w+i]);
    for(int a:{-1,1})for(int b:{-1,1}) {
        const int x=l+(a<0?-2:w*scale+1),y=t+(b<0?-2:h*scale+1);
        p.rect(x+(a>0?-6:0),y,7,1,brass);
        p.rect(x,y+(b>0?-3:0),1,4,brass);
    }
}
void star(Page& p,int x,int y) {
    for(int i=-4;i<=4;++i) {
        const int j=4-std::abs(i);
        p.rect(x+i,y-j,1,1,mint);
        p.rect(x+i,y+j,1,1,mint);
    }
    p.rect(x-2,y,5,1,brass);
    p.rect(x,y-2,1,5,brass);
    p.rect(x,y,1,1,paper);
}
} // namespace

int main(int argc,char** argv) {
    assert(argc==2);
    const auto cave=cavern();
    const Cut first=expose(cave,0),second=expose(cave,37),third=expose(cave,80);
    assert(first.pixels!=second.pixels && first.pixels!=third.pixels && second.pixels!=third.pixels);
    Page p;
    p.pixels.fill(ink);
    p.text(12,10,"VESPERWAKE",paper);
    p.text(86,10,"OVERTONES",brass,10);
    p.rect(185,13,214,1,0x51445e);
    star(p,292,13);
    p.text(415,10,"HOST RENDER",mint,8);
    p.text(18,31,"01",brass);
    p.text(38,31,"THE UPPER SOCKET",paper);
    p.text(373,31,"TINY 142",mint);
    p.text(451,31,"TICK 000",brass);
    panel(p,first,18,46,2);
    p.text(12,241,"02",brass);
    p.text(32,241,"THE INNER SOCKET",paper);
    p.text(205,241,"TICK 037",mint);
    p.text(264,241,"03",brass);
    p.text(284,241,"THE OUTER SOCKET",paper);
    p.text(457,241,"TICK 080",mint);
    panel(p,second,12,256,1);
    panel(p,third,264,256,1);
    p.text(12,360,"NATIVE CUES",mint);
    p.rect(89,363,66,1,0x51445e);
    p.text(168,360,"MINE THE IRON FOR EXTRA COPPER",brass);
    p.rect(359,363,60,1,0x51445e);
    p.text(433,360,"TEST TERRAIN",paper);
    p.save(argv[1],3);
}
