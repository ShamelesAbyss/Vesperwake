// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>

namespace eidolith::lumen::karst {
constexpr unsigned kLimit=292;

// Only the top bit of the light field is needed. No terrain words, ore
// visibility, actor IDs, world queries or retained references.
struct Exposure {
    const uint8_t* levels=nullptr;
    std::size_t count=0;
    int cols=0,rows=0;
    float x=0,y=0;
};

// The compositor floors both ends of each tile. Use its same pixel
// boundaries, even under a fractional camera. The high bit is monotonic
// down a column. A column without a supplied depth stays entirely clear.
struct Roof {
    std::array<float,129> cuts{};
    std::array<float,128> deep{};
    int columns=0;
    float reciprocal=0;

    bool project(const Exposure& field,float unit,float h) noexcept {
        if (!field.levels || field.cols<1 || field.cols>128 || field.rows<1 || field.rows>128 ||
            field.count<std::size_t(field.cols*field.rows) ||
            !std::isfinite(field.x) || !std::isfinite(field.y) ||
            std::abs(field.x)>20000000.f || std::abs(field.y)>20000000.f) return false;
        columns=field.cols;
        reciprocal=1.f/unit;
        bool any=false;
        for (int c=0;c<columns;++c) {
            cuts[c]=std::floor(field.x+c*unit);
            int low=0,high=field.rows;
            while(low<high) {
                const int mid=(low+high)/2;
                if(field.levels[mid*columns+c]&0x80u) high=mid;
                else low=mid+1;
            }
            deep[c]=low==field.rows ? h : std::floor(field.y+low*unit);
            any|=deep[c]<h;
        }
        cuts[columns]=std::floor(field.x+columns*unit);
        return any;
    }

