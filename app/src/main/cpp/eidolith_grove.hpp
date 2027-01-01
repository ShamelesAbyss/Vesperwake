// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cmath>
#include <algorithm>
#include "eidolith_foundry.hpp"
#include "eidolith_sporelight.hpp"
namespace eidolith::lumen {
namespace timber {
// Variation comes from the existing GRV1 root word. High and low cuts
// express age and species without deriving a second placement or identity.
struct Crown {
    unsigned sun,shadow;
};
constexpr Crown color(int species,unsigned key,unsigned base) noexcept {
    const auto tone=(key>>7)%3u;
    switch(species) {
        case 6: return {tone ? 0xff83d6b2u : 0xff94d596u,0xff3d927e};
        case 8: return {tone==1 ? 0xff5dc290u : tone==2 ? 0xff67c5a2u : 0xff5bb9aeu,0xff32796f};
        case 9: return {tone==1 ? 0xfffd9396u : tone==2 ? 0xffe58aafu : 0xffef798au,0xffa34268};
        case 11:return {tone ? 0xffcceaffu : 0xffabd8ffu,0xff7092b4};
        case 12:return {tone ? 0xffcee573u : 0xffd5d369u,0xff799f55};
        case 13:return {tone==1 ? 0xff4fada9u : tone==2 ? 0xff56a0bfu : 0xff53b2beu,0xff306276};
        default:return {base,(base&0xff000000u)|(((base&0x00fcfcfcu)>>2)*3u)};
    }
}
// One silhouette per GRV1 root. The whorls inherit the prevailing
// lean but carry their own internode, leaf area and response to a gust.
// All angles use turns of the existing four-second ambient clock.
struct Spray {
    float reach, lift, breadth, depth, flutter;
    unsigned light;
};
inline float wave(float turns) noexcept {
    const float t=1.f-2.f*std::abs(turns-std::floor(turns)-.5f);
    return t*t*(6.f-4.f*t)-1.f;
}
inline Spray spray(unsigned key,int j,float turns,bool wet) noexcept {
    unsigned seed=key*0x9e3779b9u+unsigned(j+1)*0x85ebca6bu;
    seed^=seed>>16;
    seed*=0x7feb352du;
    seed^=seed>>15;
    const float face=float(seed&31u)/31.f;
    const float leaf=float((seed>>5)&31u)/31.f;
    const float delay=float((seed>>10)&31u)/128.f + float(j/2)*.046875f;
    const float flex=wave(turns*2.f+delay)+.33f*wave(turns*3.f+delay*2.f);
    // Rain pulls on the outer boughs. Hold the roots and first forks
    // steady. A second, shorter oscillation travels down the crown.
    const float load=wet ? .052f+.09f*leaf : 0.f;
    return {.82f+.3f*face, .34f*(face-.5f)-load, .83f+.26f*leaf,
            .89f+.25f*float((seed>>15)&31u)/31.f,
            flex*(wet?.083f:.058f), (seed>>20)&15u};
}
// The outer blades of BOUGH 2 separate into stray strokes when shrunk
// to a few pixels. Only the pendants use the central, joined leaf veins.
constexpr int pendantCut=sporelight::halo+sizeof(sporelight::cuts)/sizeof(sporelight::Window);
constexpr sporelight::Window pendantVeins{62,289,9,7};
// A pendant starts inside the dense centre of its own spray. Travel a
// shallow wave down the stem before the tip takes the weight of the water.
// The existing canopy clock is already held still for reduced motion.
template<class Part> inline void pendant(const Part& part,int species,float x,float y,
        float w,float d,float scale,float side,float turns,float vein,int layer,bool wet,float pixel) noexcept {
    const bool poplar=species==12, pear=species==2;
    const float phase=turns+vein*.25f+side*.12f+layer*.19f;
    const float pulse=.5f+.5f*wave(phase*2.f);
    const float mass=wet ? pulse : 0.f;
    const float a=x+side*w*(.115f+.061f*vein);
    const float start=y+.05f*d;
    const float reach=scale*((poplar?.38f:pear?.18f:.09f)+vein*.25f+.12f*mass);
    const float tip=start+d*(poplar?.32f:.31f)+reach;
    const float sway=scale*(.049f*wave(phase-.055f)+side*.018f);
    const float breadth=scale*((poplar?.15f:pear?.21f:.24f)+.029f*mass);
    const float length=scale*((poplar?.34f:pear?.215f:.165f)+.090f*mass);
    const float pin=a+sway;
    // Long leaf blades break up the outline. Pull the narrow end back
    // under the opaque fan so the fruit stays joined as the bough bends.
    const float blade=scale*(poplar?.24f:pear?.35f:.29f);
    part(a-blade*.5f,start-.18f*scale,blade,tip-start+.30f*scale,
         wet?(poplar?0xff66afa4:pear?0xff82bdcc:0xffb08ea4)
            :(poplar?0xff819e56:pear?0xff7adaba:0xffce7640),pendantCut,side<0);
    part(pin-breadth*.5f,tip-.12f*scale,breadth,length,
         wet?(poplar?0xff63beb9:pear?0xff7ab9d5:0xffb690d2)
            :(poplar?0xffbf913f:pear?0xffea8d6a:0xffbe573c));
    // A subpixel highlight blinks as the camera pans. Keep one sample
    // on compact views, bounded by the fruit itself at extreme zoom.
    const float bud=std::min(breadth,std::max(pixel,breadth*(pear?.75f:.51f)));
    const float drop=std::min(length,std::max(pixel,scale*(.094f+.053f*mass)));
    part(pin-bud*.5f-.043f*breadth,tip-.12f*scale+length-drop*.51f,bud,drop,
         wet?0xffc4f6fa:pear?0xffffe5bc:0xffffce75);
}
// Shift the light on individual fans within the original species palette.
// Blue skylight on wet wood, amber on exposed tips. Never change coverage.
constexpr unsigned leafTint(unsigned c,unsigned light,bool wet) noexcept {
    const unsigned gain=wet ? 213u+light*2u : 230u+light*3u;
    const auto tone=[&](unsigned shift,unsigned scale) {
        return std::min(255u,(((c>>shift)&255u)*scale+128u)>>8)<<shift;
    };
    return 0xff000000u|tone(16,gain)|tone(8,gain+(wet?12u:0u))|tone(0,gain+(wet?26u:0u));
}
// Match the original byte / 255.f rounding, including translucent wings.
// One immutable KiB for the whole grove, no lazy work on the frame thread.
struct Channels {
    float value[256]{};
    constexpr Channels() noexcept {
        for(unsigned i=0;i<256;++i)value[i]=float(i)/255.f;
    }
};
inline constexpr Channels channels{};
// The rear plane receives the stage and fall direction of a GRV1 root.
// One tied sheaf means timber remains. Only the Grove page knows its yield.
// Keep the end grain and the ties on the same side when the tree falls west.
template<class Part>
inline void cordwood(const Part& part,float side,float girth,unsigned key,
                     unsigned leaf,unsigned grain,bool wet) noexcept {
    const auto gold=wet ? 0xffd2ad8au : 0xffffd488u;
    const auto core=wet ? 0xff995451u : 0xffb35a3du;
    const auto bark=wet ? 0xff48354au : 0xff673541u;
    const auto rim=wet ? 0xff918094u : 0xffc37956u;
    constexpr unsigned ink=0xff281931u;
    const float start=.16f+.24f*girth;
    const float len=1.07f+.041f*float(key&3u);
    auto stamp=[&](float x,float y,float w,float h,unsigned tint){
        part(side>0?x:-x-w,y,w,h,tint);
    };
    stamp(start-.06f,-.095f,len+.14f,.095f,ink);
    // Two grounded split billets and a shorter third piece across the top.
    // The longitudinal cuts reuse the branch grain of the felled species.
    for(int i=0;i<3;++i){
        const float x=start+(i==0?0.f:i==1?.12f:.06f);
        const float w=len-(i==0?0.f:i==1?.22f:.08f);
        const float y=-.375f-float(i)*.246f;
        const float end=x+w-.25f;
        stamp(x,y,w,.37f,ink);
        const float startGrain=x+.036f, span=w-.247f;
        part(side>0?startGrain:-startGrain-span,y+.044f,span,.22f,grain,6,side<0);
        stamp(x+.035f,y+.24f,w-.26f,.087f,bark);
        stamp(x+.04f,y+.04f,w-.28f,.045f,rim);
        stamp(end-.045f,y+.078f,.33f,.22f,ink);
        stamp(end,y+.039f,.21f,.288f,rim);
        stamp(end-.029f,y+.088f,.275f,.185f,gold);
        stamp(end+.047f,y+.112f,.116f,.133f,core);
        stamp(end+.072f,y+.145f,.055f,.065f,gold);
    }
    // A single withy picks up the crown colour, even under the rain tint.
    const float tie=start+len*.35f;
    stamp(tie-.034f,-.894f,.213f,.866f,ink);
    stamp(tie,-.882f,.137f,.807f,0xff855241u);
    stamp(tie,-.85f,.055f,.74f,gold);
    stamp(tie-.044f,-.736f,.23f,.126f,core);
    stamp(tie-.044f,-.74f,.216f,.055f,gold);
    stamp(tie+.022f,-.958f,.132f,.116f,ink);
    stamp(tie+.091f,-1.026f,.211f,.119f,leaf);
    stamp(tie+.18f,-1.08f,.139f,.078f,gold);
    stamp(tie-.112f,-.985f,.166f,.089f,leaf);
}

// A low rail above a built moss step. The tread meets the real surface at
// y=0. Leave sky between the posts so it never reads as another solid tile.
template<class Part>
inline void handrail(const Part& part,unsigned key,bool wet) noexcept {
    constexpr unsigned ink=0xff281932u;
    const auto bark=wet?0xff514059u:0xff78404au;
    const auto trim=wet?0xff9c8492u:0xffdc8756u;
    const auto cap=wet?0xffade8dbu:0xffffdc8au;
    const float side=key&1u?1.f:-1.f;
    for(int i=0;i<3;i++){
        const float x=side*(i-1)*.31f;
        const float h=.33f+i*.206f;
        // Exposed pegs and stepped tenons echo the climb. The open
        // space below each board keeps the solid moss edge legible.
        part(x-.072f,-h,.144f,h,ink);
        part(x-.039f,-h,.078f,h-.044f,bark);
        part(x-.036f,-h,.034f,h-.074f,trim);
        part(x-.187f,-h-.048f,.374f,.176f,ink);
        part(x-.154f,-h-.014f,.308f,.101f,bark);
        part(x-.154f,-h-.014f,.308f,.039f,trim);
        part(x+side*.055f-.028f,-h+.022f,.056f,.056f,cap);
    }
    part(-.5f,-.115f,1,.115f,ink);
    part(-.5f,-.094f,1,.058f,trim);
    const float tuft=key&1u?.106f:-.18f;
    part(tuft,-.165f,.132f,.082f,0xff66b590u);
    part(tuft+.04f,-.217f,.066f,.075f,0xffb4e490u);
}
} // namespace timber
// RRT1 local scene expansion. Selector 9 never reaches a shader. Coordinates
// refer to BOUGH and BOLE in the padded Lanternfen page. No simulation here.
constexpr unsigned kTreeCommand=9;
constexpr unsigned kTreeBudget=60;
// A visitor always costs fourteen of its own tree's sixty cuts. Retain
// these on the CPU until the light pass, without reading a mapped buffer
// or rebuilding the curve. Overflow stays with the original tree.
template<class Q> struct WingLight {
    static constexpr unsigned cuts=14, limit=16*cuts;
    Q parts[limit];
    unsigned count=0;
    unsigned emit(Q* dst,unsigned room) noexcept {
        if(!dst || room<count)return 0;
        const unsigned n=count;
        if(n)std::copy_n(parts,n,dst);
        count=0;
        return n;
    }
};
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
template<class Q> unsigned drawTree(const Q& q,Q* dst,unsigned room,float width,float height,
                                    bool combined=false,WingLight<Q>* light=nullptr) noexcept {
    const float v[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float a:v) if(!std::isfinite(a)||std::abs(a)>20000000.f)return 0;
    if(!dst || room<kTreeBudget || q.ba!=1 || q.x1<1 || q.x1>2048 || q.u0<1 || q.u0>7 ||
       q.v0<1 || q.v0>20 || std::abs(q.v1)>20 || q.tr<0 || q.tr>8388607 ||
       q.y1<0 || q.y1>=240 || std::floor(q.u0)!=q.u0 || std::floor(q.v0)!=q.v0)return 0;
    const int stage=int(q.u0), sp=int(q.v0), variant=int(q.tr)&65535;
    const unsigned host=unsigned(q.tr)>>16;
    if(host && (!sporelight::valid(stage,host) || std::floor(q.tr)!=q.tr))return 0;
    const float u=q.x1;
    if(q.x0< -16*u||q.x0>width+16*u||q.y0< -4*u||q.y0>height+19*u)return 0;
    unsigned n=0;
    auto part=[&](float x,float y,float w,float h,unsigned color,int art=-1,bool flip=false){
        auto channel=[](unsigned c,unsigned bit){return timber::channels.value[(c>>bit)&255];};
        float l=q.x0+x*u,t=q.y0+y*u;
        float a=0,b=0,c=0,d=0;
        if(art>=sporelight::halo) {
            const auto uv=art==timber::pendantCut ? timber::pendantVeins : sporelight::cuts[art-sporelight::halo];
            a=uv.x/512.f; b=uv.y/512.f; c=(uv.x+uv.w)/512.f; d=(uv.y+uv.h)/512.f;
            if(flip)std::swap(a,c);
        } else if(art>=0){
            // Use clear-grain cuts between knots. A full BOLE on every
            // segment used to repeat the same circular scar up the trunk.
            a=(art>=4?283.f:2.f+27.f*art)/512.f;
            b=(art>=4?320.f:282.f)/512.f;
            c=a+(art>=4?16.f:23.f)/512.f;
            d=b+(art==5?6.f:art==4?22.f:14.f)/512.f;
            // Keep one broad rim on the sunward side but interrupt the
            // ruler-straight highlight where the trunk curves into a fork.
            if(art==6){a+=4.f/512.f;c-=2.f/512.f;d=b+6.f/512.f;}
            if(flip)std::swap(a,c);
        }
        const float r=channel(color,16),g=channel(color,8),blue=channel(color,0),alpha=channel(color,24);
        // Native expansion skips the generic scene-quad pass. The original
        // BOUGH/BOLE page is the upper-left 512 square of the combined atlas.
        // Remap the UV rectangle before packing the instance once.
        if(combined && art>=0) {
            struct Rect { float u0,v0,u1,v1; unsigned flags; };
            const auto uv=foundry::scene(Rect{a,b,c,d,4u});
            a=uv.u0; b=uv.v0; c=uv.u1; d=uv.v1;
        }
        dst[n++]=Q{l,t,l+w*u,t+h*u,a,b,c,d,r,g,blue,alpha,r,g,blue,alpha,art>=0?4u:0u};
    };
    // A complete foreground Velvetdeep cap replaces this lit trunk only.
    // Its relay still follows the same flight and late-light budget.
    const auto moth=[&](){
        const unsigned treeCuts=n;
        const bool defer=light && light->count<=light->limit-light->cuts;
        if(defer) {
            dst=light->parts+light->count;
            n=0;
        }
        sporelight::lacewing(part,host&3,host&sporelight::west?-1.f:1.f,unsigned(q.y1));
        if(defer) {
            light->count+=n;
            n=treeCuts;
        }
    };
    if(q.tg==1.f && (host&sporelight::lit)!=0) {
        if(host&sporelight::relay)moth();
        return n;
    }
    constexpr unsigned bark=0xff5a3040, shade=0xff29182c, rim=0xffedac65;
    constexpr unsigned foliage[]={0,0xffaf98ee,0xff95e6e8,0xffc8dd90,0xffefbf95,0xffc1a6eb,
        0xff7aeac2,0xff518dc8,0xff51b796,0xffe57889,0xffee974f,0xffbce6fa,0xffc5d971,
        0xff4ba2ae,0xffc17950,0xffe997ca,0xff7ee7fa,0xff9184c4,0xffd1a560,0xff967a76,0xffff6b3c};
    if(stage==7){
        timber::handrail(part,unsigned(variant),q.bg==1.f);
        return n;
    }
    const Habit& tree=habits[sp-1];
    const bool small=stage==1, pine=tree.cut==1;
    const bool weep=sp==8||sp==6||sp==14;
    const bool fir=sp==13, willow=sp==8, chime=sp==9;
    const unsigned key=unsigned(variant);
    const auto color=timber::color(sp,key,foliage[sp]);
    const unsigned grain=sp>=19 ? 0xffa294aa : sp==11 ? 0xffb8cdff :
        fir ? 0xffb7d2d7 : chime ? 0xfff7cfb2 : weep ? 0xffc6dab7 : 0xffffffff;
    const float left=q.v1<0?-1.f:1.f;
    const float growth=small?.32f:stage==3?1.31f:1.f;
    const float vigor=.855f+.019f*((key>>2)&15u);
    const float ht=small?1.65f:tree.h*growth*vigor;
    const float girth=tree.base*growth*(.94f+.035f*((variant>>5)&3));
    const float wind=std::sin(q.y1*.02618f+(variant%43))*.16f;
    const float f=stage==4?std::abs(q.v1)/20.f:0.f;
    const float rise=std::cos(1.52f*f*f),run=left*std::sin(1.52f*f*f);
    for(int dir:{-1,1}){
        // Flare outwards from the buttress. Keep each root attached to
        // the main stem instead of leaving two upright posts beside it.
        const float toe=girth*(.94f+((key>>(dir<0?5:9))&3u)*.085f);
        part(dir<0?-toe:0.f,-.19f*girth,toe,.20f*girth,shade);
        part(dir<0?-toe*.77f:0.f,-.34f*girth,toe*.77f,.22f*girth,bark);
        if(weep)part(dir<0?-toe*.65f:0.f,-.55f*girth,toe*.65f,.23f*girth,0xff784954);
    }
    part(-girth*.7f,-.84f*girth,girth*1.4f,.85f*girth,grain,4);
    if(stage==5||stage==6||stage==4){
        part(-girth*.6f,-.78f*girth,1.23f*girth,.16f,rim);
        part(-girth*.28f,-.76f*girth,.67f*girth,.07f,bark);
        if(stage!=4){
            // Stepped rings and a radial split on the same cut before and
            // after pickup. A stump never promises a second payout.
            const float split=(key&4u?.2f:-.31f)*girth;
            part(-.59f*girth,-.829f*girth,1.18f*girth,.11f*girth,0xffce784b);
            part(-.397f*girth,-.853f*girth,.79f*girth,.135f*girth,0xffffce84);
            part(-.231f*girth,-.83f*girth,.458f*girth,.092f*girth,0xff9f5544);
            part(split,-.765f*girth,.069f*girth,.20f*girth,shade);
            if(stage==5)timber::cordwood(part,left,girth,key,color.sun,grain,q.bg==1.f);
            return n;
        }
    }
    if(host) {
        sporelight::paint(part,host,stage,sp,key,tree.cut,tree.spread,grain,color.sun,
                          girth,rise,run,left,wind,unsigned(q.y1),q.u1<=2);
        if(host&sporelight::relay)moth();
        return n;
    }
    // The green lower colour of the tree command is the wet-leaf bit.
    // This command is consumed here and never sent to a shader.
    const bool wet=q.bg==1.f;
    const float turns=q.y1*(1.f/240.f)+float(key&127u)*(1.f/128.f);
    const float tilt=std::abs(run);
    const float bend=tree.lean*growth*(.62f+.12f*((key>>11)&7u));
    auto axis=[&](float z){return (run*ht+left*z*bend+wind)*z;};
    int count=small?2:7;
    for(int i=0;i<count;i++){
        float z=i/float(count),step=ht/count;
        float wood=girth*(1-.42f*z)+tree.lean*growth*.17f*z;
        if(sp==10 && i>0 && i<4)wood+=girth*.37f;
        const bool knot=!small && (i==1+int((key>>4)%3u) || (stage==3 && i==5));
        // Keep the actual bark thickness when the stem goes from upright
        // to nearly horizontal. Adjacent cuts share a heartwood bridge
        // even at a transparent knot or at the end of the fall.
        const float at=axis(z), next=axis((i+1)/float(count));
        const float top=-rise*(z*ht+step);
        const float half=wood*.21f;
        const float depth=tilt*half;
        part(std::min(at,next)-half,top-.08f-depth,
             std::abs(at-next)+2*half,rise*step+.17f+2*depth,sp>=19?shade:bark);
        const float span=wood*rise+tilt*step;
        const float middle=at+run*step*.5f;
        const float end=tilt*std::max(0.f,wood-.32f)*.5f;
        part(middle-span*.5f,top-.19f-end,span,rise*step+.32f+2*end,
             grain,knot?4:((i+int(key>>8))%3 ? 5 : 6),left<0);
    }
    if(!small){
        // The notch belongs to the moving log. A second horizontal
        // stroke at the old height would float above the stump.
        const float cut=stage==4 ? axis(1.32f/ht) : 0.f;
        const float mark=-1.32f*rise-.18f*tilt;
        part(cut-.23f,mark,.46f,.18f,shade);
        part(cut-.24f,mark+.04f,q.u1<=2?.54f:.29f,.08f,rim);
    }
    // Group the sprays in pairs. Spend the remaining slots on inner
    // whorls, bronze chimes or the elbows of a few long falling limbs.
    const float scale=small?.41f:stage==3?1.15f:1.f;
    // Only these three mature families have four free outer forks.
    // Replace eight hidden flecks with four three-cut pendants (57/60).
    const bool tassels=(stage==2 || stage==3) && (sp==2 || sp==10 || sp==12);
    const float sweep=left*(.18f+.08f*((variant>>9)&3));
    for(int j=0;j<(small?4:8);j++){
        const float side=j%2?1.f:-1.f;
        const int layer=fir&&!small ? 3-j/2 : j/2;
        const float irregular=float((key>>(2*j))&3u)/3.f;
        const float fork=side==left ? .68f : 1.f;
        float z=1.f-layer*tree.drop;
        if (!small) {
            if(fir)z=1.f-layer*(.12f+irregular*.016f)-(side==left?.024f:0.f);
            if(chime)z=1.f-layer*.082f-(side==left?.086f:0.f)-.036f*irregular;
            if(willow)z=1.f-layer*.093f-(side==left?.05f:0.f)-.03f*irregular;
            if(sp==11)z-=side==left ? .067f : 0.f;
        }
        float reach=.18f+layer*.28f;
        if(sp==5||sp==7||sp==16)reach=1.f-layer*.19f;
        if(sp==15)reach=layer%2?.16f:1.f;
        if(sp==8||sp==2||sp==18)reach=layer==3?.74f:.28f+layer*.37f;
        float arm=side*tree.spread*reach;
        if(sp==3||sp==11)arm+=sweep*layer*(sp==3?.71f:.83f);
        if(sp==4)arm=side*tree.spread*(layer%2?.35f:.88f);
        if(fir)arm=side*(.055f+layer*.34f)*(.87f+.21f*irregular);
        if(chime) {
            constexpr float forks[]={.17f,.71f,1.41f,.85f};
            arm=side*forks[layer]*(.9f+.20f*irregular)*fork;
        }
        if(willow)arm*=.83f*fork;
        if(sp==3 || sp==6 || sp==11) arm*=.83f;
        const auto leaf=timber::spray(key,j,turns,wet);
        const float freeEnd=small?.33f:(.52f+.16f*layer);
        arm*=scale*leaf.reach;
        const float air=freeEnd*leaf.flutter;
        // Carry the same offsets into the fall. Project the bend into the
        // moving frame instead of redrawing a different crown at the chop.
        // The first whorl cannot float above the terminal shoot. Leave
        // a pixel of shared heartwood even on a narrow, leaning bellcap.
        const float lift=std::min((leaf.lift+.42f*side*air)*scale,
                                  (1.f-z)*ht+.08f-irregular*.28f*scale);
        const float x=axis(z)+(arm+air)*rise+wind*side+lift*run;
        const float y=-rise*(z*ht+lift)+(arm+air)*run-irregular*.28f*scale;
        const float widen=chime ? .53f+.077f*layer : willow ? .87f :
            pine ? .56f+layer*.19f : sp==3 || sp==6 ? .92f : 1.f;
        const float w=tree.w*scale*(.88f+.24f*irregular)*widen*leaf.breadth;
        const float d=tree.d*scale*(1.f+.11f*side*left)*(fir?1.21f:1.f)*leaf.depth;
        const float join=axis(z);
        const float tip=chime ? x+(join-x)*.14f : x;
        if(stage==4) {
            // The limb can reach above or below the stem as it falls.
            // Join the stem to the inner edge of the opaque crown core,
            // including when the trunk lies almost horizontal.
            const float stem=-rise*z*ht;
            const float endX=x+std::clamp(join-x,-.16f*w,.16f*w);
            const float endY=y+std::clamp(stem-y,-.08f*d,.08f*d);
            // Two shorter cuts on the longest open forks avoid a broad
            // rectangular slab behind the leaves. Four extra cuts, only
            // on families with a 55-instance fall pose.
            const bool split=(sp==4 || sp==15) ? layer%2==0 : sp==1 && layer>=2;
            const auto limb=[&](float x0,float y0,float x1,float y1) {
                part(std::min(x0,x1)-.07f,std::min(y0,y1)-.07f,
                     std::abs(x1-x0)+.14f,std::abs(y1-y0)+.14f,bark);
            };
            if(split) {
                const float midX=(join+endX)*.5f, midY=(stem+endY)*.5f;
                limb(join,stem,midX,midY);
                limb(midX,midY,endX,endY);
            } else limb(join,stem,endX,endY);
        } else if(!small && ((sp==7 || sp==16) ? layer<3 :
                  (sp==1 || sp==3 || sp==4 || sp==5 || sp==11 || sp==15) && layer>0)) {
            // A young fork grows up towards the light, then sideways.
            // Two overlapping cuts follow the same centreline. At most
            // six elbows on standing species with seven spare instances.
            const float sweepRise=(.12f+.035f*irregular)*scale;
            const float base=axis(std::clamp((-y-sweepRise)/ht,0.f,1.f));
            const float joint=base+(tip-base)*(.36f+.30f*irregular);
            const float width=.22f*scale;
            part(std::min(base,joint)-.08f,y+sweepRise,std::abs(joint-base)+.16f,width,bark);
            part(std::min(joint,tip)-.08f,y+.01f,std::abs(tip-joint)+.16f,width,shade);
        } else {
            // The finest sapling limb must span a pixel at compact pitches.
            part(std::min(tip,join)-.03f,y+.01f,std::abs(tip-join)+.14f,small?.125f:.18f*scale,bark);
        }
        if(!small){
            if(chime){
                // The lower fork carries two hanging seed bells. Their
                // brass reflections stay under the branch as it falls.
                const float elbow=x-arm*.28f*rise;
                part(elbow-.07f,y+.04f,.14f,.29f,color.shadow);
                if(layer==3){
                    const float strand=(.43f+irregular*.48f)*scale;
                    part(x-.0575f,y+.14f,.115f,strand,0xff955b53);
                    part(x-.077f,y+strand+.1f,.154f,.281f,0xffffcf81);
                }
            }else if(weep||sp==17||sp==18){
                const float length=(sp==8?1.45f+.32f*layer:sp==14?2.6f:1.12f)+irregular;
                const float strand=willow?.43f+.28f*irregular:.19f;
                // BOUGH 2 starts with two transparent atlas rows. Pull
                // the top under the crown without extending the tips.
                const float tuck=willow ? .32f*scale : 0.f;
                part(x+side*w*(willow?.12f:.17f)-strand*.5f,y-.12f*scale-tuck,
                    strand,length*rise+.24f+tuck,
                    willow?(layer%2?0xff6ab88c:0xff448b83):sp==17?shade:0xffaa7356,willow?2:-1,side<0);
            }else if(sp==15){
                part(x-w*.41f,y+.12f,w*.82f,.45f,0xffbb699c,3);
            }else if(sp==1||sp==7||sp==16){
                part(x-.075f,y-d*.22f,.15f,.15f*d+.24f*irregular,0xffccfaf6);
            }else if(pine && sp!=20){
                if(fir){
                    // The middle whorl grows through the stem. Draw the
                    // paired sprays from bottom to tip to close the gaps.
                    if(layer>0 && side<0)
                        part(join-w*.41f,y-d*.22f,w*.82f,d*.93f,color.shadow,1,left<0);
                    part(x-w*.48f,y-d*.26f,w*.94f,d*.94f,color.shadow,1,side<0);
                }else {
                    part(x-w*.55f,y-d*.54f,w,d*.77f,0xffeffdff,1,side<0);
                }
            }else if(!tassels){
                part(x-.09f,y+.09f*d,.18f,.12f*d+.19f+irregular*.24f,sp==19||sp==20?0xffff6435:rim);
            }
        }
        // Pale light on the upper whorl, a cooler shaded underside below.
        const unsigned tint=timber::leafTint(layer==3 ? color.shadow : color.sun,leaf.light,wet);
        // Dense interior beneath the textured spray. Preserve the negative
        // space between branches and the irregular tips of the atlas cut.
        const unsigned core=0xff000000u|((tint&0x00fefefeu)>>1);
        part(x-w*.20f,y-d*.12f,w*.40f,d*.26f,core);
        part(x-w*.51f,y-d*.50f,w,d,tint,tree.cut,side<0);
        if(tassels && layer>=2)
            timber::pendant(part,sp,x,y,w,d,scale,side,turns,irregular,layer,wet,1.f/u);
    }
    if(chime&&!small){
        const float shoulder=axis(.55f);
        part(shoulder-girth*.38f,-ht*.55f*rise,.25f*girth,.105f,rim);
    }
    if(weep||fir){
        part(axis(.62f)+.16f,-ht*rise*.64f,.12f,.24f,0xffffcd70);
        part(axis(.56f)-.33f,-ht*rise*.56f,.1f,.14f,0xffffeeae);
    }
    return n;
}
} // namespace eidolith::lumen
