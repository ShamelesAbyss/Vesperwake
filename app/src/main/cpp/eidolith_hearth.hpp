// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cmath>
#include <initializer_list>

namespace eidolith::lumen {
// CPU foreground command only. A roof never reaches a shader as selector 10.
// Anchor is the middle lintel. Rust has already checked all three bays.
constexpr unsigned kHearthCommand = 10;
constexpr unsigned kHearthBudget = 88;
template<class Q>
unsigned drawHearth(const Q& q, Q* dst, unsigned room, float width, float height) noexcept {
    const float values[]{q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float v:values) if(!std::isfinite(v)||std::abs(v)>20000000.f)return 0;
    if(!dst || q.flags!=kHearthCommand || room<kHearthBudget || q.ba!=1 ||
       q.x1<1 || q.x1>2048 || q.y1<0 || q.y1>=240 || std::floor(q.y1)!=q.y1 ||
       q.u0<19 || q.u0>22 || std::floor(q.u0)!=q.u0 ||
       q.v0<0 || q.v0>255 || std::floor(q.v0)!=q.v0 ||
       q.u1<0 || q.u1>1023 || std::floor(q.u1)!=q.u1 || q.v1!=0 || q.tr!=0 || q.tg!=0 || q.tb!=0 ||
       q.ta!=0 || q.br!=0 || q.bg!=0 || q.bb!=0)return 0;
    const float u=q.x1;
    if(q.x0 < -2*u || q.x0>width+2*u || q.y0 < -2*u || q.y0 > height+3*u)return 0;
    const bool home=(int(q.u0)&1)==0, hot=q.u0>=21;
    const unsigned victories=unsigned(q.u1);
    if (!home && victories) return 0;
    const int seed=int(q.v0);
    unsigned n=0;
    auto part=[&](float x,float y,float w,float h,unsigned top,unsigned bottom=0u){
        auto c=[](unsigned a,unsigned b){return float((a>>b)&255u)/255.f;};
        if(!bottom)bottom=top;
        const float l=q.x0+x*u, t=q.y0+y*u;
        dst[n++]={l,t,l+w*u,t+h*u,0,0,0,0,
            c(top,16),c(top,8),c(top,0),c(top,24),
            c(bottom,16),c(bottom,8),c(bottom,0),c(bottom,24),0u};
    };
    constexpr unsigned dusk=0xff331e37u, brass=0xffef9b51u, gleam=0xffffdc90u;
    const float phase=q.y1*.026179939f;
    // Low copper eaves. Courses step inward over the real packed ceiling.
    part(-1.5f,-1,3,1.1f,dusk);
    for(int r=0;r<5;r++){
        const float half=1.68f-.22f*r, y=-.26f-.22f*r;
        const int shingles=9-r;
        const float w=2*half/shingles;
        for(int i=0;i<shingles;i++){
            const int tone=(seed+17*i+3*r+i*r)%7;
            const unsigned tint=tone<2?0xff6ca696u:tone<5?0xff527e85u:0xff62788eu;
            part(-half+i*w,y,w-.025f,.215f,tint,0xff283150u);
        }
        part(-half,y+.2f,2*half,.035f,0xff171936u);
    }
    part(-.73f,-1.24f,1.46f,.14f,brass,0xff974039u);
    part(-1.74f,-.08f,3.48f,.14f,0xffffbc71u,0xff903947u);
    for(int side:{-1,1}){
        const float x=1.6f*side;
        part(x-.09f,-.19f,.18f,.16f,brass);
        part(x-.04f,-.3f,.08f,.13f,gleam);
        part(x-.06f,.06f,.12f,.18f,0xff80393au);
        part(1.33f*side-.13f,.18f,.26f,.24f,dusk);
        part(1.33f*side-.07f,.22f,.14f,.12f,brass);
    }
    // A star over the bed marks the valid return point.
    if(home){
        part(-.22f,-.81f,.44f,.53f,dusk);
        part(-.06f,-.76f,.12f,.42f,gleam);
        part(-.16f,-.61f,.32f,.13f,gleam);
        const float x=-1.57f+.055f*std::sin(phase*2);
        part(x-.04f,.23f,.08f,.3f,dusk);
        part(x-.28f,.36f,.56f,.8f,0x22ffd664u,0x05ff7d21u);
        part(x-.17f,.45f,.34f,.52f,dusk);
        part(x-.1f,.52f,.2f,.34f,0xffff922au,0xfffffab8u);
        part(x-.05f,.96f,.1f,.2f,brass);
        part(-.64f,.84f,1.28f,.1f,brass);
    }
    // A flue only trails sparks and steam after a paid rest or meal.
    part(.84f,-1.36f,.27f,.55f,0xff9d5b54u,0xff552e49u);
    part(.78f,-1.42f,.39f,.12f,0xffffba73u,0xffac5b45u);
    if(hot)for(int i=0;i<6;i++){
        const float age=std::fmod(q.y1+i*20,120.f)/120.f;
        const float x=.95f+age*.56f+.07f*std::sin(phase*4+i);
        const float w=.12f+.19f*age;
        part(x-w*.5f,-1.49f-age*1.19f,w,w*.6f,(unsigned(150*(1-age))<<24)|0xffcdbbu);
    }
    // Up to 18 quads remain even with a lit flue. Each earned victory
    // has a fixed chime on the eave. The two blights cut different vanes.
    if (victories) {
        constexpr unsigned enamel[] = {
            0xff8ff1b0u,0xffcea6ffu,0xfffaf7e3u,0xff89d4ffu,0xffff805cu,
            0xff60f5f0u,0xffb892ffu,0xffffca59u,0xffe8efffu,0xffff6fa5u
        };
        for (unsigned i=0; i<10; ++i) if (victories & (1u<<i)) {
            const float sway=.027f*std::sin(phase*3+i*1.91f);
            const float length=.23f+.062f*float((7*i+seed)%4);
            part(-1.25f+.265f*i+sway,.04f,.103f,length,brass,enamel[i]);
        }
        const bool honey=(victories&(1u<<7))!=0;
        const unsigned silk=honey?0xffffb438u:((victories&(1u<<6))?0xffcb9afbu:0xff83dccau);
        const unsigned hem=honey?0xffb4383bu:0xff553480u;
        part(-.41f,-2.18f,.065f,1.f,gleam,brass);
        part(-.47f,-2.24f,.19f,.15f,0xfffff3c7u,brass);
        for(int i=0;i<5;i++) {
            const float wave=.023f*i*std::sin(phase*2-.83f*i);
            const float length=honey?.28f+.06f*i:.50f-.045f*i;
            part(-.36f+.18f*i,-2.07f+wave,.182f,length,silk,hem);
        }
        part(-.32f,-2.07f,.075f,honey?.24f:.44f,gleam);
    }
    return n;
}
} // namespace eidolith::lumen
