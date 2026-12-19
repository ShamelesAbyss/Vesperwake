// SPDX-License-Identifier: Apache-2.0
// Shared integer pixel grammar. The caller supplies only resolved cells.
// One logical pixel per bank texel. Output is straight-alpha ARGB.
#ifdef __cplusplus
#pragma once
#include <cstdint>
#include <cstdlib>
namespace eidolith::aurora {
using uint = std::uint32_t;
using std::abs;
#define AURORA_FN inline
#else
#define AURORA_FN
#endif

AURORA_FN int wrap(int a,int period) {
    // Truncate toward zero on both targets, then normalise negative coordinates.
    int rest=a-(a/period)*period;
    return rest<0?rest+period:rest;
}
AURORA_FN int triangle(int a,int halfWidth) {
    return abs(wrap(a,halfWidth*2)-halfWidth);
}
AURORA_FN int phase(int index) {
    uint a=uint(index)*0x9e3779b9u;
    a=(a^(a>>15u))*0x85ebca6bu;
    return int((a^(a>>13u))&255u);
}

// Offset summits and layered skirts. Separate pitches prevent aligned trees.
AURORA_FN uint grove(int x,int altitude,int pitch,int layer,bool steppe) {
    int local=wrap(x,pitch);
    int seed=phase((x-local)/pitch+layer*537);
    if(layer==1 && seed%4==0) return 0u;
    int height=(layer==0?66:74)+seed%(layer==0?48:102);
    if(steppe) height=height*2/3;
    int down=height-altitude;
    if(down<0) return 0u;
    int dx=local-pitch/2+(seed%17)-8+triangle(altitude+seed,21)/6-2;
    int side=abs(dx);
    int skirt=wrap(down-side/2,10+layer*6);
    int tooth=phase((x+120000000)/3+down/13)%6;
    int width=down/4+skirt/2+3-tooth;
    if(width>pitch/2-10) width=pitch/2-10;
    if(side<=1+down/50) return layer==0?0xca403854u:0xfa191a34u;
    if(down>height*4/5 || side>width) return 0u;
    if(skirt<3 && side>width-5) return 0u;
    if(layer==0) return skirt>6?0xdf483d61u:0xd6383556u;
    if(skirt<6 && side>width-4 && dx>0) return steppe?0xe17e7996u:0xeb546980u;
    if(skirt<8) return 0xf0303a55u;
    return 0xf81d233fu;
}

AURORA_FN uint horizon(int x,int altitude,bool steppe) {
    int ridge=triangle(x,139)/2+triangle(x+44,57)/2+triangle(x-4,17)/3;
    int fog=altitude-ridge;
    uint nearTree=grove(x+11,altitude,103,1,steppe);
    if(nearTree!=0u) return nearTree;
    uint farTree=grove(x+29,altitude-8,53,0,steppe);
    if(farTree!=0u) return farTree;
    int hill=triangle(x+23,113)/3+triangle(x,38)/3;
    if(altitude<hill+8) return 0xf02b2949u;
    if(fog<6) return 0xd6423d60u;
    if(fog<10) return 0xb9ae7984u;
    if(fog<50) return fog<22?0xbf745270u:0x7b654568u;
    if(fog<52) return 0x679d6e86u;
    return 0u;
}

AURORA_FN uint chamber(int x,int y) {
    // Two receding colonnades in a band of cold vapour. Their contrast is
    // deliberately below the rim of real collidable terrain.
    int haze=triangle(y+triangle(x+17,66)/6,107);
    int bend=triangle(y+19,53)/6+triangle(y,13)/4;
    int nearWall=triangle(x+bend+19,74);
    int farWall=triangle(x+29-triangle(y,79)/9,43);
    int arch=triangle(y+21,83);
    int edge=5+arch*arch/319+triangle(y,9)/3;
    if(nearWall<edge) return 0xfb101229u;
    if(nearWall==edge) return 0xe32b3251u;
    // Broken arches on a third, distant plane. Their slits are atmosphere,
    // never bright enough to read as exposed Lumen or traversable platforms.
    int tower=triangle(x+14,31);
    int lintel=wrap(y+17,114);
    int crest=24+triangle(x+3,13)/2+tower/2;
    if(lintel>crest && tower<13 && lintel<94) {
        if(tower<2 && lintel>crest+5 && lintel<crest+14) return 0xf6927986u;
        if(lintel<crest+2) return 0xe5484164u;
        if(tower>8 || lintel<crest+19 || tower*2>lintel-crest-19)
            return 0xe52c2a4eu;
    }
    if(farWall<6+arch*arch/470) return 0xf41a1c3au;
    int mist=haze<64?64-haze:0;
    int glint=triangle(x+11,53)+triangle(y+17,45);
    if(glint<2) return 0xe9efb882u;
    if(glint<10) mist+=4*(10-glint);
    if(glint<16 && phase(x+y*61)==3) return 0xe49b869cu;
    return 0xef000000u+uint(30+mist/3)*65536u+uint(30+mist/2)*256u+uint(59+mist*2/3);
}

AURORA_FN uint stone(int x,int y,int detail) {
    // Long faults cut across the bank lattice. Pressure varies over tens of tiles.
    int drift=triangle(y+23,191)/3;
    int fold=triangle(x+triangle(x+30,97)/2+drift,217)/4+triangle(x-drift,61)/5;
    int shear=triangle(x+y/3,127)<14?9:0;
    int bed=wrap(y+fold+shear+triangle(x,17)/5,89);
    int split=wrap(x+2*y+triangle(y,17),167);
    if(split<3 && bed<60) return 0xcb0c1127u;
    if(bed==0 || bed==31 || bed==62) return 0xb10e1123u;
    if(bed==1 || bed==32) return split<70?0x756b84a1u:0x835e6285u;
    if(detail!=0 && bed>=63 && bed<66 && split>84 && split<122)
        return bed==63?0xafcf8c78u:0x9a644255u;
    if(bed<15) return 0x99303859u;
    if(bed<31) return 0x9b111932u;
    if(bed<48) return 0x5b354864u;
    if(bed<62) return 0x70403452u;
    return 0x97151b36u;
}

AURORA_FN uint pixel(int tx,int ty,int u,int v,uint cell,uint above,uint below,int detail) {
    int x=tx*24+u, y=ty*24+v;
    int depth=int((cell>>8u)&255u);
    if(depth>=128) depth-=256;
    bool steppe=(cell&65536u)!=0u;
    int id=int(cell&255u);
    int crown=int(above&255u), floorId=int(below&255u);
    if(id==3) {
        if(crown==0 && v<3) return 0u;
        if(floorId==0 && v>19) return 0u;
        return stone(x,y,detail);
    }
    if(id==1 || id==2) {
        if(id==1 && crown==0 && v<8) return 0u;
        int bed=wrap(y+triangle(x,73)/4+triangle(x,13)/4,37);
        if(bed<3) return 0xb3221b34u;
        if(bed==3) return 0x968e5c68u;
        return bed<16?0x8c352337u:0x7323263fu;
    }
    if(id!=0) return 0u;
    if(crown>=1 && crown<=3) {
        int hook=phase(tx+ty*31);
        int width=triangle(x,11);
        if(crown==3 && v<(width*width)/(7+hook%11)) return v<3?0xff15162eu:0xff303756u;
        if(crown!=3 && v<6+hook%15 && abs(u-9-triangle(v+hook,7)/2)<=1)
            return v<5?0xff916062u:0xfe694552u;
        if(detail!=0 && hook%3==0 && v<14 && abs(u-18+v/6)==0)
            return v==13?0xfff9bd84u:0xff52878cu;
    }
    if(floorId==1 && v>6) {
        int height=23-v;
        int blade=wrap(x+height/5,7);
        int stalk=(x+height/5-blade)/7;
        int length=phase(stalk)%(4+triangle(stalk,12))+2;
        if(blade<2 && height<length && u+height/5<24) return height>length-3?0xff93ccafu:0xff365869u;
        if(height<7 && abs(blade-3)<(7-height)/2) return 0xf244776fu;
        if(height<4 && blade!=5) return 0xf229414fu;
        if(detail!=0 && height==length && blade<2 && length>13 && u+height/5<24) return 0xffffc580u;
    }
    if(floorId==3 && depth>=1 && detail!=0 && phase(tx-ty*23)%5==0) {
        int h=23-v;
        int dx=u-9+h/4;
        if(h<5 && abs(u-15-h/3)<=1) return 0xff5b8195u;
        if(h<10 && abs(dx)<=2 && h+abs(dx)<11)
            return dx<0?0xff466586u:0xff79acbdu;
    }
    // Far scenery stays level over changes in the local surface.
    return depth<0?horizon(x,10*24-y,steppe):chamber(x,y);
}
#undef AURORA_FN
#ifdef __cplusplus
}
#endif
