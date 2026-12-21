// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cmath>
#include <algorithm>
namespace eidolith::lumen {
// RRT1 local scene expansion. Selector 9 never reaches a shader. Coordinates
// refer to BOUGH and BOLE in the padded Lanternfen page. No simulation here.
constexpr unsigned kTreeCommand=9;
constexpr unsigned kTreeBudget=60;
// Height, basal diameter, lean, crown span from stem, distance between
// whorls, cluster width/height and atlas cut. Indexed by GRV1 species - 1.
struct Habit { float h,base,lean,spread,drop,w,d; int cut; };
constexpr Habit habits[]={
    {6.6f,.60f,.35f,1.6f,.14f,1.28f,1.18f,0},  // Orbit arbor
    {5.9f,.61f,.55f,1.1f,.12f,2.01f,1.92f,0},  // Mist pear
    {7.2f,.71f,1.2f,1.8f,.11f,2.66f,1.13f,3},  // Sail cedar
    {7.7f,.91f,.35f,1.7f,.09f,2.24f,1.50f,0},  // Belfry plane
    {7.2f,.73f,1.3f,1.4f,.11f,1.61f,2.13f,3},  // Fork ash
    {5.6f,.96f,.79f,1.6f,.09f,2.38f,1.53f,0},  // Tide mangrove
    {4.3f,.48f,.25f,1.9f,.14f,1.36f,2.45f,2},  // Abyss fan
    {6.7f,.93f,.83f,1.5f,.09f,2.31f,1.93f,0},  // Wickwillow
    {5.0f,.68f,1.1f,2.0f,.05f,2.87f,1.28f,3},  // Chime acacia
    {4.7f,1.4f,.25f,1.2f,.07f,1.64f,1.22f,3},  // Cistern tree
    {7.8f,.80f,.92f,1.6f,.16f,2.54f,1.54f,1},  // Frost larch
    {8.4f,.53f,1.1f,.58f,.15f,1.56f,2.44f,0},  // Banner poplar
    {8.4f,.87f,.26f,1.4f,.17f,2.48f,2.04f,1},  // Moon fir
    {6.1f,1.4f,.37f,1.4f,.13f,2.12f,1.81f,2},  // Cathedral root
    {4.5f,.78f,.51f,1.2f,.15f,2.54f,1.10f,0},  // Bellcap giant
    {5.5f,.66f,.56f,1.6f,.14f,1.44f,2.39f,3},  // Glasswood
    {6.5f,.96f,.70f,1.1f,.12f,2.01f,1.58f,2},  // Hush yew
    {5.3f,1.1f,.64f,1.4f,.12f,1.85f,1.91f,0},  // Archive fig
    {4.9f,1.2f,.83f,1.2f,.13f,1.97f,1.42f,2},  // Coalroot
    {7.3f,.80f,.47f,.74f,.15f,1.67f,2.21f,1}   // Cinder cypress
};
template<class Q> unsigned drawTree(const Q& q,Q* dst,unsigned room,float width,float height) noexcept {
    const float v[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float a:v) if(!std::isfinite(a)||std::abs(a)>20000000.f)return 0;
    if(!dst || room<kTreeBudget || q.ba!=1 || q.x1<1 || q.x1>2048 || q.u0<1 || q.u0>7 ||
       q.v0<1 || q.v0>20 || std::abs(q.v1)>20 || q.tr<0 || q.tr>65535 ||
       q.y1<0 || q.y1>=240 || std::floor(q.u0)!=q.u0 || std::floor(q.v0)!=q.v0)return 0;
    const int stage=int(q.u0), sp=int(q.v0), variant=int(q.tr);
    const float u=q.x1;
    if(q.x0< -16*u||q.x0>width+16*u||q.y0< -4*u||q.y0>height+19*u)return 0;
    unsigned n=0;
    auto part=[&](float x,float y,float w,float h,unsigned color,int art=-1,bool flip=false){
        auto channel=[](unsigned c,unsigned bit){return float((c>>bit)&255)/255.f;};
        float l=q.x0+x*u,t=q.y0+y*u;
        float a=0,b=0,c=0,d=0;
        if(art>=0){
            // Use clear-grain cuts between knots. A full BOLE on every
            // segment used to repeat the same circular scar up the trunk.
            a=(art>=4?283.f:2.f+27.f*art)/512.f;
            b=(art>=4?320.f:282.f)/512.f;
            c=a+(art>=4?16.f:23.f)/512.f;
            d=b+(art==5?6.f:art==4?22.f:14.f)/512.f;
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
    const Habit& tree=habits[sp-1];
    const bool small=stage==1, pine=tree.cut==1;
    const bool weep=sp==8||sp==6||sp==14;
    const float left=q.v1<0?-1.f:1.f;
    const float growth=small?.32f:stage==3?1.31f:1.f;
    const float ht=small?1.65f:tree.h*growth*(.91f+.032f*(variant%7));
    const float girth=tree.base*growth*(.94f+.035f*((variant>>5)&3));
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
    auto axis=[&](float z){return (run*ht+left*z*tree.lean*growth+wind)*z;};
    int count=small?2:7;
    for(int i=0;i<count;i++){
        float z=i/float(count),step=ht/count;
        float w=girth*(1-.42f*z)+std::abs(run)*step+tree.lean*growth*.17f*z;
        if(sp==10 && i>0 && i<4)w+=girth*.37f;
        const bool knot=!small && (i==1+(variant&1) || (stage==3 && i==5));
        // BOLE has transparent cuts for the bark outline. Bridge the
        // segment centres with heartwood so the sky cannot pierce the trunk.
        const float next=axis((i+1)/float(count));
        part(std::min(axis(z),next)-w*.21f,-rise*(z*ht+step)-.08f,
             std::abs(axis(z)-next)+w*.42f,rise*step+.17f,sp>=19?shade:bark);
        part(axis(z)-w*.5f,-rise*(z*ht+step)-.19f,w,rise*step+.32f,
             sp>=19?0xffa294aa:sp==11?0xffb8cdff:0xffffffff,knot?4:5,left<0);
    }
    if(!small){
        part(-.23f,-1.32f,.46f,.18f,shade);
        part(-.24f,-1.28f,q.u1<=2?.54f:.29f,.08f,rim);
    }
    // Eight clusters, eight supporting limbs, eight accents at most.
    // Lateral and vertical variation uses the root key, never the camera.
    const float scale=small?.41f:stage==3?1.15f:1.f;
    const float sweep=left*(.18f+.08f*((variant>>9)&3));
    for(int j=0;j<(small?4:8);j++){
        const float side=j%2?1.f:-1.f;
        const int layer=j/2;
        const float z=1.f-layer*tree.drop;
        const float irregular=float((variant>>(2*j))&3)/3.f;
        float reach=.18f+layer*.28f;
        if(sp==5||sp==7||sp==16)reach=1.f-layer*.19f;
        if(sp==15)reach=layer%2?.16f:1.f;
        if(sp==8||sp==2||sp==18)reach=layer==3?.74f:.28f+layer*.37f;
        float arm=side*tree.spread*reach;
        if(sp==3||sp==9||sp==11)arm+=sweep*layer;
        if(sp==4)arm=side*tree.spread*(layer%2?.35f:.88f);
        arm*=scale;
        const float x=axis(z)+arm*rise+wind*side;
        const float y=-rise*z*ht+arm*run-irregular*.28f*scale;
        const float w=tree.w*scale*(.90f+.20f*irregular)*(pine?.56f+layer*.19f:1.f);
        const float d=tree.d*scale*(1.f+.11f*side*left);
        const float join=axis(z);
        part(std::min(x,join)-.03f,y+.01f,std::abs(x-join)+.14f,.18f*scale,bark);
        if(!small){
            if(weep||sp==17||sp==18){
                const float length=(sp==8?1.45f+.32f*layer:sp==14?2.6f:1.12f)+irregular;
                const float strand=sp==8?.46f:.19f;
                part(x+side*w*.17f-strand*.5f,y,strand,length*rise+.08f,
                    sp==8?0xff549e88:sp==17?shade:0xffaa7356,sp==8?2:-1,side<0);
            }else if(sp==15){
                part(x-w*.41f,y+.12f,w*.82f,.45f,0xffbb699c,3);
            }else if(sp==1||sp==7||sp==16){
                part(x-.075f,y-d*.43f,.15f,.16f+.30f*irregular,0xffccfaf6);
            }else if(pine && sp!=20){
                part(x-w*.55f,y-d*.48f,w,d*.82f,sp==11?0xffeffdff:0xff83cabe,1,side<0);
            }else{
                part(x-.09f,y+.21f*d,.18f,.19f+irregular*.24f,sp==19||sp==20?0xffff6435:rim);
            }
        }
        // Pale light on the upper whorl, a cooler shaded underside below.
        const unsigned leaf=foliage[sp];
        const unsigned tint=layer==3 ? (leaf&0xff000000u)|(((leaf&0x00fcfcfcu)>>2)*3u) : leaf;
        // Dense interior beneath the textured spray. Preserve the negative
        // space between branches and the irregular tips of the atlas cut.
        const unsigned core=0xff000000u|((tint&0x00fefefeu)>>1);
        part(x-w*.20f,y-d*.12f,w*.40f,d*.26f,core);
        part(x-w*.51f,y-d*.50f,w,d,tint,tree.cut,side<0);
    }
    if(weep||sp==13||sp==9){
        part(axis(.62f)+.16f,-ht*rise*.64f,.12f,.24f,0xffffcd70);
        part(axis(.56f)-.33f,-ht*rise*.56f,.1f,.14f,0xffffeeae);
    }
    return n;
}
} // namespace eidolith::lumen
