// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_summits.hpp"

namespace eidolith::lumen::cellars {
using Ink=std::uint32_t;
inline Ink tint(Ink c,unsigned a) noexcept {return (c&0xffffffu)|(a<<24);}

// A ruined district beyond the playable rock. All measures are on a single
// parallax plane. A district never looks up terrain, vaults or player skills.
template<class S> struct District {
    S& s;
    float x,y,d;
    unsigned key;
    bool ruin;
    Ink dark,body,rim,light;
    void slab(float l,float top,float r,float foot,Ink a) const noexcept {
        s.bar(x+l*d,std::max(0.f,y-top*d),x+r*d,y-foot*d,a);
    }
    void gleam(float l,float top,float r,float foot,Ink a,Ink b) const noexcept {
        s.wash(x+l*d,y-top*d,x+r*d,y-foot*d,a,b);
    }
    void chain(float mid,float foot) const noexcept {
        const float h=y/d;
        slab(mid-.07f,h,mid+.07f,foot,dark);
        if(s.quality<2)return;
        for(int k=0;k<12;++k) {
            const float top=foot+.5f+k*.81f;
            slab(mid-.17f,top,mid+.17f,top-.22f,body);
        }
    }
    // Rootlands: stilted seed cellars suspended between ancient roots.
    // Sporewood: hanging fermentation stills with siphons and luminous glass.
    void nursery(bool still) const noexcept {
        for(int i=-1;i<=1;++i) {
            const float mid=i*3.45f;
            if(ruin && i!=0) {
                // The neighbouring cellars fell. Their baskets and moss
                // hang from truncated cables at two different heights.
                const float end=7.f+i*2.1f+.3f*(key%4);
                slab(mid-.08f,y/d,mid+.13f,end,dark);
                slab(mid-.53f,end+.4f,mid+.55f,end-.15f,body);
                if(s.quality>=2)for(int k=0;k<3;++k) {
                    const float l=mid-.49f+k*.37f;
                    gleam(l,end,l+.19f,end-1.1f-((key>>k)&1),rim,tint(rim,0));
                }
                continue;
            }
            const float top=8.f+(i==0?2.f:0.f)+.56f*((key>>((i+1)*3))&3);
            slab(mid-.15f,y/d,mid+.15f,top,dark);
            if(still) {
                slab(mid-1,top,mid+1,top-.6f,body);
                slab(mid-.6f,top-.6f,mid+.6f,top-2,dark);
                for(int k=0;k<5;++k) {
                    const float r=1.6f-.29f*std::abs(k-2);
                    slab(mid-r,top-2-k*.84f,mid+r,top-2-(k+1)*.84f,dark);
                }
                const float foam=top-3.8f+.19f*std::sin(2*s.t+float(i));
                gleam(mid-.96f,foam,mid+.96f,top-5.66f,rim,body);
                slab(mid-.32f,top-6,mid+.32f,top-7.4f,body);
                if(s.quality>=2) {
                    slab(mid-.96f,foam,mid+.96f,foam-.21f,light);
                    slab(mid-.8f,top-2.7f,mid-.55f,top-4.7f,light);
                    slab(mid-.71f,top-7,mid+.71f,top-7.4f,rim);
                }
            } else {
                slab(mid-1.27f,top-2,mid+1.27f,-1,dark);
                for(int k=0;k<4;++k) {
                    const float r=.55f+k*.41f;
                    slab(mid-r,top-.69f*k,mid+r,top-.69f*(k+1),body);
                }
                slab(mid-1.78f,top-2.55f,mid+1.78f,top-2.84f,rim);
                for(float offset:{-.65f,.24f})
                    gleam(mid+offset,top-3.3f,mid+offset+.39f,top-4.55f,light,rim);
                if(s.quality>=2) {
                    slab(mid-1.43f,top-3,mid-1.19f,.5f,body);
                    slab(mid-1.76f,top-5,mid+1.76f,top-5.4f,body);
                    slab(mid-.35f,top-5.4f,mid+.35f,top-7,rim);
                }
            }
        }
        const float deck=ruin?1.9f:5.3f;
        slab(-deck,1.1f,deck,.6f,dark);
        for(float side:{-1.f,1.f})slab(side*deck-.24f,1.2f,side*deck+.24f,-1,dark);
        if(still)gleam(-.3f,2.5f,.3f,0,light,tint(light,0));
    }
    // Hollow Deeps. Ruptured rail line, cage lift and counterweight.
    void haulage() const noexcept {
        const float side=(key&1)?-3.f:3.f;
        if(ruin){
            // The track broke below a disused winding house.
            slab(-1.52f,9,1.52f,0,dark);
            slab(-1.83f,9.52f,1.83f,8.86f,body);
            for(int n=-1;n<=1;n++)slab(n-.19f,8.3f,n+.19f,6.94f,rim);
            for(float dir:{-1.f,1.f}){
                for(int j=0;j<3;++j) {
                    const float at=dir*(1.81f+j*1.15f);
                    slab(at-.65f,5.f-j*.76f,at+.65f,4.24f-j*.76f,body);
                }
                slab(dir*2.8f-.18f,4,dir*2.8f+.18f,-1,dark);
            }
            return;
        }
        slab(-5.9f,4.3f,5.9f,3.8f,dark);
        slab(-5.9f,4.5f,5.9f,4.3f,rim);
        for(int i=-2;i<=2;++i) {
            const float p=i*2.55f;
            slab(p-.23f,4,p+.23f,-1,dark);
            slab(p-.7f,3.8f,p+.7f,3.1f,body);
        }
        for(float dir:{-1.f,1.f})slab(side+dir*1.5f-.21f,11.9f,side+dir*1.5f+.21f,4,dark);
        slab(side-2.7f,11.8f,side+2.7f,11,dark);
        slab(side-1.22f,12.9f,side+1.22f,11.8f,body);
        const float z=8.3f+.86f*std::sin(s.t+float(key%7));
        slab(side-.1f,11,side+.1f,z,rim);
        slab(side-1,z,side+1,z-1.97f,body);
        slab(side-1,z-.4f,side+1,z-1.5f,dark);
        for(int i=-1;i<=1;i++)slab(side+.57f*i-.1f,z-.53f,side+.57f*i+.1f,z-1.41f,light);
        if(s.quality>=2) {
            slab(-side-1.8f,6.32f,-side+1.7f,5.49f,dark);
            slab(-side-1.39f,5.49f,-side+1.36f,4.93f,body);
            for(float offset:{-1.f,1.f})slab(-side+offset-.26f,5,-side+offset+.26f,4.42f,dark);
            slab(side-2.5f,11,side-2.36f,18-z,dark);
            slab(side-2.8f,18-z,side-2,16.8f-z,body);
        }
    }
    // Crystal Vault. Split choir of narrow spires around a lancet window.
    void basilica() const noexcept {
        for(int i=-2;i<=2;++i) {
            const float mid=1.78f*i;
            if(ruin && i>=0) {
                const float lintel=2.32f+(key>>(2*i))%4;
                slab(mid-.85f,lintel,mid+.85f,0,dark);
                slab(mid-.64f,lintel+1.25f,mid-.14f,lintel,rim);
                continue;
            }
            const float top=10.f-std::abs(i)*2.f+.47f*((key>>(i+2))&3u);
            slab(mid-.9f,top,mid+.9f,0,dark);
            for(int k=0;k<4;k++) {
                const float r=.23f*(k+1);
                slab(mid-r,top+.94f*(4-k),mid+r,top+.94f*(3-k),body);
            }
            gleam(mid-.34f,top-.63f,mid+.34f,top-4,light,rim);
            if(s.quality>=2) {
                slab(mid-.1f,top,mid+.1f,top-4,dark);
                slab(mid-.93f,top+.21f,mid+.93f,top,rim);
                gleam(mid-.89f,top,mid-.65f,0,body,dark);
            }
        }
        slab(-2,3.35f,2,0,body);
        slab(-.93f,2.74f,.93f,0,dark);
    }
    // Buried Ages. Gold leaf records in the surviving archive wings.
    void reliquary() const noexcept {
        const float lost=key&1?1.f:-1.f;
        for(float side:{-1.f,1.f}) {
            const float mid=side*2.22f;
            if(ruin && side==lost) {
                for(int j=0;j<3;++j) {
                    const float r=1.72f-j*.51f;
                    slab(mid-r,3.1f+j*.64f,mid+r,j?2.4f+j*.64f:0,body);
                }
                continue;
            }
            const float top=side==lost?5.9f:10.2f;
            slab(mid-2.24f,top,mid+2.24f,0,dark);
            for(int floor=0;floor<(side==lost?2:4);++floor) {
                const float at=top-floor*2.35f;
                slab(mid-2.58f,at,mid+2.58f,at-.35f,body);
                for(int j=0;j<3;++j) {
                    const auto mask=(key>>(j*3+floor))&1u;
                    const float left=mid-1.8f+j*1.33f;
                    gleam(left,at-.8f,left+.7f,at-2,mask?rim:body,dark);
                    if(s.quality>=3 && mask)slab(left,at-.57f,left+.7f,at-.8f,light);
                }
            }
            if(side!=lost) {
                for(int i=0;i<3;++i) {
                    const float r=2.12f-.53f*i;
                    slab(mid-r,top+i*.63f+.63f,mid+r,top+i*.63f,i==2?rim:body);
                }
            } else if(s.quality>=2) {
                slab(mid-1.78f,8.1f,mid-1.27f,top,body);
                slab(mid+.51f,6.88f,mid+1.28f,top,body);
            }
        }
        slab(-.27f,12,.27f,0,dark);
    }
    // Abyssal Crust. Faulted high road above the old cistern. Infernum
    // seats its molten sluice on chained platforms instead of on the lava.
    void forge(bool infernum) const noexcept {
        const float shelf=infernum?7.45f:6.38f;
        if(infernum && ruin) {
            // A detached casting rack. The grate is cold on one side
            // and its support chain still carries the obsidian lance.
            chain(0,11);
            slab(-.73f,11.62f,.73f,8,dark);
            for(int i=0;i<5;++i) {
                const float r=1.f+.64f*i;
                slab(-r,10.f-i*.65f,r,9.34f-i*.65f,body);
            }
            slab(-3.95f,7,3.95f,6.33f,dark);
            slab(-3.95f,6.55f,-.84f,6.33f,rim);
            for(int k=-3;k<=3;++k) {
                const float lower=4.8f-.72f*((key>>(k+3))&3);
                slab(k-.31f,6.33f,k+.31f,lower,dark);
                if(k>=0)continue;
                const float n=s.t*.318309886f+float(key%8)+k*.27f;
                const float flow=n-std::floor(n);
                gleam(k-.14f,lower+.73f,k+.14f,lower,rim,light);
                if(s.quality>=3) {
                    const float h=lower-3.64f*flow*flow;
                    slab(k-.09f,h,k+.09f,h-.36f,tint(light,unsigned(723.f*flow*(1-flow))));
                }
            }
            return;
        }
        const float broken=key&1u?1.f:-1.f;
        for(float side:{-1.f,1.f}) {
            const float mid=side*4;
            const float cap=shelf+(broken==side?1.24f:3.52f);
            if(infernum)chain(mid,cap);
            slab(mid-1,cap,mid+1,infernum?shelf-1.67f:-1,dark);
            slab(mid-1.28f,cap+.43f,mid+1.28f,cap,body);
            for(int i=-1;i<=1;++i){
                const float l=mid-.18f+.69f*i;
                slab(l,cap+.94f,l+.36f,cap+.43f,dark);
                if(s.quality>=2)gleam(l,cap-.32f,l+.27f,shelf-.83f,rim,body);
            }
            if(infernum) {
                slab(mid-.86f,shelf-1.6f,mid+.86f,shelf-2.25f,body);
            } else {
                const float at=mid*1.18f;
                slab(at-.17f,cap,at+.17f,-1,body);
                const float delta=ruin && broken==side?-1.76f:0;
                for(int j=0;j<4;++j) {
                    const float edge=side*(3.f-j*.67f);
                    const float left=std::min(edge,mid),right=std::max(edge,mid);
                    slab(left,shelf+delta,right,shelf+delta-2.89f+.61f*j,dark);
                }
                const float end=side*(broken==side?1.8f:.5f);
                slab(std::min(mid,end),shelf+delta+.26f,std::max(mid,end),shelf+delta,rim);
            }
        }
        if(!infernum) {
            if(!ruin){
                slab(-1.47f,shelf,1.47f,shelf-.8f,dark);
                slab(-1.95f,shelf+.26f,.68f,shelf,rim);
                for(int j=-1;j<=1;++j){
                    slab(j-.15f,shelf-.8f,j+.15f,shelf-2.2f,body);
                    gleam(j-.23f,shelf-2.2f,j+.23f,shelf-2.9f,light,rim);
                }
            }
            return;
        }
        slab(-4,shelf,4,shelf-.8f,dark);
        slab(-3,shelf+.16f,3,shelf-.11f,rim);
        slab(-1.66f,shelf+1,1.66f,shelf-1.75f,dark);
        for(int i=-1;i<=1;++i) {
            const float mid=i*.84f;
            const float off=s.t*.47746483f+float(key%71)*.024f+.39f*i;
            const float phase=off-std::floor(off);
            gleam(mid-.21f,shelf+.41f,mid+.21f,-1,light,tint(rim,0));
            if(s.quality>=3) {
                const float top=shelf-1.6f-phase*phase*6;
                const auto glow=tint(light,unsigned(phase*(1-phase)*640));
                gleam(mid-.13f,top,mid+.13f,top-.86f,glow,tint(glow,0));
            }
        }
        if(s.quality>=4){
            for(int j=0;j<4;j++){
                const float radius=1.6f+j*.49f;
                gleam(-radius,shelf-.62f,radius,.3f,tint(light,19),tint(light,0));
            }
        }
    }
    void draw() const noexcept {
        if(s.region!=15)gleam(-5.f,0,5.f,-4.2f,dark,tint(dark,0));
        switch(s.region) {
            case 9: case 10:nursery(s.region==10);break;
            case 11:haulage();break;
            case 12:basilica();break;
            case 13:reliquary();break;
            case 14:case 15:forge(s.region==15);break;
        }
    }
};

template<class S,class Light> void draw(S& s,Light a,float d,float dy) noexcept {
    const float step=std::max(s.w*.49f,18.5f*d);
    const summits::Drift line(double(s.eye)*.0083+(s.seed%271)/271.,s.w,step);
    for(int i=0;i<=3;++i) {
        const auto key=summits::grain(unsigned(line.first+i)^s.seed^(s.region*1273u));
        const float x=line.edge(i,step)+.019f*step*(int(key%9)-4);
        if(x+6*d<=0 || x-6*d>=s.w)continue;
        const float y=s.h*(.62f+.014f*(key%7))-dy;
        const float glow=.5f+.5f*std::sin(s.t*2+float(key%37));
        s.group([&] {
            const bool ruin=((unsigned(line.first+i)^s.seed)&1u)!=0;
            const District<S> site{s,x,y,d,key,ruin,tint(a.shadow,167),tint(a.stone,199),
                                   tint(a.border,178),tint(a.spark,118+unsigned(glow*65.f))};
            site.draw();
        });
    }
}
} // namespace eidolith::lumen::cellars
