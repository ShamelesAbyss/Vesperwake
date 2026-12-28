// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <algorithm>
#include <cstdlib>
#include <iterator>

namespace eidolith::lumen::brineglass {
inline constexpr unsigned kBudget=96;

namespace detail {
constexpr unsigned ink=0x201a39,rust=0x9f3e46,copper=0xff743e,gold=0xffbe55,
                   cream=0xfff4bf,reef=0x087492,glow=0x36f2d5,pearl=0xf1fff5;
struct Cut { int x,y,w,h; unsigned color; };

// Twentieths of a tile about the end of the salvage line. The far side
// carries a thick brass rim, a rolled seam and a light behind the glass.
constexpr Cut shell[]={
    {-2,-10,4,3,gold},{-1,-9,2,3,ink},
    {-9,-4,11,6,ink},{-8,-6,9,3,ink},{-6,-8,6,3,ink},
    {-8,-4,9,5,rust},{-7,-6,7,6,copper},{-6,-7,6,3,copper},
    {-6,-7,4,1,gold},{-7,-6,2,1,cream},{-1,-6,1,6,gold},{-2,-5,1,5,rust},
    {-8,-3,1,3,gold},{-9,0,11,2,rust},{-9,0,11,1,gold},{-8,1,1,1,cream},{-3,1,1,1,cream},
    {-6,-6,3,5,gold},{-7,-5,5,3,gold},{-6,-5,3,3,ink},{-6,-5,2,1,pearl},{-5,-4,2,2,glow}};

// The doubled copper appears only on Rust's hooked offer.
constexpr Cut catchPair[]={
    {6,-12,4,4,ink},{7,-13,2,5,rust},{7,-12,3,3,copper},
    {7,-13,2,2,gold},{7,-13,1,1,cream},{9,-10,1,2,rust},
    {3,-10,4,3,ink},{4,-11,2,4,rust},{3,-10,3,2,copper},
    {4,-11,2,2,gold},{4,-11,1,1,cream},{5,-8,1,1,copper}};
constexpr int vents[]={-9,-5,-7};
} // namespace detail

// Draw just the visitor. The cast publishes its surface and measured
// water column, and Kotlin draws the chain to the same 60% depth.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float tile,
              int hand,unsigned tick,bool reducedMotion,bool hooked,unsigned fill) noexcept {
    using namespace detail;
    if(!dst || room<kBudget || (hand!=1 && hand!=-1) || fill<4 || fill>15 ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && tile>=1 && tile<=2048 &&
         x>-tile/2 && x<width+tile/2 && y<height && y+tile*(1+fill/15.f)>0))return 0;
    const float pitch=tile/20,hook=y+tile*(1+fill/15.f)*.60f;
    const int t=reducedMotion?0:int(tick%240);
    const int lift=hooked?-1:1;
    unsigned n=0;
    auto mark=[&](Cut p,int alpha=255) {
        if(hand<0)p.x=-p.x-p.w;
        p.y+=lift;
        const float r=((p.color>>16)&255)/255.f,g=((p.color>>8)&255)/255.f;
        const float b=(p.color&255)/255.f,a=alpha/255.f;
        dst[n++]={x+p.x*pitch,hook+p.y*pitch,x+(p.x+p.w)*pitch,hook+(p.y+p.h)*pitch,
                  0,0,0,0,r,g,b,a,r,g,b,a,0u};
    };

    // Air escapes around the bell. Even the highest glint stays under
    // the waterline in the shallowest admitted shaft (19/15 tiles).
    int offset=0;
    for(int vent:vents) {
        const int age=(t+offset)%60;
        const int top=-6-age/7,left=vent+age/30;
        const int light=std::min({age,60-age,12})*16;
        offset+=20;
        if(!light)continue;
        mark({left,top,2,2,glow},light/3);
        mark({left,top,1,1,pearl},light);
    }

    const int step=t/15%2;
    // Reel in two links on the haul cue. Together with the rising shell
    // the pearl clears the peeking pose by four pixels at equal phase.
    const int dip=(std::abs(t%80-40)<20?1:0)-(hooked?2:0);
    const int pulse=std::abs(t%60-30);
    mark({-10,3+dip,5,5,glow},(hooked?46:25)+pulse);
    mark({-9,4+dip,5,3,glow},38+2*pulse);
    for(const auto& p:shell)mark(p);

    // Opposed leg pairs keep their shoulders attached as their tips kick.
    const Cut legs[]={
        {-5,2,3,2,ink},{-5,4,2,2,reef},{-5,6-step,1,1,glow},
        {-2,3,2,2,reef},{-2,5,1,2,glow},{-3,6+step,1,1,pearl},
        {2,3,2,2,reef},{3,5,1,2,glow},{4,7-step,1,1,pearl},
        {4,2,3,2,ink},{6,4,2,2,reef},{7,5+step,1,1,glow}};
    for(const auto& p:legs)mark(p);
    const int peek=hooked?0:1;
    const Cut body[]={
        {-2,0,8,4,ink},{-3,1,10,2,reef},{-2,1,8,2,glow},{-1,2,6,2,reef},
        {1,2,2,1,ink},{0,3,4,1,glow},{1,4,2,1,ink},
        {-1,-3+peek,3,4,ink},{3,-3+peek,3,4,ink},
        {-1,-3+peek,2,2,pearl},{3,-3+peek,2,2,pearl},
        {0,-2+peek,1,1,ink},{4,-2+peek,1,1,ink},{0,0,1,1,glow},{4,0,1,1,glow}};
    for(const auto& p:body)mark(p);

    const int pinch=hooked?0:step;
    const Cut claw[]={
        {5,1,3,2,reef},{7,-1,2,4,glow},{7,-2,2,1,pearl},{6,-5,4,4,rust},{6,-4,4,2,copper},
        {5+pinch,-6,2,3,copper},{8,-7,2,3,copper},{5+pinch,-7,1,1,cream},{9,-8,1,1,cream},
        {5+pinch,-6,1,2,gold},{9,-7,1,2,gold},{7,-4,2,1,gold}};
    for(const auto& p:claw)mark(p);
    if(hooked) {
        for(const auto& p:catchPair)mark(p);
        mark({3,-14,1,3,cream},105+5*pulse);
        mark({2,-13,3,1,cream},105+5*pulse);
    }

    const Cut lamp[]={
        {-9,1,1,3+dip,gold},{-9,3+dip,2,1,cream},{-10,5+dip,4,2,glow},
        {-9,4+dip,2,4,glow},{-9,5+dip,2,2,pearl}};
    for(const auto& p:lamp)mark(p);
    static_assert(2*std::size(vents)+2+std::size(shell)+std::size(legs)+std::size(body)+
                  std::size(claw)+std::size(catchPair)+2+std::size(lamp)<=kBudget);
    return n;
}
} // namespace eidolith::lumen::brineglass
