// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_karst.hpp"
#include "eidolith_summits.hpp"
#include "eidolith_underways.hpp"
#include "eidolith_horizon.hpp"
#include "eidolith_blight_sky.hpp"
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace eidolith::lumen {
// Scene-only selector. All expanded instances are ordinary solids/gradients.
// The immutable camera, weather and time come from the currently displayed field.
constexpr unsigned kVistaCommand=11;
constexpr unsigned kVistaBudget=800;
constexpr unsigned kVistaMaximum=8192;
// Per command, including both viewport rejects and geometry deferred as
// whole optional groups. The two command counts are independent during fades.
struct VistaStats {
    unsigned attempted=0, emitted=0, dropped=0, deferred=0, culled=0;
};
namespace vitrial {
using Ink=std::uint32_t;
inline unsigned mix(unsigned n) noexcept {
    n^=n>>16; n*=0x7feb352du; n^=n>>15; n*=0x846ca68bu;
    return n^(n>>16);
}
inline float channel(Ink c,unsigned shift) noexcept { return ((c>>shift)&255u)/255.f; }
inline Ink blend(Ink a,Ink b,float t) noexcept {
    if(t<=0.f)return a;
    if(t>=1.f)return b;
    auto lerp=[=](unsigned shift) {
        const float x=float((a>>shift)&255u), y=float((b>>shift)&255u);
        return Ink(x+t*(y-x)+.5f)<<shift;
    };
    return lerp(24)|lerp(16)|lerp(8)|lerp(0);
}

// A low mist shelf carries the silhouette in front of the distant ribs. Every
// object is placed in its own parallax plane, never on a guessed walkable tile.
template<class Q> struct Sky {
    Q* dst;
    float w,h,eye,base,u,t,day;
    unsigned seed;
    float storm;
    bool glass;
    unsigned count=0;
    // Applied while writing. Mapped instance memory never needs to be read back.
    float opacity=1.f;
    float sun=1.f;
    Ink haze=0;
    unsigned limit=kVistaBudget;
    unsigned region=0,quality=0;
    unsigned dropped=0,deferred=0,culled=0;
    unsigned seam=0;

    // Rewind the write cursor if an optional object did not fit. Mapped
    // instance memory is write-only, with no reads or per-object scratch
    // buffers. The abandoned tail is never included in the draw.
    template<class Draw> void group(Draw draw) noexcept {
        const auto start=count,prior=dropped;
        draw();
        if(dropped!=prior) {
            deferred+=count-start+dropped-prior;
            count=start;
            dropped=prior;
        }
    }
    Ink wet(Ink dry,Ink rain) const noexcept {return blend(dry,rain,storm);}
    Ink lit(Ink night,Ink noon) const noexcept {return blend(night,noon,sun);}
    void wash(float l,float top,float r,float bottom,Ink a,Ink b) noexcept {
        if(l>=w || top>=h || r<1 || bottom<1 || l>=r || top>=bottom) {++culled;return;}
        l=std::floor(l); top=std::floor(top); r=std::floor(r); bottom=std::floor(bottom);
        if(r<=l || bottom<=top) {++culled;return;}
        if(count>=limit) {++dropped;return;}
        const float red=channel(a,16),green=channel(a,8),blue=channel(a,0),alpha=channel(a,24)*opacity;
        if(a==b) {
            dst[count++]={l,top,r,bottom,0,0,0,0,red,green,blue,alpha,red,green,blue,alpha,0u};
        } else {
            dst[count++]={l,top,r,bottom,0,0,0,0,red,green,blue,alpha,
                channel(b,16),channel(b,8),channel(b,0),channel(b,24)*opacity,0u};
        }
    }
    void bar(float l,float top,float r,float bottom,Ink c) noexcept {
        wash(l,top,r,bottom,c,c);
    }
    void moon() noexcept {
        // A circular body split by thin refracting layers. The rim changes
        // register across each break but its two ends always meet the limb.
        const float rad=std::min({u*2.42f,h*.087f,w*.15f});
        const float x=w*.64f; // One celestial bearing across biomes and weather.
        const float y=std::min(h*.295f,base-std::min(h*.298f,u*10.5f));
        const float unit=rad/16;
        const Ink light=glass ? wet(0xfffff3d2,0xfff2ebdc) : 0xffffcf95;
        const Ink ice=glass ? wet(lit(0xfff5c3cd,0xffbae7ee),0xffabd9ef) : 0xffe39893;
        for(int layer=0;layer<2;layer++) {
            const float glow=rad*(layer?1.29f:1.76f);
            for(int i=0;i<12;i++) {
                const float a=(i-5.5f)/6.f;
                const float d=std::sqrt(1-a*a)*glow;
                bar(x-d,y+glow*(i-6)/6,x+d,y+glow*(i-5)/6,glass?0x168bdbfb:0x17f6ae88);
            }
        }
        for(int i=0;i<32;i++) {
            const float band=i-15.5f;
            const float d=std::floor(std::sqrt(256-band*band)+.5f);
            const float slip=glass?(i==9||i==10?2.f:i==21?-3.f:i==22?-1.f:0.f):0.f;
            const float mid=x+slip*unit;
            const float row=y+(band-.5f)*unit;
            const float edge=mid+std::floor(d*(.43f-band*.021f))*unit;
            bar(mid-d*unit,row,mid+d*unit,row+unit,(i==21||i==9)?0xcc8baacb:light);
            bar(edge,row,mid+d*unit,row+unit,ice);
            if(i==7||i==12||i==13||i==18||i==23||i==24){
                const float l=mid+(i==12||i==13?-10.f:-2.f)*unit;
                bar(l,row,l+(6+i%5)*unit,row+unit,0x75cb8899);
            }
        }
        if(glass) {
            for(int i=0;i<3;i++) {
                const float row=y+(i==0?-7.f:i==1?5.f:6.f)*unit;
                bar(x-(31-i*4)*unit,row,x+(23+i*3)*unit,row+unit,i==2?0x86eb85ac:0x89a6ffff);
            }
        }
        if(quality) {
            // The existing moon is part of the guaranteed low sky. The
            // rest of the original scene still owns all unused low slots.
            const auto cap=limit;
            limit=count+(cap-kVistaBudget);
            horizon::beyond(*this);
            if(seam)blight_sky::draw(*this,seam);
            limit=cap;
        }
    }
    void wind() noexcept {
        // Strands of high ice. Keep the distant bands narrow against the open sky.
        for(unsigned j=0;j<8;j++){
            const unsigned key=mix(seed+j*4093u);
            const float drift=t*.15915494f-eye*.0031f+(key%251)*.00398406f;
            const float x=w*(1.54f*(drift-std::floor(drift))-.27f);
            const float y=base-u*(5.8f+(key%26)*.38f);
            const float length=std::min(w*.26f,u*(4.f+key%8));
            const float line=std::max(1.f,u*.16f);
            wash(x-length*.52f,y,x+length*.37f,y+line*2,
                 wet(0x35ffd2cb,0x356391b5),0x00e9d5f8);
            bar(x-length*.38f,y-line,x+length*.18f,y,0x32e1cde6);
            bar(x-length*.15f,y-2*line,x+length*.10f,y-line,0x26a5e2fb);
            bar(x-length*.12f,y+line*2,x+length*.5f,y+line*3,0x2e8ceafe);
        }
    }
    void ridge() noexcept {
        // Continuous integer columns. Uphill and downhill lips are paired so
        // even the atlas-free renderer has slopes rather than a row of towers.
        const float stride=std::max(w/82,u*.48f);
        const float drift=eye*.085f*u/stride;
        const int start=int(std::floor(drift));
        const float origin=(start-drift)*stride;
        for(int i=0;i<84;i++) {
            const int k=start+i;
            const float phase=k*.172f+float(seed%71);
            const float tilt=std::sin(phase)*1.31f+std::sin(phase*2.77f)*.52f;
            const float peak=base-u*(4.25f+tilt+.046f*(mix(unsigned(k)^seed)%8));
            const float left=origin+i*stride;
            wash(left,peak,origin+(i+1)*stride,base+u,wet(0x93414678,0x9d344465),glass?0x137beddc:0x236e405e);
        }
    }
    void blade(float x,float y,float size,float direction,int bands,bool lit) noexcept {
        // Two uneven planes around a moving ridge. Broad clusters of short
        // crystals alternate with a much taller fluted main prism.
        const float dy=size/bands;
        const float lean=size*direction*.24f;
        const float light=size*.017f;
        for(int i=0;i<bands;i++) {
            const float t0=(i+.5f)/bands;
            const float width=size*(.018f+.18f*std::min(t0*2.9f,.48f+.65f*t0));
            const float center=x+lean*(1.f-t0);
            const float l=center-width*.71f, r=center+width*.83f;
            const float y0=y-size+i*dy, y1=y0+dy;
            const float split=center+width*(.38f-.81f*t0);
            const Ink a=t0<.23f ? 0xe0b5e9ec : lit ? 0xcf6896b5 : 0xc4537292;
            bar(l,y0,split,y1,a);
            bar(split,y0,r,y1,t0<.21f ? 0xd988bdcb : 0xcc35477d);
            if(lit) {
                const float shine=std::max(1.f,light*(t0<.38f?1.3f:.55f));
                bar(l,y0,l+shine,y1,i%4==1?wet(0xc58fe4f4,0xf4f3f5ff):0xc58fe4f4);
                if(i==bands/3 || i==bands-4)
                    bar(l-light,y0,r+light,y0+light,0xb2f7cddd);
            }
        }
    }
    void spires() noexcept {
        const float span=std::max(20.5f*u,w*.51f);
        const float drift=eye*.184f*u/span+float(seed%131)*.0071f;
        const int start=int(std::floor(drift));
        for(int i=-1;i<3;i++) {
            const unsigned key=mix(unsigned(start+i)^seed);
            const float x=(start+i-drift+.16f+.032f*(key%8))*span;
            const float size=std::min(h*.36f,(7.6f+(key%13)*.35f)*u);
            if(x+size*.7f<0 || x-size*.7f>w)continue;
            const float d=key%2 ? 1.f:-1.f;
            blade(x-size*.25f*d,base,size*.72f,-.49f*d,11,false);
            blade(x,base,size,d,19,true);
            blade(x+size*.19f*d,base,size*.61f,.95f*d,11,false);
        }
    }
    void acacia(float x,float y,float extent,unsigned key) noexcept {
        const float d=(key&1)?-1.f:1.f;
        const float p=extent/32;
        const float gust=std::sin(t*5+float(key%11))*p*.71f;
        const Ink dark=glass?0xff202d49:0xff322445;
        const Ink top=glass?0xff32647a:0xff675076;
        const Ink shine=wet(0xffa1d5bd,0xff91dcdd);
        for(int i=0;i<9;i++){
            const float mid=x+(i<5?i:9-i)*p*d;
            bar(mid-p*2,y-(i+1)*p*3,mid+p*(i<2?3:1),y-i*p*3,dark);
        }
        const float center=x+3*p*d;
        for(int s=-1;s<=1;s+=2) {
            for(int j=0;j<5;j++) {
                const float ix=center+s*j*2.5f*p;
                const float iy=y-p*(16+j*2);
                bar(ix-p*2,iy-p*2,ix+p*2,iy+p,dark);
            }
        }
        for(int lobe=-1;lobe<=1;lobe++) {
            const float ax=center+(lobe*11)*p+gust;
            const float ay=y-(lobe==0?32.f:27.f+2.f*lobe*d)*p;
            const float wide=(lobe==0?12.f:9.f+(key%3))*p;
            bar(ax-wide,ay+3*p,ax+wide,ay+7*p,dark);
            bar(ax-wide*.83f,ay+p,ax+wide*.76f,ay+5*p,top);
            bar(ax-wide*.55f,ay,ax+wide*.53f,ay+p,shine);
            for(int j=-1;j<=1;j++){
                const float xx=ax+j*wide*.67f;
                const float yy=ay+p*(7+((key>>((j+1)*4))&3u));
                bar(xx-p,ay+6*p,xx+p*2,yy,dark);
                if(glass && j!=0) {
                    bar(xx,yy,xx+p,yy+4*p,0xd552819e);
                    bar(xx+gust-p,yy+4*p,xx+gust+p,yy+6*p,0xfff6d797);
                }
            }
        }
    }
    void shelf() noexcept {
        const float stride=std::max(16*u,w*.41f);
        const float drift=eye*.32f*u/stride+float(seed%73)*.008f;
        const int first=int(std::floor(drift));
        for(int i=-1;i<4;i++){
            const unsigned key=mix(unsigned(first+i)^seed^3391u);
            const float x=(first+i-drift)*stride;
            const float width=stride*(.61f+(key%5)*.072f);
            if(x+width+3*u<0||x>w+3*u)continue;
            const float lip=base-(1.16f+(key%9)*.26f)*u;
            const float line=std::max(1.f,u*.074f);
            if(key%5!=0) acacia(x+width*(.34f+(key%4)*.11f),lip,(3.1f+key%6*.36f)*u,key);
            // Stepped overhangs leave gaps to see the far edges. A thin
            // refraction splits into two colors where the face turns away.
            for(unsigned slice=0;slice<6;slice++){
                const float inc=(base+u-lip)/6;
                const float inset=width*.018f*slice;
                const float l=x+inset*(key%2?1.8f:.61f);
                const float r=x+width-inset;
                const float y=lip+inc*slice;
                const Ink shade=glass?(slice<1?0xab5c9ab6:0xbb385372):0x9a43385c;
                bar(l,y,r,y+inc,shade);
                wash(l+width*.29f-inset,y,l+.4f*width-inset,y+inc,0x657babb6,0x3981cbd6);
                bar(r-1.5f*line,y,r,y+inc,(key%2)?0xacc0c4de:0x9b9cdbeb);
            }
            bar(x,lip,x+width,lip+line,glass?0xfdb9f6ec:0xabb1b490);
            const float highlight=(.4f+.25f*std::sin(t*4+float(key%19)))*width;
            bar(x+highlight,lip-line,x+highlight+width*.13f,lip+2*line,wet(0x99c4ffff,0xd4e6f8ff));
            for(int cut=0;cut<5;cut++){
                const float left=x+width*(float((key>>(3*cut))&7)*.097f);
                const float top=lip+line*(1+cut);
                bar(left,top,left+width*.27f,top+line,(cut%2)?0x604e7088:0x6f92d3dd);
            }
        }
    }
    void fir(float x,float y,float size,unsigned key,bool far) noexcept {
        const float l=size*.05f;
        const float gust=std::sin(t*6+float(key%19))*l*.6f;
        const float lean=(key&1 ? -1.f : 1.f)*l;
        const Ink bough=far ? 0xb52b4c61 : 0xff162740;
        wash(x-l*.46f,y-size*.9f,x+l*.46f,y,0xfd20374d,0xee101e39);
        for(int j=0;j<6;j++){
            const float line=size*(.115f+j*.133f);
            const float mid=x+(lean+gust)*(1-line/size);
            const float span=(.61f+j*.59f)*l;
            const float height=y-size+line;
            bar(mid-.62f*span,height-l*1.8f,mid+.62f*span,height+l,bough);
            bar(mid-span,height-.2f*l,mid+span,height+l,bough);
            if(!far) {
                // The leeward tips hook down over the darker next whorl.
                bar(mid-span,height,mid-.72f*span,height+1.57f*l,bough);
                bar(mid+.47f*span,height-l*.12f,mid+span,height+l*.34f,0xde54938e);
                if(j==3 || j==4){
                    const float bead=mid+span*.92f;
                    bar(bead-l*.13f,height+l*.53f,bead+l*.13f,height+1.45f*l,0xffffbc6e);
                }
            }
        }
        if(!far){
            const float amber=x+gust*.23f;
            const float foot=y-size*.26f;
            for(int radius=3;radius>0;radius--) {
                const float m=l*(radius*.42f);
                bar(amber-m*.53f,foot-m,amber+m*.53f,foot+m,0x22ff964b);
                bar(amber-m,foot-m*.52f,amber+m,foot+m*.52f,0x17ff964b);
            }
            wash(amber-.16f*l,foot-.5f*l,amber+.17f*l,foot+.72f*l,0xffff8d42,0xffffe784);
        }
    }
    void woods() noexcept {
        for(int layer=0;layer<2;layer++) {
            const float stride=layer?std::max(w/8,4.8f*u):std::max(w/17,2.3f*u);
            const float drift=eye*(layer?.35f:.17f)*u/stride+float(seed%41)/41;
            const int start=int(std::floor(drift));
            for(int i=0;i<=(layer?9:18);i++) {
                const auto key=mix(seed^unsigned(start+i)^unsigned(layer));
                if(layer && key%5==0)continue;
                const float x=(start+i-drift+float(key%7)*.04f)*stride;
                const float ground=base-(layer?.8f:2.5f)*u;
                const float size=std::min(h*.33f,(layer?5.6f+float(key%8)*.64f:3.4f+float(key%8)*.31f)*u);
                fir(x,ground,size,key,!layer);
            }
            const float ground=base-(layer?.8f:2.5f)*u;
            wash(0,ground,w,h,0xff23344b,0xff151b30);
            const auto mist=layer ? 0x87cb9c82 : 0x9e80b3ae;
            wash(0,ground-u*(3.2f+std::sin(t*2+layer)*.47f),w,ground,0x00659fa3,mist);
            wash(0,ground,w,ground+u*1.4f,mist,0x006c6e7e);
        }
    }
    void grassland() noexcept {
        // Three different wind fronts cross a broad copper hill.
        const float stride=std::max(w/72,u*.42f);
        const float drift=eye*.26f*u/stride;
        const int first=int(std::floor(drift));
        for(int i=0;i<74;i++){
            const float x=(first+i-drift)*stride;
            const auto key=mix(unsigned(first+i)^seed);
            const float phase=(first+i)*.13f+float(seed%31);
            const float crest=base-u*(2.f+std::sin(phase*.68f)*.79f);
            wash(x,crest,(first+i+1-drift)*stride,base+2*u,0xff705059,0xff342c47);
            const float gust=.4f+.37f*std::sin(phase-t*5);
            const float top=crest-u*(.31f+key%5*.11f);
            const float tilt=stride*gust;
            bar(x,top,x+stride*.4f,crest,0xffa36d51);
            const float brush=crest+u*(.25f+key%6*.12f);
            if((first+i)%3==0)bar(x+tilt,brush,x+tilt+.6f*stride,brush+.14f*u,0x61e08254);
            bar(x+tilt*.48f,top-u*.26f,x+tilt+stride*.41f,top+.05f*u,0xffcd8854);
            bar(x+tilt,top-u*.32f,x+tilt+stride*.42f,top-u*.21f,0xffffd68a);
        }
        const float group=std::max(w*.42f,14*u);
        const float offset=eye*.39f*u/group+float(seed%31)*.033f;
        const int start=int(std::floor(offset));
        for(int i=0;i<4;i++){
            const auto key=mix(unsigned(start+i)^seed);
            const float foot=(start+i-offset+.28f)*group;
            const float size=(5.4f+key%7*.68f)*u;
            const float gust=(.18f+.065f*std::sin(t*5+float(key%11)))*size;
            for(int j=0;j<16;j++) {
                const float f=j/16.f;
                const float mid=foot+gust*f*f;
                const float y=base-(j+1)*size/16;
                const float leaf=std::min(1.f-f,f-.22f)*.4f*size;
                bar(mid-u*.23f,y,mid+u*.14f,y+size/16,0xff39273e);
                if(leaf>0) {
                    const float left=mid-leaf*((j%4==3)?.78f:.54f);
                    bar(left,y,mid+leaf,y+size/16,0xff763943);
                    if(j%3==1)bar(left,y,left+u*.19f,y+size/16,0xff9a4d37);
                    bar(mid-.09f*u,y,mid+.11f*u,y+size/16,0x8429183f);
                    bar(mid+leaf*.65f,y,mid+leaf+u*.22f,y+size/16,j%3==0?0xffffac53:0xffd9733d);
                }
            }
        }
        // A descending bank can expose both sides of the distant ground line.
        // End the mist on the same colour as the shadow below it.
        constexpr Ink shadow=0xff39283d;
        wash(0,base-1.8f*u,w,base,0x006b474a,shadow);
        bar(0,base,w,h,shadow);
    }
    // Two narrow banks of scattered light in the middle distance.
    // The integer band, tint and wind phase survive a camera reversal.
    void vapor(unsigned style) noexcept {
        if(!haze || style>=9)return;
        group([&] {
            const float span=std::max(w*.24f,u*10.f);
            const float shift=eye*.135f*u/span-.072f*std::sin(2*t);
            const int first=int(std::floor(shift));
            const auto tone=wet(haze,blend(haze,0x00adcaeb,.58f));
            for(int i=-1;i<=5;i++) {
                const unsigned key=mix(seed^unsigned(first+i));
                const float phase=2*t+float(key%23);
                // Shared endpoints seal one-pixel cracks under a fractional
                // camera. Move the bank as a whole while its depth breathes.
                const float left=(first+i-shift)*span;
                const float right=(first+i+1-shift)*span;
                const float y=base-u*(2.58f+(key%5)*.067f+.13f*std::cos(phase));
                const float depth=u*(.94f+.04f*(key%7)+.34f*storm);
                const Ink crown=tone|(Ink(26+storm*16)<<24);
                wash(left,y-depth,right,y,tone,crown);
                wash(left,y,right,y+depth*.64f,crown,tone);
            }
        });
    }
    void sea(bool trench) noexcept {
        // Sun shafts and headlands recede behind the real coast. The low
        // reflective plane is distant scenery, never the local water level.
        const float water=std::clamp(base-u*2.45f,.1f*h,.77f*h);
        if(!trench) {
            // An aurora flowing counter to the high cloud deck.
            const float stride=w/82;
            for(int i=0;i<82;i++) {
                const float arc=std::sin(i*.066f+t*2)*.085f;
                const float wave=std::sin(i*.171f-t*3)*.026f;
                const float crest=water*(.35f+arc+wave);
                const float high=water*(.19f+.085f*std::cos(i*.57f+t*2));
                wash(i*stride,crest-high,(i+1)*stride,crest,0x004faadc,0x656efad2);
                wash(i*stride,crest,(i+1)*stride,crest+u*1.26f,0x656efad2,0x00dab6e6);
            }
        }
        wash(0,water,w,h,trench?0xff284968:0xff276d86,trench?0xff0d142e:0xff161c3a);
        // Luminous, broken reflection beneath the shared celestial disc.
        // Reserve the full ribbon or omit it under pressure.
        if(haze)group([&] {
            const float width=std::min(u*3.7f,w*.18f);
            const Ink reflection=blend(haze,lit(0x009ed9ee,0x00ffe7ac),.8f);
            for(unsigned i=0;i<12;i++) {
                const float v=(i+.5f)/12;
                const float phase=t*4+float(i)*2.7f;
                const float mid=w*.64f+width*v*.29f*std::sin(phase);
                const float radius=width*(.47f-.32f*v+.07f*std::cos(phase));
                const float y=water+v*v*std::min(h-water,u*5.2f);
                const Ink alpha=Ink((1.f-v)*(102-63*storm));
                bar(mid-radius,y,mid+radius,y+std::max(1.f,.075f*u),reflection|(alpha<<24));
            }
        });
        // Refract the existing twelve slices per shaft, with no extra
        // draw records. Direct light narrows when the cloud bank closes.
        const Ink caustic=haze ? wet(lit(0x0069a4d8,0x0096edda),0x006896c4) : 0x0073d3e3;
        for(int i=0;i<5;i++) {
            const float shift=float(i)/5+std::sin(t*2+i)*.026f;
            const float x=shift*w;
            const float wide=std::min(w*.14f,u*(1.6f+i%3));
            const float focus=haze ? (1.f-.34f*storm)*(.86f+.12f*std::sin(t*5+i)) : 1.f;
            const float refraction=haze ? .046f*std::sin(t*3+i) : 0.f;
            for(int j=0;j<12;j++){
                const float l=x+u*(.11f+refraction)*j;
                const float dy=(h-water)/12;
                const unsigned a=unsigned(24-2*j);
                wash(l,water+j*dy,l+wide*focus,water+(j+1)*dy,
                     (a<<24)|caustic,((a-2)<<24)|caustic);
            }
        }
        const float jump=std::max(w*.35f,11.f*u);
        const float shift=eye*.164f*u/jump;
        const int first=int(std::floor(shift));
        for(int i=-1;i<4;i++){
            const auto key=mix(seed^unsigned(first+i));
            const float x=(first+i-shift)*jump;
            if(trench) {
                // Eroded arch. Its dark undersides end well inside the haze.
                const float radius=jump*(.27f+.026f*(key%6));
                const int gap=int(key%3)-1;
                const bool broken=(first+i)%2!=0;
                const float foot=water-u*(1.2f+key%5*.6f);
                for(int j=-10;j<=10;j++) {
                    if(broken && std::abs(j-gap)<4)continue;
                    const float dx=j/11.f;
                    const float top=foot-radius*.63f*std::sqrt(1-dx*dx);
                    const float left=x+dx*radius;
                    const float right=left+radius/11.f;
                    wash(left,top,right,top+u*.93f,0xff465578,0xff162541);
                    if(std::abs(j)>=8)wash(left,top+u*.9f,right,h,0xfb18243c,0x00151c35);
                    if((j+11)%5==0)bar(left,top,right,top+u*.08f,0xff72c1c8);
                    const float edge=std::max(1.f,.075f*u);
                    if(j%4==0) {
                        bar(left,top+edge,left+edge,top+u*.93f,0xff181d34);
                        const float end=top+(2.f+((key>>(10+j))&3u)*.37f)*u;
                        wash(left,top+u*.93f,left+edge,end,0x98488c9b,0x57325474);
                        bar(left-edge,end,left+edge,end+edge*2,0x9d8fdfd6);
                    }
                    if(j%3==1)bar(left,top-.25f*u,right,top,0xd92d3558);
                }
            } else {
                if((first+i)%2) {
                    // Bleached fan coral, before the next wreck rib.
                    const float scale=u*(.72f+.107f*(key%7));
                    for(int fan=-3;fan<=3;fan++){
                        const int end=3+int((key>>(fan+3))&3u);
                        for(int step=0;step<end;step++){
                            const float l=x+fan*scale*(.16f+step*.126f);
                            const float y=water-step*.51f*scale;
                            const Ink branch=step+1==end ? 0xffa6e6cf : 0xff325778;
                            bar(l,y-.51f*scale,l+.46f*scale,y,branch);
                            if(step%2==1)bar(l,y-.64f*scale,l+.15f*scale,y,0xff6aa9a6);
                        }
                    }
                    continue;
                }
                // One snapped mast and a single tattered triangular sail.
                for(int j=-4;j<=4;j++) {
                    const float l=x+j*.85f*u;
                    const float top=water-u*(.72f+std::abs(j)*.39f+((key>>(j+4))&3u)*.19f);
                    bar(l,top,l+u*.21f,water,0xff304560);
                    bar(l,top,l+u*.24f,top+u*.16f,0xff90dacf);
                    bar(l,water-(.41f+std::abs(j)*.15f)*u,l+.86f*u,water,0xff25334e);
                }
                bar(x-u,water-u*5.5f,x-u*.72f,water,0xff2c4363);
                for(int j=0;j<11;j++){
                    const float y=water-(5.4f-j*.31f)*u;
                    const float end=x+u*(-.36f+j*.25f);
                    const float tear=j%4==0?.62f*u:0.f;
                    bar(x-u*.69f,y,end-tear,y+u*.31f,0xb5d5cab4);
                    bar(end-.16f*u-tear,y,end-tear,y+u*.31f,0xd9f8e8bd);
                }
            }
        }
        for(unsigned i=0;i<68;i++){
            const auto key=mix(i^seed);
            const float v=float(key%1001)/1001;
            const float x=w*(float((key>>12)%1024)/1024.f)+u*std::sin(t*3+v*4);
            const float y=water+v*v*std::min(h*.32f,8*u);
            bar(x,y,x+u*(.46f+key%7*.41f),y+std::max(1.f,u*.069f),trench?0x5ea1bada:0x949defe7);
        }
    }
    void city() noexcept {
        const float stride=std::max(w*.42f,16*u);
        const float drift=eye*.19f*u/stride+float(seed%41)/41;
        const int first=int(std::floor(drift));
        for(int i=-1;i<4;i++) {
            const unsigned key=mix(seed^unsigned(first+i));
            const float x=(first+i-drift)*stride;
            const float y=base-u*(1.9f+key%8*.7f);
            const float d=std::min(u,stride/18);
            if(x+7*d<0 || x-7*d>w)continue;
            for(int j=-6;j<=6;j++) {
                const float height=(1.8f+.67f*((key>>(j+6))&3u))*d;
                const float l=x+j*d;
                wash(l,y-height,l+d,y,0xff614875,0xff352d55);
                bar(l-d*.08f,y-height,l+1.08f*d,y-height+.15f*d,0xffac7782);
                bar(l+.3f*d,y-height+.55f*d,l+.55f*d,y-height+.97f*d,0xffffbc76);
                const float fall=(6-std::abs(j))*.44f*d;
                wash(l,y,l+d,y+d+fall,0xff242242,0xff57436a);
                if(j%3==0)wash(l+.15f*d,y+fall,l+.24f*d,y+fall+5*d,0xff895f6c,0x00251c38);
            }
            if((first+i)%2) {
                // A narrow observatory with baffled side wings stands between belfries.
                for(int side=-1;side<=1;side+=2) for(int j=0;j<8;j++) {
                    const float tip=x+side*(2.5f+.54f*j)*d;
                    const float roof=y-(4.6f+.32f*j)*d;
                    bar(tip-.36f*d,roof,tip+.36f*d,roof+1.2f*d,0xff8f5270);
                    bar(tip-.36f*d,roof,tip+.36f*d,roof+.13f*d,0xffffcb75);
                }
                const float peak=y-(8.2f+.65f*(key%4))*d;
                for(int j=0;j<11;j++){
                    const float radius=d*(.15f+j*.19f);
                    const float top=peak+.49f*d*j;
                    bar(x-radius,top,x+radius,top+.49f*d,0xff6b4971);
                    bar(x-radius,top,x-radius+.18f*d,top+.49f*d,0xffce8159);
                }
                bar(x-1.68f*d,peak+5.32f*d,x+1.68f*d,y-d,0xff422b55);
                for(int j=-1;j<=1;j++)bar(x+j*d-.17f*d,peak+5.62f*d,x+j*d+.17f*d,peak+6.59f*d,0xfff5a96b);
                continue;
            }
            // The bell hangs free against the sky. Never mark a false lift on
            // the playable plane, which keeps its own native interaction cue.
            const float crown=y-8*d;
            for(int side=-1;side<=1;side+=2){
                const float px=x+side*1.62f*d;
                bar(px-.25f*d,crown,px+.25f*d,y,0xff382c54);
                bar(px-.35f*d,crown,px+.33f*d,crown+.18f*d,0xffffb675);
            }
            for(int j=0;j<8;j++){
                const float span=d*(2.5f-.29f*j);
                const float top=crown-d*.34f*j;
                bar(x-span,top,x+span,top+d*.34f,0xff594367);
                bar(x-span,top,x-span+.19f*d,top+.34f*d,0xffeba166);
            }
            const float swing=std::sin(t*4+float(key%23))*d*.18f;
            bar(x-.11f*d,crown,x+.11f*d,crown+1.11f*d,0xff46384f);
            for(int j=0;j<8;j++){
                const float span=d*(.47f+.012f*j*j);
                const float top=crown+d*(1+j*.26f);
                const float center=x+swing*j*.13f;
                bar(center-span,top,center+span,top+.26f*d,0xffc47c53);
                bar(center-span,top,center-span+.18f*d,top+.26f*d,0xffffd98b);
            }
            bar(x+swing-.18f*d,crown+3.f*d,x+swing+.18f*d,crown+3.51f*d,0xfff6af5f);
        }
        wash(0,base-u,w,h,0x00f2ac9e,0xd57a628b);
    }
    void draw(unsigned style) noexcept {
        moon();
        wind();
        if(style==7 || style==8) {
            sea(style==7);
            return;
        }
        if(style==18) {
            city();
            return;
        }
        ridge();
        if(style==2) grassland();
        else if(style==3) woods();
        else {
            if(glass)spires();
            wash(0,base-u*(5.3f+.43f*std::sin(t*2)),w,base,0x0085a6c6,glass?0xb3a3dee2:0x918c719b);
            shelf();
            wash(0,base-2.4f*u,w,base+u,0x00224764,0xf12f3855);
            bar(0,base+u,w,h,0xff2f3855);
        }
        for(unsigned i=0;i<25;i++){
            const auto key=mix(seed^i);
            const float px=std::max(1.f,u*.063f);
            const float dx=float(key%1009)/1009.f+t*.15915494f-eye*.48f*u/w;
            const float x=w*(dx-std::floor(dx));
            const float y=base-u*(.69f+.16f*(key%35)+.39f*std::sin(t*6+float(i)));
            bar(x,y,x+(3-2*storm)*px,y+px,wet(0x9affddb7,0xa5d3fbf7));
        }
    }
};
} // namespace vitrial

template<class Q> unsigned drawVitrial(const Q& q,Q* dst,unsigned room,float width,float height,
                                      karst::Exposure field={},VistaStats* stats=nullptr) noexcept {
    if(stats)*stats={};
    const float data[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.tr,q.bg,q.ba,width,height};
    for(float f:data) if(!std::isfinite(f)||std::abs(f)>20000000.f)return 0;
    if(!dst||q.flags!=kVistaCommand||q.ba!=1||room<kVistaBudget||
       width<1||height<1||q.x1<1||q.x1>2048||q.y0<=0||q.y1<0||q.y1>=1440||
       q.bg<0||q.bg>=1||q.u0<0||q.u0>1||(q.v0!=0&&q.v0!=1)||std::floor(q.u1)!=q.u1 ||
       q.u1<0 || q.u1>20 || q.u1==6 ||
       q.v1<0||q.v1>65535||std::floor(q.v1)!=q.v1)return 0;
    // The extension is private to command 11. Classic commands leave bb
    // zero and retain their exact binary weather and daylight response.
    const unsigned seam=blight_sky::read(q.bb);
    if(q.bb!=0.f && q.bb!=1.f && !seam)return 0;
    if(seam && q.u1>15.f)return 0;
    const bool extended=q.bb==1.f || seam;
    if(extended) {
        for(float value:{q.tg,q.tb,q.ta,q.br})
            if(!std::isfinite(value) || value<0.f || value>1.f)return 0;
    }
    // Keep the parallax plane legible on cover, tablet and unfolded views.
    const float unit=std::min({q.x1,height*.038f,width*.059f});
    vitrial::Sky<Q> view{dst,width,height,q.x0,std::min(q.y0,height*.91f),unit,
        q.y1*.00436332313f,q.u0,unsigned(q.v1),extended?q.br:q.v0,q.u1==1};
    view.sun=q.u0<.36f?0.f:1.f;
    if(extended) {
        const float f=std::clamp((q.u0-.24f)/.24f,0.f,1.f);
        view.sun=f*f*(3.f-2.f*f);
        if(q.tg+q.tb+q.ta>0.f) {
            using vitrial::Ink;
            const Ink light=(Ink(q.tg*255+.5f)<<16)|(Ink(q.tb*255+.5f)<<8)|Ink(q.ta*255+.5f);
            view.haze=vitrial::blend(light,view.lit(0x0095bde7,0x00ffe1bd),.58f);
        }
    }
    // Inverse coverage in the reserved word 13. A legacy command is fully opaque.
    view.opacity=1.f-q.bg;
    const auto style=unsigned(q.u1);
    view.region=style;
    view.seam=seam;
    view.limit=std::min(room,kVistaMaximum);
    view.quality=view.limit>=8192 ? 4 : view.limit>=4096 ? 3 : view.limit>=2048 ? 2 : view.limit>=1600 ? 1 : 0;
    // Style zero with BW is a decor-only record above Lanternfen's
    // resident atlas. Never replay the sun, terrain or vegetation there.
    if(seam && style==0) {
        blight_sky::draw(view,seam);
        if(stats)*stats={view.count+view.dropped+view.deferred+view.culled,view.count,
                         view.dropped,view.deferred,view.culled};
        return view.count;
    }
    if(style>=9 && style<=15) {
        underways::draw(view,style,q.tr);
        if(seam)blight_sky::draw(view,seam);
    }
    else if(style==4) summits::peaks(view);
    else if(style==5) summits::mesa(view);
    else if(style==16 || style==17) summits::floating(view,style==16,q.tr);
    else if(style==19) summits::storm(view);
    else if(style==20) summits::frontier(view,q.tr);
    else view.draw(style);
    view.vapor(style);
    if(view.limit>view.count)
        karst::galleries(view,vitrial::mix,field,q.x1,style,view.limit-1u-view.count,view.quality!=0);
    if(view.quality)horizon::nearby(view,q.tr);
    if(stats)*stats={view.count+view.dropped+view.deferred+view.culled,view.count,
                     view.dropped,view.deferred,view.culled};
    return view.count;
}
} // namespace eidolith::lumen
