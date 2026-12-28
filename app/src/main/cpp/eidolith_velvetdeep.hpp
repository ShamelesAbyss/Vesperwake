// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_arsenal.hpp"
#include <algorithm>
#include <cstdint>
#include <cstdlib>

namespace eidolith::lumen::velvetdeep {
// Six 144x36 cuts fit between two rows of cropped weapons. The second
// window carries the glint, spore and gill light. These are coordinates
// in the combined scene texture, never a separate Vulkan resource.
constexpr unsigned x0=832, y0=66, stride=148, w=144, h=216, strip=36;
constexpr unsigned lightX=1160, lightY=146, lightWidth=96;
static_assert(x0+stride*6<=1792 && lightY+strip+2<habitat::top);
constexpr bool vacant(unsigned x,unsigned y,unsigned extent) noexcept {
    // Binary search each row including the two-pixel safety margin.
    for(unsigned j=y-2;j<y+strip+2;++j) {
        const auto lo=j*arsenal::shelf+x-arsenal::origin-2;
        unsigned a=0,b=sizeof(arsenal::ink)/sizeof(arsenal::ink[0]);
        while(a<b) {
            const auto i=a+(b-a)/2;
            if ((arsenal::ink[i]>>12)<lo) a=i+1; else b=i;
        }
        if(a<sizeof(arsenal::ink)/sizeof(arsenal::ink[0]) &&
           (arsenal::ink[a]>>12)<lo+extent+4)return false;
    }
    return true;
}
static_assert(vacant(x0,y0,5*stride+w) && vacant(lightX,lightY,lightWidth),
              "Velvetdeep shares a texel with an Arsenal pose");

namespace detail {
constexpr unsigned night=0x140f2c, bruise=0x30204d, violet=0x654373, wine=0x9f5077,
    flame=0xef866f, amber=0xffc079, wax=0xffefb5, frost=0xe2fff0, mint=0x80ffe4,
    glow=0x38cfc6, shoal=0x16828e, petrol=0x27536f, deep=0x28224d;
constexpr unsigned mix(unsigned a,unsigned b,int t) noexcept {
    const unsigned alpha=unsigned(std::clamp(t,0,256));
    unsigned value=0;
    for(unsigned k:{0u,8u,16u})
        value|=((((a>>k&255u)*(256-alpha)+(b>>k&255u)*alpha)>>8)<<k);
    return value;
}
constexpr unsigned grain(int x,int y) noexcept {
    unsigned f=uint32_t(x)*0x9e3779b9u+uint32_t(y)*0x41c64e6du+911u;
    f=(f^(f>>16))*0x45d9f3bu;
    return f^(f>>16);
}

// All drawing is done once into the existing zeroed upload, before the
// Foundry page is decompressed. No heap, PNG decoder or frame-time bake.
template<unsigned Width> struct Ink {
    uint8_t* page;
    void put(unsigned x,unsigned y,unsigned c,unsigned alpha=255) const noexcept {
        auto p=page+4*(y*Width+x);
        p[0]=uint8_t(c>>16); p[1]=uint8_t(c>>8); p[2]=uint8_t(c); p[3]=uint8_t(alpha);
    }
    void dot(int x,int y,unsigned c) const noexcept {
        if(unsigned(x)>=w || unsigned(y)>=h)return;
        put(x0+unsigned(x)+unsigned(y)/strip*stride,y0+unsigned(y)%strip,c);
    }
    void span(int x,int y,int n,unsigned c) const noexcept {
        for(int i=0;i<n;i++)dot(x+i,y,c);
    }
    void line(int x,int y,int a,int b,unsigned c,int size=1) const noexcept {
        int d=std::max({std::abs(a-x),std::abs(b-y),1});
        for(int k=0;k<=d;k++)
            span((x*(d-k)+a*k+d/2)/d-size/2,(y*(d-k)+b*k+d/2)/d,size,c);
    }
    void jewel(int x,int y,unsigned c) const noexcept {
        span(x-1,y-2,3,night);
        for(int j=-1;j<=1;j++)span(x-2,y+j,5,night);
        span(x-1,y+2,3,night);
        span(x-1,y-1,3,c); span(x-1,y,3,c); span(x-1,y+1,3,mix(c,petrol,80));
        dot(x,y-1,frost); dot(x-1,y,frost);
    }
    // A folded cap in profile. Used for the distant ledges and the
    // young daughters growing from the mycelium at the edge of the lamp.
    void shelf(int x,int y,int radius,int length,unsigned color) const noexcept {
        for(int i=0;i<length;i++) {
            const int at=x+i*i/(length*6);
            // Keep outline, stem and highlight runs disjoint.
            dot(at-2,y+i,night);
            span(at-1,y+i,2,mix(shoal,bruise,i*200/length));
            dot(at+1,y+i,i<length/2?mint:violet);
            dot(at+2,y+i,night);
        }
        for(int i=-radius;i<=radius;i++) {
            const int k=radius*radius-i*i;
            const int head=k/(radius*2);
            const int skirt=k/(radius*4);
            for(int j=-head;j<=skirt;j++) {
                unsigned c=j<0 ? mix(deep,color,(j+head)*240/(head+1)) : mix(petrol,night,j*260/(skirt+1));
                if(j<0 && i%5==0)c=mix(c,mint,57);
                if(j>0 && (i+j)%3==0)c=shoal;
                dot(x+i,y+j,c);
            }
            dot(x+i,y-head-1,night);
            dot(x+i,y-head,mix(color,deep,60));
            dot(x+i,y+skirt+1,night);
            dot(x+i,y,i%5==0?frost:mint);
            if(i%7==0 && head>2)span(x+i,y-head/2,2,amber);
        }
    }
    // Droplets descend from fixed attachment points. The descending
    // spore lights are a separate layer driven by the sampled clock.
    void curtain() const noexcept {
        for(int i=0;i<18;i++) {
            const int x=7+i*7+int(grain(i,8)%4);
            const int stop=51+int(grain(i,53)%35)+(i%5==0?36:0);
            const unsigned hue=i%4==0?amber:i%3==0?glow:shoal;
            int d=x;
            for(int j=29;j<stop;j++) {
                d=x+std::abs((j+i*4)%26-13)/5;
                span(d-1,j,3,night);
                dot(d,j,j%9==0 ? mint : mix(hue,deep,(j-29)*2));
                if((j+i*5)%19==0 && j<stop-4) {
                    line(d-2,j,d-5,j+4,petrol,2);
                    dot(d-5,j+4,hue);
                }
            }
            jewel(d,stop,hue);
            if(i%4==1)dot(d,stop+5,glow);
        }
    }
    static int core(int y) noexcept {
        if(y<94)return 20+(94-y)*(94-y)/74;
        if(y<135)return 20+(y-94)*(y-94)/169;
        return 30-(y-135)*(y-135)/340;
    }
    void wood() const noexcept {
        // A fluted S curve, with warm reflected light on its lamp side.
        for(int j=40;j<216;j++) {
            const int r=9+(j<80?(80-j)/3:0)+(j>174?(j-174)/3:0);
            const int m=core(j);
            for(int i=-r;i<=r;i++) {
                const int flute=(i+55+std::abs(j%36-18)/6)%7;
                const auto n=grain(m+i,j);
                unsigned c=flute<=1?deep:flute==2?petrol:flute<5?violet:bruise;
                if(i<0)c=mix(c,wine,(-i)*110/r);
                if(j<90)c=mix(c,mint,(90-j)*3);
                if((n&31u)==0)c=mix(c,wax,65);
                if(i== -r || i==r)c=night;
                if(i==1-r && j%22<17)c=j<96?frost:flame;
                if(i==r-2)c=shoal;
                dot(m+i,j,c);
            }
        }
        for(int thread=0;thread<4;thread++) {
            for(int j=50;j<202;j++) {
                const int braid=(j+thread*23)%91;
                const int x=core(j)+(std::abs(45-braid)-22)/2;
                span(x-2,j,5,night);
                span(x-1,j,3,thread%2==0?petrol:wine);
                dot(x-1,j,thread%2==0?glow:flame);
                if(braid%17==0)dot(x-1,j,thread%2==0?frost:wax);
            }
        }
        // Mycelium radiates into the six permitted floor cells.
        for(int i=0;i<9;i++) {
            const int length=11+int(grain(i,9)%98);
            const int level=171+i*4;
            for(int j=0;j<length;j++) {
                const int x=core(level)+j;
                const int z=length-j;
                const int y=214-(214-level)*z*z/(length*length);
                const int thick=1+z*3/length;
                for(int dy= -thick;dy<=thick;dy++)
                    dot(x,y+dy,dy== -thick?night:dy==1-thick?(i%2==0?flame:shoal):deep);
                if(j>10 && j%12==1) {
                    line(x,y,x+7,y-4,violet);
                    dot(x+7,y-4,amber);
                }
            }
        }
        for(int i=0;i<16;i++) {
            const int x=3+int(grain(i,88)%135);
            if(x<32)continue;
            const int len=3+int(grain(i,71)%17);
            for(int j=0;j<len;j++) {
                dot(x+j*j/(5*len),215-j,petrol);
                if(j%4==1)dot(x+j*j/(5*len)+1,215-j,glow);
            }
            if(i%3==0)jewel(x+len/5,215-len,amber);
        }
    }
    static int crest(int x) noexcept {
        // The cap leans out from its host. Irregular rolled edges keep
        // the scallops distinct from the smooth dark bowl underneath.
        constexpr int y[]={34,28,24,21,15,11,9,5,4,6,9,9,14,16,21,23,30,32,38};
        const int n=x/8, t=x%8;
        return (y[n]*(8-t)+y[n+1]*t+4)/8;
    }
    static int brim(int x) noexcept {
        return 31+(x-58)*(x-58)/920+std::abs((x+2)%17-8)/3;
    }
    void crown() const noexcept {
        // Dark bowl, then the rays of the gills. Each rib follows a
        // separate curved path back to the common stem.
        for(int x=2;x<142;x++) {
            const int stop=59-(x-70)*(x-70)/211;
            for(int y=brim(x);y<=stop;y++)
                dot(x,y,y==stop ? night : mix(bruise,petrol,(stop-y)*6));
        }
        for(int i=0;i<34;i++) {
            const int tip=4+i*4;
            const int end=brim(tip);
            const int foot=51+std::abs(16-i)/5;
            int u=tip,v=end;
            for(int j=1;j<=24;j++) {
                const int a=24-j;
                const int x=(tip*a+(44+i/2)*j+12)/24;
                const int y=(end*a+foot*j+12)/24+j*a/38;
                line(u,v,x,y,j<7 ? mint : j<12 ? glow : j<17 ? shoal : violet);
                if(i%3==0 && j<12)line(u+1,v,x+1,y,j<6?frost:petrol);
                u=x; v=y;
            }
        }
        // Inked cap. Brighter freckles and split veins are constrained
        // to the velvet so no mark can reveal anything outside the clip.
        for(int x=1;x<143;x++) {
            const int t=crest(x), bottom=brim(x);
            const int bx=x-64;
            const int flank=std::abs(bx);
            for(int y=t;y<=bottom;y++) {
                const int a=(y-t)*256/std::max(1,bottom-t);
                const int fold=(x+85-bx*(y-17)/36)%11;
                unsigned c=a<120 ? mix(0x713f8e,0x542b7a,a*2) : mix(0x542b7a,0x312353,(a-120)*2);
                if(fold<=2)c=mix(c,deep,82);
                if(fold==4)c=mix(c,wine,100);
                if(flank>46)c=mix(c,petrol,(flank-46)*5);
                if(((grain(x/2,y/2)>>4)&3)==0)c=mix(c,flame,36);
                if((grain(x,y)&31)==0)c=mix(c,mint,88);
                if(y==t)c=night;
                if(y==t+1)c=mix(0xf0a3b1,glow,flank*3);
                if(y==t+2)c=wine;
                dot(x,y,c);
            }
            const int fleck=std::abs((x+2)%17-8);
            span(x,bottom-2,1,night);
            dot(x,bottom-1,shoal);
            dot(x,bottom,fleck<4?mint:glow);
            dot(x,bottom+1,fleck<3?frost:mint);
            dot(x,bottom+2,fleck<2?mint:shoal);
            if(fleck<2)dot(x,bottom+3,glow);
        }
        for(int n=0;n<45;n++) {
            const int x=17+int(grain(n,18)%104);
            const int height=brim(x)-crest(x)-9;
            if(height<1)continue;
            const int y=crest(x)+4+int(grain(n,34)%unsigned(height));
            if(n%5==0)jewel(x,y,n%2==0?flame:mint);
            else {
                dot(x,y,grain(x,y)%3==0?amber:mint);
                if(n%3==0)dot(x+1,y-1,wax);
            }
        }
        // A little stained-glass eye, set in raised amber piping.
        for(int i=-11;i<=11;i++) {
            const int dy=(121-i*i)/20;
            for(int j=-dy;j<=dy;j++)dot(62+i,18+j,night);
            dot(62+i,18-dy,flame);
            dot(62+i,18+dy,amber);
            if(std::abs(i)<8)dot(62+i,17-dy,wax);
        }
        for(int i=-4;i<=4;i++) {
            const int dx=4-std::abs(i);
            span(62-dx,18+i,dx*2+1,i<0?frost:mint);
            if(i> -3 && i<3)dot(62,18+i,shoal);
        }
        dot(63,16,wax);
        // The open bell hangs over the receiver three cells from the tree.
        for(int j=0;j<8;j++) {
            const int dx=7-j/2;
            span(84-dx,41+j,2*dx+1,night);
            span(85-dx,41+j,2*dx-1,j==0?amber:petrol);
            dot(85-dx,41+j,flame);
            dot(83+dx,41+j,j<4?mint:glow);
        }
        jewel(84,46,wax);
    }
    void lights() const noexcept {
        // Soft alpha in a 32-pixel square and a second, sharper halo.
        for(int y=0;y<32;y++)for(int x=0;x<32;x++) {
            const int a=31-2*x,b=31-2*y;
            const int radius=std::max(0,960-a*a-b*b);
            put(lightX+x,lightY+y,mint,unsigned(radius*radius*192/921600));
            put(lightX+36+x,lightY+y,wax,unsigned(radius*radius*224/921600));
        }
        for(unsigned i=0;i<9;i++) {
            const int d=std::abs(4-int(i));
            put(lightX+74+i,lightY+4, d<2?frost:mint,unsigned(255-d*48));
            put(lightX+78,lightY+i,d<2?frost:glow,unsigned(255-d*46));
        }
        for(int x=0;x<7;x++)for(int y=0;y<10;y++) {
            const int d=(x-3)*(x-3)+(y-6)*(y-6);
            if(d<=9 || (x==3 && y<6))put(lightX+75+x,lightY+15+y,
                d<=2 ? frost : d<=6 ? mint : glow);
        }
    }
    void paint() const noexcept {
        curtain();
        wood();
        // Three living tendrils hold the staggered shelf colonies.
        for(int k=0;k<3;k++) {
            const int x=k==0?46:k==1?40:14;
            const int y=k==0?128:k==1?162:109;
            const int dir=k<2?-1:1;
            for(int j=0;j<13;j++) {
                const int at=x+dir*j*j/9;
                span(at-3,y+j,7,night);
                span(at-2,y+j,5,petrol);
                dot(at-dir*2,y+j,shoal);
                dot(at+dir,y+j,j<6?mint:glow);
            }
        }
        shelf(53,186,14,30,wine);
        shelf(67,196,8,20,glow);
        shelf(115,176,21,40,violet);
        shelf(130,191,11,25,shoal);
        shelf(101,199,9,17,flame);
        shelf(39,153,12,13,flame);
        shelf(22,143,10,12,shoal);
        shelf(45,115,17,17,wine);
        shelf(32,102,10,14,violet);
        shelf(13,93,9,20,shoal);
        crown();
        lights();
    }
};
} // namespace detail

template<unsigned Width,unsigned Height>
inline void upload(uint8_t* destination) noexcept {
    static_assert(Width>=1792 && Height>=512);
    detail::Ink<Width>{destination}.paint();
}
} // namespace eidolith::lumen::velvetdeep
