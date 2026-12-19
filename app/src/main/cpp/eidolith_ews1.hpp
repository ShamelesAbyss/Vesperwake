// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstddef>
#include <cstdint>
namespace eidolith::ews {
struct Revision {
    std::uint64_t surface, world, viewport, frame, art;
};
constexpr bool same(Revision a, Revision b) noexcept {
    return a.surface==b.surface && a.world==b.world && a.viewport==b.viewport &&
           a.frame==b.frame && a.art==b.art;
}
struct Rect { std::int32_t x,y,w,h; };
struct Scene { Rect actor; std::int32_t aimX,aimY,hp,maxHp; bool actorVisible,aimVisible; };
struct Item { std::int32_t x,y,w,h,id,r,g,b; };
static_assert(sizeof(Item)==32 && offsetof(Item,id)==16);
struct Frame {
    Revision revision{};
    std::int32_t width=0,height=0;
    Scene scene{};
    std::array<Item,1033> items{};
    std::size_t count=0;
};
constexpr std::uint32_t u32(const std::uint8_t* p) noexcept {
    return std::uint32_t(p[0]) | (std::uint32_t(p[1])<<8) |
           (std::uint32_t(p[2])<<16) | (std::uint32_t(p[3])<<24);
}
constexpr std::uint64_t u64(const std::uint8_t* p) noexcept {
    return u32(p) | (std::uint64_t(u32(p+4))<<32);
}
constexpr std::int32_t i32(const std::uint8_t* p) noexcept {
    const auto x=u32(p);
    return x<=0x7fffffffu?std::int32_t(x):std::int32_t(std::int64_t(x)-0x100000000ll);
}
constexpr bool coord(std::int64_t a) noexcept { return a>=-32768 && a<=32768; }
constexpr bool decode(const std::uint8_t* p,std::size_t size,Revision wanted,Frame& out) noexcept {
    constexpr std::size_t header=68, actor=28, aim=12, chunk=272, terrainHead=12;
    if(!p || size<header+actor+aim+terrainHead || size>header+actor+aim+terrainHead+16*chunk ||
       u32(p)!=0x31535745 || u32(p+4)!=1) return false;
    const Revision r{u64(p+8),u64(p+16),u64(p+24),u64(p+32),u64(p+40)};
    if(!same(r,wanted) || !r.surface || !r.world || !r.viewport || !r.art ||
       ((r.surface|r.world|r.viewport|r.frame|r.art)>>63)!=0) return false;
    const auto w=i32(p+48),h=i32(p+52);
    const auto t=u32(p+56);
    if(w<1||h<1||w>192||h>128||u32(p+60)!=actor||u32(p+64)!=aim||
       t<terrainHead||t>terrainHead+16*chunk||size!=header+t+actor+aim) return false;
    const auto* terrain=p+header;
    const auto n=u32(terrain+8);
    if(i32(terrain)!=w||i32(terrain+4)!=h||n>16||t!=terrainHead+chunk*n) return false;
    const auto* ac=terrain+t; const auto* target=ac+actor;
    const Rect box{i32(ac),i32(ac+4),i32(ac+8),i32(ac+12)};
    const auto hp=i32(ac+16),maxHp=i32(ac+20),ax=i32(target),ay=i32(target+4);
    if(!coord(box.x)||!coord(box.y)||box.w<=0||box.h<=0||box.w>32768||box.h>32768||
       !coord(std::int64_t(box.x)+box.w)||!coord(std::int64_t(box.y)+box.h)||
       !coord(ax)||!coord(ay)||u32(ac+24)>1||u32(target+8)>1||
       maxHp<1||maxHp>1000000||hp<0||hp>maxHp) return false;
    Frame next{};
    next.revision=r; next.width=w; next.height=h;
    next.scene={box,ax,ay,hp,maxHp,u32(ac+24)==1,u32(target+8)==1};
    for(std::size_t j=0;j<n;j++) {
        const auto* base=terrain+terrainHead+j*chunk;
        const auto l=i32(base),top=i32(base+4),right=i32(base+8),bottom=i32(base+12);
        const std::int64_t dx=std::int64_t(right)-l,dy=std::int64_t(bottom)-top;
        if(dx<=0||dx!=dy||dx%8||dx>8*16384||right<=0||bottom<=0||l>=w||top>=h) return false;
        for(std::size_t k=0;k<j;k++) {
            const auto* prev=terrain+terrainHead+k*chunk;
            if(l<i32(prev+8)&&i32(prev)<right&&top<i32(prev+12)&&i32(prev+4)<bottom) return false;
        }
        const auto pitch=std::int32_t(dx/8);
        for(int k=0;k<64;k++) {
            const auto id=i32(base+16+k*4);
            if(id<-1||id>=240) return false;
            if(id<0) continue;
            const auto x=l+k%8*pitch,y=top+k/8*pitch;
            if(x>=w||y>=h||x+pitch<=0||y+pitch<=0) continue;
            next.items[next.count++]={x,y,pitch,pitch,id,0,0,0};
        }
    }
    out=next;
    return true;
}
constexpr bool compose(Frame& f) noexcept {
    if(f.width<32||f.height<24||f.width>192||f.height>128||f.count>1024) return false;
    auto add=[&](std::int64_t x,std::int64_t y,std::int64_t w,std::int64_t h,int r,int g,int b) {
        auto right=x+w,bottom=y+h;
        if(x<0)x=0;
        if(y<0)y=0;
        if(right>f.width)right=f.width;
        if(bottom>f.height)bottom=f.height;
        if(x<right&&y<bottom)
            f.items[f.count++]={int(x),int(y),int(right-x),int(bottom-y),-2,r,g,b};
    };
    const auto& s=f.scene;
    if(s.maxHp<1||s.maxHp>1000000||s.hp<0||s.hp>s.maxHp) return false;
    if(s.actorVisible) {
        std::int64_t x=s.actor.x,y=s.actor.y,w=s.actor.w,h=s.actor.h;
        if(w<=0||h<=0) return false;
        add(x,y,w,h,36,23,59);
        if(w>=4&&h>=6) { add(x+1,y+h/3,w-2,h-h/3-1,74,143,179); add(x+w/2,y+1,1,1,247,176,87); }
    }
    if(s.aimVisible) {
        std::int64_t x=s.aimX,y=s.aimY;
        add(x-6,y,4,1,247,176,87); add(x+3,y,4,1,247,176,87);
        add(x,y-6,1,4,247,176,87); add(x,y+3,1,4,247,176,87);
    }
    const int w=f.width<84?f.width-16:68;
    add(8,8,w,8,36,23,59); add(9,9,(std::int64_t(w-2)*s.hp)/s.maxHp,6,74,143,179);
    return true;
}
}