    float below(float left,float right,float h) const noexcept {
        if(!columns || left<cuts[0] || left>=cuts[columns] || right>cuts[columns])return h;
        // All columns have the same unrounded width. Estimate directly,
        // correcting against the exact snapped cuts at fractional pitches
        // and near distant coordinates where the float may lose a pixel.
        int first=std::min(int((left-cuts[0])*reciprocal),columns-1);
        while(first>0 && left<cuts[first])--first;
        while(first+1<columns && cuts[first+1]<=left)++first;
        float result=deep[first];
        for(int c=first+1;c<columns && cuts[c]<right;++c)
            result=std::max(result,deep[c]);
        return result;
    }
};

// Split, backlit rock buttresses and hanging root fans below the surface
// skyline. Every stroke goes into the existing panorama, before trees,
// visitors and terrain. The natural cut and any newly dug holes are the
// only stencil. A real light and a lit actor still render over this plane.
template<class Scene,class Hash>
void galleries(Scene& sky,Hash hash,const Exposure& field,float u,
               unsigned region,unsigned spare,bool expanded=false) noexcept {
    if (region>5 || spare<16) return;
    Roof roof;
    if(!roof.project(field,u,sky.h))return;
    // Keep the legacy 292 cap on the base tier. Larger views use the
    // actual remaining allowance, still bounded by the same geometry.
    const auto end=sky.count+(expanded ? spare : std::min(kLimit,spare));
    bool admitted=true;
    const bool copper=region==2 || region==5;
    const bool frost=region==1 || region==4;
    const unsigned haze=copper ? 0xbea47775 : frost ? 0xbe8ca4cb : 0xce619faa;
    const unsigned blue=copper ? 0xd3664659 : frost ? 0xd35f6499 : 0xd344627e;
    const unsigned lip=copper ? 0xb8b68075 : frost ? 0xb888b4d8 : 0xb876a4ad;
    const unsigned spore=copper ? 0xc2ffb576 : frost ? 0xc2d0dbff : 0xc2a8e5c4;
    // A stroke crossing two surface heights starts below both. A missing
    // edge may trim the background but can never put a root in the sky.
    auto wash=[&](float l,float y,float r,float b,unsigned ink,unsigned shade) {
        l=std::max(std::floor(l),0.f);
        r=std::min(std::floor(r),sky.w);
        if(l>=r) {++sky.culled;return;}
        const float top=std::max(y,roof.below(l,r,sky.h));
        if(admitted && sky.count<end) {
            sky.wash(l,top,r,b,ink,shade);
            return;
        }
        if(top>=sky.h || b<1 || std::floor(top)>=std::floor(b))++sky.culled;
        else ++sky.deferred;
    };
    auto grade=[&](float x) {
        // Interpolate adjacent grades so a one-tile step doesn't snap
        // the far shafts while panning. The final clipping remains exact.
        const float visible=std::clamp(x,0.f,sky.w-1.f);
        const int a=int(std::clamp((visible-field.x)/u-.5f,0.f,float(roof.columns-1)));
        const int b=std::min(roof.columns-1,a+1);
        const float mid=(roof.cuts[a]+roof.cuts[a+1])*.5f;
        const float ratio=std::clamp((visible-mid)/u,0.f,1.f);
        return roof.deep[a]+(roof.deep[b]-roof.deep[a])*ratio;
    };
    // Index each plane by the world coordinate under the camera. The
    // surface datum of the player and the clipped screen row are never
    // seeds for the silhouettes. Reduced motion fixes the supplied time.
    auto plane=[&](float period,float gain,unsigned salt,auto&& draw) {
        const float travel=sky.eye*gain;
        const int first=int(std::floor((travel-sky.w/(2*u))/period));
        for(int i=-1;i<=9;++i) {
            const int j=first+i;
            const unsigned key=hash(unsigned(j)*0x8da6b343u ^ sky.seed ^ salt);
            const float x=sky.w*.5f+((j+.12f+.035f*(key%11))*period-travel)*u;
            const float span=period*u;
            if(x+span<0 || x-span>sky.w) continue;
            admitted=true;
            draw(x,span,grade(x),key);
        }
    };
    const float spacing=std::max(7.5f,sky.w/(u*5.2f));
    // A diffuse, two-sided bank of mineral haze falls away into the
    // void. No hard stop at the end of a light shaft.
    const float mid=grade(sky.w*.5f)+5.9f*u;
    wash(0,mid-5.8f*u,sky.w,mid,0x007187af,haze);
    wash(0,mid,sky.w,mid+5.9f*u,haze,0x00213a57);

    // Uneven ridges of distant flowstone. Each spur gathers around
    // a peak with a broken shoulder and runs out in the low mist.
    // Place the far contours and entire main buttresses before spending
    // unused capacity on small highlights. Wide screens keep a horizon
    // all the way across, even under a dense canopy.
    const int teeth=spare<48 ? 3 : spare<135 ? 6 : 10;
    plane(spacing*.80f,.37f,0x23677u,[&](float x,float span,float y,unsigned k){
        const float base=y+u*(5.7f+.17f*(k%7));
        const float step=span/teeth;
        const int peak=1+int((k>>5)%(teeth-2));
        for(int i=0;i<teeth;++i){
            const float tilt=float(std::abs(i-peak))/teeth;
            const float high=std::max(0.f,1.f-tilt*3);
            const float bend=float((k>>((3*i)%28))&7u)*.058f;
            const float left=x+step*(i-teeth*.5f);
            const float top=base-u*(high*high*(1.3f+.19f*(k%8))+bend);
            wash(left,top,left+step,base+u*5,0xd4334267,0x0d16172e);
        }
        {
            admitted=spare>=164;
            const float beam=x+span*.31f;
            const float line=base-u*1.5f;
            wash(beam-.43f*u,y,beam+.42f*u,line,0x007ecade,lip);
            wash(beam-.43f*u,line,beam+.42f*u,base+u,lip,0x007ecade);
            wash(beam-.12f*u,y,beam+.05f*u,line,0x007ecade,spore);
            wash(beam-.12f*u,line,beam+.05f*u,base,spore,0x007ecade);
        }
    });

    // Fluted pillars open into unequal, overhanging shoulders. Some
    // spurs extend down to the foot and others end in a sharp fang.
    auto piers=[&](bool finish) {
        plane(spacing,.68f,0x51347u,[&](float x,float span,float y,unsigned k){
            const float foot=y+u*(5.4f+.19f*(k%10));
            const float d=(k&1u) ? -1.f : 1.f;
            const float radius=span*(.06f+.009f*((k>>3)%5));
            const float lean=d*u*(.22f+.15f*((k>>5)%4));
            const float extent=(foot-y)*(.76f+float((k>>8)%5)*.051f);
            admitted=spare>=90 && sky.count+(finish ? 5u : 8u)<=end;
            if(!finish && k%3u)
                wash(x-radius*.71f,y,x+radius,foot+u*6,0xff272642,0x00353c58);
            for(int i=finish ? 2 : 0;i<7;++i){
                const float f=i/7.f;
                const float arc=(1.f-f)*(1.f-f);
                const float half=(.007f+.83f*(1.f-f))*radius+span*.46f*arc;
                const float left=x-half+f*lean-u*.075f*((k>>(i+4))&3u);
                const float right=x+half+f*lean;
                const float top=y+i*extent/7;
                const float bot=y+(i+1)*extent/7;
                if(finish) wash(left,top,left+half*.48f,bot,0xb52a304d,blue);
                else wash(left,top,right,bot,0xfd201b36,0xf6252141);
            }
            if(finish)return;
            admitted=admitted && spare>=138 && sky.count+6<=end;
            wash(x-radius*2.34f-lean,foot+2.4f*u,x+radius*2.34f-lean,foot+8*u,0xee1d1e33,0x00252542);
            for(int i=0;i<5;++i) {
                const float mid=x-lean*i*.43f;
                const float half=radius*(.27f+.47f*i);
                const float top=foot+u*.48f*i;
                wash(mid-half,top,mid+half,top+.5f*u,0xe129304d,0xf017162c);
            }
        });
    };
    piers(false);
    piers(true);
    // Narrow calcite teeth and a few twisting rootlets hang from the
    // near rim. A moving drop remains dimmer than a collectible glint.
    plane(spacing*.85f,.91f,0x2398bu,[&](float x,float span,float y,unsigned k){
        admitted=spare>=90 && sky.count+14<=end;
        const float drop=y+u*(2.7f+float(k%9)*.25f);
        const float kink=(k&1u) ? .14f*u : -.14f*u;
        const unsigned root=frost ? 0xe42f3860 : 0xe439293d;
        for(int i=0;i<4;++i) {
            const float at=x+span*(.038f*((k>>(4*i))&7u)-.16f);
            const float length=(drop-y)*(.58f+.059f*((k>>(3*i))&7u));
            const float half=u*(.055f+.025f*i);
            wash(at-half,y,at+half,y+length*.74f,0xe012152a,root);
            wash(at+half*.4f,y+.74f*length,at+half,y+length,root,blue);
        }
        const float head=drop+u*.46f;
        wash(x,y,x+.12f*u,drop,0xdb20192c,0xdb34243c);
        wash(x+kink,drop,x+kink+.13f*u,head,0xdb34243c,lip);
        const float phase=(sky.t*3+float(k%31))*.15915494f;
        const float drip=phase-std::floor(phase);
        const float line=head+drip*drip*u*2.15f;
        wash(x+kink,line,x+kink+.083f*u,line+.15f*u,spore,0x66a6d9ca);
        for(int i=0;i<3;++i){
            const float dx=x+span*(.13f+i*.09f);
            const float dy=head+u*(.17f*i+.34f*std::sin(sky.t*2+float((k+i)%31)));
            wash(dx,dy,dx+.073f*u,dy+.07f*u,lip,spore);
        }
    });
}
} // namespace eidolith::lumen::karst
