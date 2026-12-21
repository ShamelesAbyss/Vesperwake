// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace eidolith::lumen {
// Scene-only selector. All expanded instances are ordinary solids/gradients.
// The immutable camera, weather and time come from the currently displayed field.
constexpr unsigned kVistaCommand=11;
constexpr unsigned kVistaBudget=800;
namespace vitrial {
using Ink=std::uint32_t;
inline unsigned mix(unsigned n) noexcept {
    n^=n>>16; n*=0x7feb352du; n^=n>>15; n*=0x846ca68bu;
    return n^(n>>16);
}
inline float channel(Ink c,unsigned shift) noexcept { return ((c>>shift)&255u)/255.f; }

// A low mist shelf carries the silhouette in front of the distant ribs. Every
// object is placed in its own parallax plane, never on a guessed walkable tile.
template<class Q> struct Sky {
    Q* dst;
    float w,h,eye,base,u,t,day;
    unsigned seed;
    bool rain,glass;
    unsigned count=0;
    void wash(float l,float top,float r,float bottom,Ink a,Ink b) noexcept {
        if(l>=w || top>=h || r<=0 || bottom<=0 || count>=kVistaBudget)return;
        l=std::floor(l); top=std::floor(top); r=std::floor(r); bottom=std::floor(bottom);
        if(r<=l || bottom<=top || r<=0 || bottom<=0)return;
        dst[count++]={l,top,r,bottom,0,0,0,0,
            channel(a,16),channel(a,8),channel(a,0),channel(a,24),
            channel(b,16),channel(b,8),channel(b,0),channel(b,24),0u};
    }
    void bar(float l,float top,float r,float bottom,Ink c) noexcept {
        wash(l,top,r,bottom,c,c);
    }
    void moon() noexcept {
        // A circular body split by thin refracting layers. The rim changes
        // register across each break but its two ends always meet the limb.
        const float rad=std::min({u*2.42f,h*.087f,w*.15f});
        const float x=w*(glass?.685f:.62f);
        const float y=std::min(h*.295f,base-std::min(h*.298f,u*10.5f));
        const float unit=rad/16;
        const Ink light=glass ? (rain?0xfff2ebdc:0xfffff3d2) : 0xffffcf95;
        const Ink ice=glass ? (rain?0xffabd9ef:day<.36f?0xfff5c3cd:0xffbae7ee) : 0xffe39893;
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
                 rain?0x356391b5:0x35ffd2cb,0x00e9d5f8);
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
            wash(left,peak,left+stride,base+u,rain?0x9d344465:0x93414678,glass?0x137beddc:0x236e405e);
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
                bar(l,y0,l+shine,y1,(rain && i%4==1)?0xf4f3f5ff:0xc58fe4f4);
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
        const Ink shine=rain?0xff91dcdd:0xffa1d5bd;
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
            bar(x+highlight,lip-line,x+highlight+width*.13f,lip+2*line,rain?0xd4e6f8ff:0x99c4ffff);
            for(int cut=0;cut<5;cut++){
                const float left=x+width*(float((key>>(3*cut))&7)*.097f);
                const float top=lip+line*(1+cut);
                bar(left,top,left+width*.27f,top+line,(cut%2)?0x604e7088:0x6f92d3dd);
            }
        }
    }
    void draw() noexcept {
        moon();
        wind();
        ridge();
        if(glass)spires();
        wash(0,base-u*(5.3f+.43f*std::sin(t*2)),w,base,0x0085a6c6,glass?0xb3a3dee2:0x918c719b);
        shelf();
        wash(0,base-2.4f*u,w,base+u,0x00224764,0xf12f3855);
        bar(0,base+u,w,h,0xff2f3855);
        for(unsigned i=0;i<25;i++){
            const auto key=mix(seed^i);
            const float px=std::max(1.f,u*.063f);
            const float dx=float(key%1009)/1009.f+t*.15915494f-eye*.48f*u/w;
            const float x=w*(dx-std::floor(dx));
            const float y=base-u*(.69f+.16f*(key%35)+.39f*std::sin(t*6+float(i)));
            bar(x,y,x+(rain?px:3*px),y+px,rain?0xa5d3fbf7:0x9affddb7);
        }
    }
};
} // namespace vitrial

template<class Q> unsigned drawVitrial(const Q& q,Q* dst,unsigned room,float width,float height) noexcept {
    const float data[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.ba,width,height};
    for(float f:data) if(!std::isfinite(f)||std::abs(f)>20000000.f)return 0;
    if(!dst||q.flags!=kVistaCommand||q.ba!=1||room<kVistaBudget||
       width<1||height<1||q.x1<1||q.x1>2048||q.y0<=0||q.y1<0||q.y1>=1440||
       q.u0<0||q.u0>1||(q.v0!=0&&q.v0!=1)||(q.u1!=0&&q.u1!=1)||
       q.v1<0||q.v1>65535||std::floor(q.v1)!=q.v1)return 0;
    // Keep the parallax plane legible on cover, tablet and unfolded views.
    const float unit=std::min({q.x1,height*.038f,width*.059f});
    vitrial::Sky<Q> view{dst,width,height,q.x0,std::min(q.y0,height*.91f),unit,
        q.y1*.00436332313f,q.u0,unsigned(q.v1),q.v0==1,q.u1==1};
    view.draw();
    return view.count;
}
} // namespace eidolith::lumen
