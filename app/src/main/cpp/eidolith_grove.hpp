// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cmath>
#include <algorithm>
namespace eidolith::lumen {
// RRT1 local scene expansion. Selector 9 never reaches a shader. Coordinates
// refer to BOUGH and BOLE in the padded Lanternfen page. No simulation here.
constexpr unsigned kTreeCommand=9;
template<class Q> unsigned drawTree(const Q& q,Q* dst,unsigned room,float width,float height) noexcept {
    const float v[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float a:v) if(!std::isfinite(a)||std::abs(a)>20000000.f)return 0;
    if(room<44 || q.ba!=1 || q.x1<1 || q.x1>2048 || q.u0<1 || q.u0>7 ||
       q.v0<1 || q.v0>20 || std::abs(q.v1)>20 || q.tr<0 || q.tr>65535)return 0;
    const int stage=int(q.u0), sp=int(q.v0), variant=int(q.tr);
    const float u=q.x1;
    if(q.x0< -16*u||q.x0>width+16*u||q.y0< -4*u||q.y0>height+19*u)return 0;
    unsigned n=0;
    auto part=[&](float x,float y,float w,float h,unsigned color,int art=-1,bool flip=false){
        auto channel=[](unsigned c,unsigned bit){return float((c>>bit)&255)/255.f;};
        float l=q.x0+x*u,t=q.y0+y*u;
        float a=0,b=0,c=0,d=0;
        if(art>=0){
            a=(art==4?283.f:2.f+27.f*art)/512.f;
            b=(art==4?320.f:282.f)/512.f;
            c=a+(art==4?16.f:23.f)/512.f;
            d=b+(art==4?22.f:14.f)/512.f;
            if(flip)std::swap(a,c);
        }
        const float r=channel(color,16),g=channel(color,8),blue=channel(color,0),alpha=channel(color,24);
        dst[n++]={l,t,l+w*u,t+h*u,a,b,c,d,r,g,blue,alpha,r,g,blue,alpha,art>=0?4u:0u};
    };
    constexpr unsigned bark=0xff5a3040, shade=0xff29182c, rim=0xffedac65;
    constexpr unsigned foliage[]={0,0xffaf98ee,0xff95e6e8,0xffc8dd90,0xffefbf95,0xffc1a6eb,
        0xff7aeac2,0xff518dc8,0xff51b796,0xffe57889,0xffee974f,0xffbce6fa,0xffc5d971,
        0xff4ba2ae,0xffc17950,0xffe997ca,0xff7ee7fa,0xff9184c4,0xffd1a560,0xff967a76,0xffff6b3c};
    if(stage==7){
        for(int i=0;i<3;i++){
            part(-.5f,-1+i*.33f,1,.31f,bark);
            part(-.5f,-1+i*.33f,1,.06f,rim);
        }
        return n;
    }
    const bool small=stage==1, pine=sp==13||sp==11||sp==2||sp==20;
    const bool flat=sp==9||sp==10||sp==15||sp==7;
    const bool weep=sp==8||sp==6||sp==14;
    const float left=q.v1<0?-1.f:1.f;
    const float ht=small?1.65f:(stage==3?12.f:flat?5.2f:pine?9.f:7.4f)+(variant%7)*.39f;
    const float girth=small?.23f:stage==3?1.36f:sp==10?1.2f:.81f;
    const float wind=std::sin(q.y1*.02618f+(variant%43))*.16f;
    const float f=stage==4?std::abs(q.v1)/20.f:0.f;
    const float rise=std::cos(1.52f*f*f),run=left*std::sin(1.52f*f*f);
    for(int dir:{-1,1}){
        part(dir*girth*.57f-girth*.6f,-.3f*girth,girth*1.2f,.33f*girth,shade);
        part(dir*girth*.55f-girth*.5f,-.42f*girth,girth,.22f*girth,bark);
        if(weep)part(dir*1.08f*girth-.12f,-.66f*girth,.21f,.65f*girth,0xff9b6551);
    }
    part(-girth*.7f,-.84f*girth,girth*1.4f,.85f*girth,0xffffffff,4);
    if(stage==5||stage==6||stage==4){
        part(-girth*.6f,-.78f*girth,1.23f*girth,.16f,rim);
        part(-girth*.28f,-.76f*girth,.67f*girth,.07f,bark);
        if(stage==5){
            for(int i=0;i<3;i++){
                float x=left*(1.35f+i*.43f);
                part(x-.84f,-.4f-i*.22f,1.65f,.37f,bark);
                part(x-.84f,-.4f-i*.22f,1.65f,.07f,rim);
                part(x+.56f,-.37f-i*.22f,.23f,.28f,0xffffd390);
            }
        }
        if(stage!=4)return n;
    }
    auto axis=[&](float z){return (run*ht+left*z*.7f+wind)*z;};
    int count=small?2:9;
    for(int i=0;i<count;i++){
        float z=i/float(count),step=ht/count;
        float w=girth*(1-.49f*z)+std::abs(run)*step;
        part(axis(z)-w*.5f,-rise*(z*ht+step)-.22f,w,rise*step+.39f,0xffffffff,4,left<0);
    }
    if(!small){
        part(-.23f,-1.32f,.46f,.18f,shade);
        part(-.24f,-1.28f,q.u1<=2?.54f:.29f,.08f,rim);
    }
    for(int j=0;j<8;j++){
        const float side=j%2?1.f:-1.f;
        const float z=1.f-(j/2)*(pine?.171f:flat?.059f:.092f);
        const float irregular=float((variant>>(2*j))&3)*.154f;
        const float widthScale=small?.42f:1.f;
        const float arm=side*(pine?.22f+j*.217f:flat?.27f+j*.34f:.28f+j*.232f)*widthScale;
        const float x=axis(z)+arm*rise+wind*side;
        const float y=-rise*z*ht+arm*run-irregular;
        float w=(pine?2.65f:flat?3.45f:3.f)*widthScale;
        if(j>=4){
            const float gap=x-axis(z);
            for(int a=0;a<2;a++){
                const float xx=axis(z)+gap*(a*.5f);
                part(std::min(xx,xx+.5f*gap),y+.07f-.23f*a,std::abs(gap)*.5f+.13f,.27f,bark);
            }
        }
        if(weep && j>=4)part(x,y,.094f,(1.42f+j*.27f)*rise+.05f,0xff7fada2);
        part(x-w*.52f,y-w*.35f,w,w*(flat?.55f:.75f),foliage[sp],pine?1:weep?2:flat?3:0,side<0);
    }
    if(weep||sp==13||sp==9){
        part(axis(.62f)+.16f,-ht*rise*.64f,.12f,.24f,0xffffcd70);
        part(axis(.56f)-.33f,-ht*rise*.56f,.1f,.14f,0xffffeeae);
    }
    return n;
}
} // namespace eidolith::lumen
