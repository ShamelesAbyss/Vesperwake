// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>

namespace eidolith::lumen::sporelight {
// High bits of the transient viewport key. Rust has already checked the
// natural ledge, both lamp cells and whether the original bracket survives.
constexpr unsigned lit=4,spent=8,west=16,blocked=32,relay=64;
constexpr bool valid(int stage,unsigned host) noexcept {
    const unsigned state=host&~3u;
    if(!(host&3) || stage<1 || stage>4)return false;
    if(state==spent)return true;
    if(stage!=2 && stage!=3)return false;
    return state==blocked || (state&~(lit|west))==0 || (state&~west)==(lit|relay);
}

// Existing Lanternfen cells, remapped by the same combined-atlas path.
enum Cut { halo=7, roots, willow, reed, vane, train };
struct Window { int x,y,w,h; };
// Two individual scales from the Lanternfen moth. The lower pair hangs
// point-down. Both hinges stay together even in the narrowest upstroke.
constexpr Window cuts[]={{474,398,32,32},{170,434,24,24},{290,484,30,25},{86,398,24,24},
                         {312,436,10,11},{312,445,10,-9}};

// The receiver alone carries the link. Rust has already checked the donor
// three tiles away, its outside lamp and the air between the two trunks.
// Local time wraps at 240. Tick zero is also the still, open-wing pose.
template<class Part>
inline void lacewing(const Part& part,unsigned zone,float side,unsigned tick) noexcept {
    constexpr float turn=6.28318530718f/240.f;
    const float t=tick*turn;
    const float open=.5f+.5f*std::cos(t*15.f);
    auto across=[](float a){return 1.5f-.83f*std::sin(a);};
    auto height=[](float a){return 1.50f+.083f*std::sin(2*a)+.025f*std::sin(7*a);};
    const float x=across(t),z=height(t);
    auto dot=[&](float u,float v,float w,float h,unsigned c,int art=-1,bool flip=false) {
        part(side*(x+u)-w*.5f,-z-v-h*.5f,w,h,c,art,flip);
    };
    const unsigned glass=zone==1?0xc968fffd:zone==2?0xd5ffd470:0xd7cb91ff;
    const unsigned silk=zone==1?0xbbff8fda:zone==2?0xc169faff:0xc4ff96da;
    // Two delayed dust motes follow the actual curve through both turns.
    for(int i=1;i<=2;++i) {
        const float a=t-turn*i*19;
        const float d=i==1?.097f:.071f;
        dot(across(a)-x,height(a)-z-i*.061f,d,d,i==1?0xd9fff49e:glass);
    }
    dot(0,0,1.26f,.58f,0x64000000|(glass&0xffffff),halo);
    const float bank=std::cos(t);
    for(float s:{-1.f,1.f}) {
        const float reach=(.195f+.31f*open)*(1.f+s*bank*.09f);
        const float lift=.25f+.11f*(1.f-open);
        const bool flip=side*s>0;
        dot(s*reach*.34f,-.09f,reach*.68f,.29f,silk,train,flip);
        dot(s*reach*.53f,-.22f,.067f,.083f,0xffffbe7b);
        dot(s*reach*.5f,lift*.5f-.062f,reach,lift,glass,vane,flip);
        dot(s*reach*.68f,lift*.42f-.055f,.087f,.087f,0xfffffcca);
    }
    dot(0,-.012f,.16f,.38f,0xff31183e);
    dot(0,-.063f,.083f,.19f,0xffff9e59);
    dot(-.033f*bank,.126f,.13f,.12f,0xfffffbdc);
}

// Above the original buttress or stump, budget at most 8 stem cuts, 2
// notch marks, 23 crown cuts and 20 for the living bracket and its visitor.
// A falling tree keeps its crown but never advertises a fresh harvest.
template<class Part>
inline void paint(const Part& part,unsigned host,int stage,int species,unsigned key,
                  int cut,float spread,unsigned grain,unsigned sun,float girth,
                  float rise,float run,float lean,float wind,unsigned tick,bool chipped) noexcept {
    const unsigned zone=host&3;
    const bool bare=host&spent, awake=host&lit;
    const float side=host&west?-1.f:1.f;
    const float skew=key&0x8000?1.f:-1.f;
    const float old=stage==3?1.17f:1.f;
    const float span=old*(.81f+.08f*spread+.017f*((key>>8)&7)+.03f*(species%3));
    const float top=(zone==2?2.79f:zone==3?2.76f:3.06f)
        +.034f*((key>>11)&7)+(stage==3?1.24f:0.f);
    const float tilt=std::abs(run);
    const float drift=lean*(.07f+.022f*((key>>2)&7))+wind*.44f;
    const float beat=std::abs(30-int((tick+key)%60))/30.f;
    const float sap=std::abs(60-int((tick+key)%120))/60.f;
    constexpr unsigned shade=0xff19132e,rind=0xff563451,wood=0xff966056;
    constexpr unsigned pearl=0xfffff8cf,rim=0xffedac65;
    const unsigned heart=zone==1?0xff52fdda:zone==2?0xffffbe59:0xffb79bff;
    const unsigned inner=zone==1?0xff196077:zone==2?0xffa25046:0xff634cb1;
    const unsigned tip=zone==1?0xffc7ffff:zone==2?0xffffcc85:0xff89f8ff;
    const unsigned cap=zone==1?0xff3991a5:zone==2?0xffec864f:0xff8891e5;
    const unsigned reflected=awake?tip:bare?0xff84677e:cap;
    const unsigned phase=(tick+key)%240;
    // Branch coordinates are in tiles from the moving pivot. The four
    // heartwood bridges meet even at the last, nearly horizontal fall pose.
    auto axis=[&](float z){return run*z+drift*z/top;};
    auto stamp=[&](float x,float z,float w,float h,unsigned color,int art=-1) {
        const float cx=axis(z)+x*rise,cy=x*run-z*rise;
        const float width=w*rise+h*tilt,height=h*rise+w*tilt;
        part(cx-width*.5f,cy-height*.5f,width,height,color,art,x<0);
    };
    // A journaled sapling has no bracket, lamp socket or axe mark.
    if(stage==1) {
        stamp(0,.65f,.14f,1.30f,rind);
        stamp(0,.66f,.22f,1.28f,grain,5);
        stamp(0,1.18f,.44f,.28f,inner);
        stamp(0,1.46f,.91f,.87f,sun,cut);
        if(zone==1) {
            stamp(0,1.20f,1.21f,.62f,cap,0);
            stamp(0,1.14f,.92f,.08f,tip);
        } else if(zone==2) {
            stamp(0,1.45f,1.38f,.89f,cap,willow);
        } else {
            stamp(0,1.49f,.21f,.62f,cap);
            stamp(0,1.82f,.12f,.24f,tip);
        }
        return;
    }
    for(int i=0;i<4;++i) {
        const float a=i*top*.25f,b=(i+1)*top*.25f;
        const float r=girth*(.31f-.033f*i);
        part(std::min(axis(a),axis(b))-r,-b*rise-r,
             std::abs(axis(a)-axis(b))+2*r,(b-a)*rise+(i?2.f:1.f+tilt)*r,shade);
        stamp(0,(a+b)*.5f,girth*(1.f-i*.105f),b-a+(i?.13f:0.f),grain,
              i==1+int((key>>4)&1)?4:i==0?6:5);
    }
    const float mark=-1.32f*rise-.18f*tilt;
    part(axis(1.32f)-.23f,mark,.46f,.18f,shade);
    part(axis(1.32f)-.24f,mark+.04f,chipped?.54f:.29f,.08f,rim);
    // Each crown retains a living spray of the host's original species.
    // Flooded Clay: a vaulted bell, a curtain of fine roots, two weeping
    // feeder shelves at uneven heights. Dew brightens along the cap rim.
    if(zone==1) {
        const float spreadZ=.07f*(int((key>>5)%3)-1);
        const float w=span*(2.35f+spreadZ),h=old*(.51f+.08f*(key%3));
        stamp(0,top,w*1.46f,h*3.7f,awake?0x655afadf:0x3834d3e6,halo);
        stamp(0,top-.44f,w*.79f,1.04f,0xffffe5e5,roots);
        stamp(0,top-.04f,w,.27f,shade);
        stamp(0,top+.07f,w*.87f,h*.67f,inner);
        stamp(0,top+.13f,w*.75f,h*.68f,cap);
        stamp(0,top+.26f,w*.71f,h,reflected,0);
        stamp(skew*.23f,top+.38f,w*.62f,h*.87f,sun,cut);
        stamp(0,top+.01f,w,.09f,heart);
        stamp(-skew*w*.18f,top+.07f,w*.31f,.085f,tip);
        stamp(0,top-.13f,w*.74f,.08f,inner);
        stamp(0,top-.22f,w*.47f,.10f,reflected);
        for(float s:{-1.f,1.f}) {
            const float x=s*span*(skew==s?1.21f:.97f);
            const float z=top-(skew==s?.31f:.59f)+spreadZ;
            stamp(x*.5f,z,std::abs(x)+.11f,.13f,rind);
            stamp(x,z-.31f,.69f,.73f,0xffeed4ff,roots);
            stamp(x,z+.04f,.88f,.21f,inner);
            stamp(x,z+.19f,1.15f,.63f,reflected,0);
            stamp(x,z-.03f,.82f,.08f,tip);
            stamp(x,z-.16f,.12f,.27f+.16f*(s<0?beat:1-beat),heart);
        }
    } else if(zone==2) {
        // Unstable Sand: a pair of swept ochre combs. A central seedling
        // leans through the fan rather than following the outer branches.
        stamp(0,top-.06f,3.85f,2.21f,awake?0x70ffab49:0x3cec6942,halo);
        stamp(0,top+.29f,1.68f,1.13f,sun,willow);
        stamp(0,top,.82f,.65f,inner,cut);
        stamp(0,top+.22f,.17f,.73f,rim);
        stamp(0,top+.64f,.14f,.26f,pearl);
        for(float s:{-1.f,1.f}) {
            const float x=s*span*(skew==s?1.01f:.77f);
            const float z=top-(skew==s?.16f:.35f)+.065f*(key%3);
            const float plume=(s==skew?1.02f:.7f)+.06f*beat;
            stamp(x*.5f,z,std::abs(x)+.18f,.24f,rind);
            stamp(x*.54f,z+.055f,std::abs(x),.09f,wood);
            stamp(x,z+.26f,.24f,.71f,wood);
            stamp(x*1.26f,z+.36f,.61f,.19f,rim);
            stamp(x*1.47f,z+.56f,.16f,.56f,cap);
            stamp(x*1.47f,z+.84f,.12f,.23f,heart);
            stamp(x*.92f,z+plume*.49f,1.15f,plume*1.47f,reflected,3);
            stamp(x*.65f,z+.14f,1.22f,.63f,cap,cut);
            stamp(x*.79f,z+.48f,.09f,.43f,tip);
        }
    } else {
        // Deep Crystal: one tall faceted spine between a pair of low
        // asymmetric lances. The moving caustic stays inside the glass.
        stamp(0,top,3.65f,2.91f,awake?0x7652edff:0x5c9670ff,halo);
        stamp(0,top-.08f,1.72f,1.13f,sun,cut);
        for(int i=-1;i<=1;++i) {
            const float x=span*i*(i==skew?.87f:.69f);
            const float root=top-(i?i==skew?.31f:.53f:.43f);
            const float h=old*(i?i==skew?1.04f:.86f:1.25f);
            const float w=i?.44f:.66f;
            if(i)stamp(x*.5f,root,std::abs(x)+.08f,.19f,rind);
            stamp(x,root+h*.39f,w,h*.85f,inner);
            stamp(x,root+h*.46f,w*.64f,h*.81f,bare?0xff806ba1:0xff8174cb);
            stamp(x-w*.16f,root+h*.54f,w*.22f,h*.83f,awake?pearl:tip);
            stamp(x,root+h*.92f,w*.35f,h*.29f,awake?tip:heart);
            stamp(x,root+h*1.08f,w*.19f,.13f,pearl);
            stamp(x,root+h*(.32f+.31f*(i==0?sap:1-sap)),w*.8f,.09f,tip);
        }
        stamp(0,top-.48f,1.46f,.66f,cap,2);
    }

    // The mushroom is attached above the axe notch. A broken shelf
    // persists on tapped wood. No lamp can put the gills back.
    const float z=1.84f+.027f*((key>>1)%3);
    const float base=side*girth*.26f;
    if(bare) {
        stamp(base,z,.38f,.22f,rind);
        stamp(base+side*.14f,z-.05f,.32f,.11f,wood);
        stamp(base+side*.22f,z-.12f,.09f,.16f,rind);
        return;
    }
    const float radius=awake?1.19f+.12f*sap:.69f;
    const float x=base+side*radius*.46f;
    const float high=awake?.19f+.07f*beat:.08f;
    stamp(x,z,radius*2.3f,1.76f,(awake?0x96000000:0x4c000000)|(heart&0xffffff),halo);
    if(host&relay) {
        // Shorter gills clear the flight path. Six cuts for the shelf
        // including its halo, fourteen for the visitor in place of spores.
        stamp(x,z,radius+.15f,.24f+high,shade);
        stamp(x,z+.08f,radius+.03f,.17f+high,inner);
        stamp(x,z+high,radius*.83f,.17f,cap);
        stamp(x,z+high+.09f,radius*.87f,.27f,tip,3);
        stamp(x,z-.06f,radius*.92f,.11f,heart);
        // drawTree places the visitor independently of the cave wall.
        return;
    }
    stamp(side*.21f,z-.09f,.48f,.24f,wood);
    stamp(x,z,radius+.15f,.24f+high,shade);
    stamp(x,z+.08f,radius+.03f,.17f+high,inner);
    stamp(x,z+high,radius*.83f,.17f,cap);
    stamp(x,z+high+.09f,radius*.57f,.12f,tip);
    stamp(x,z+high+.12f,radius*.88f,.30f,tip,3);
    stamp(x,z+.03f,radius+.09f,.09f,heart);
    stamp(x,z-.08f,radius*.85f,.10f,reflected);
    stamp(x,z-.17f,radius*.59f,.10f,inner);
    stamp(x+side*radius*.25f,z+.08f,.15f,.09f,pearl);
    if(awake) {
        for(int i=-1;i<=1;++i) {
            const float d=phase%60/60.f;
            const float up=std::fmod(d+(i+1)*.333f,1.f);
            const float drop=x+i*radius*.28f;
            stamp(drop,z-.16f,.09f,.20f+.19f*up,tip);
            stamp(drop+side*.24f*up,z+.42f+.72f*up,.083f,.084f,
                  (unsigned(241-130*up)<<24)|(pearl&0xffffff));
            stamp(drop,z-.27f-.095f*up,.075f,.10f,pearl);
        }
    } else if(!(host&blocked)) {
        // A creeping hypha ends in an open curl at the side of the stem.
        // It never paints a pretend lamp over the actual placement cell.
        stamp(side*.88f,.96f,1.12f,1.01f,(0x47000000u|(heart&0xffffff)),halo);
        stamp(base+side*.21f,z-.33f,.125f,.59f,reflected);
        stamp(base+side*.34f,z-.57f,.41f,.11f,reflected);
        stamp(base+side*.49f,z-.69f,.115f,.32f,heart);
        stamp(base+side*.64f,z-.78f,.42f,.11f,heart);
        stamp(base+side*.81f,z-.88f,.105f,.29f,tip);
        stamp(base+side*.38f,z-.86f,.32f,.11f,tip);
        stamp(base+side*.29f,z-.95f,.105f,.26f,heart);
    }
}
} // namespace eidolith::lumen::sporelight
