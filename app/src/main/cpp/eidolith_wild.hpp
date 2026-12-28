// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cmath>
#include "eidolith_reed_bank.hpp"
#include "eidolith_bestiary.hpp"
#include "eidolith_nightjar.h"
#include "eidolith_cloudbreak.h"
#include "eidolith_swoop.h"
#include "eidolith_kilnwing.h"
#include "eidolith_brineglass.h"
#include "eidolith_chandelier.h"
#include "eidolith_hollow_sun.h"
#include "eidolith_whalefall.h"
#include "eidolith_siltbell.h"
#include <algorithm>
namespace eidolith::lumen {
// WLD1. Twelve immutable values, no native actor handles or simulation.
// Attachment geometry is emitted atomically. Lower tiers lose glints first.
constexpr unsigned kWildCommand=8;
template<class Q> unsigned drawWild(const Q& q,Q* dst,unsigned room,float width,float height,
                                     foundry::Playback* playback=nullptr) noexcept {
    const float v[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float a:v) if(!std::isfinite(a)||std::abs(a)>20000000) return 0;
    if(!dst || q.x1<1 || q.x1>2048 || q.y1<0 || q.y1>=240)return 0;
    if(q.ba==14 || q.ba==15){
        static_assert(siltbell::kBudget<=kReedBudget);
        if((q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1) ||
           q.u0!=std::floor(q.u0) || q.v0!=std::floor(q.v0) || q.u1!=std::floor(q.u1))return 0;
        return siltbell::draw(dst,room,width,height,q.x0,q.y0,q.x1,
            int(q.u0),int(q.v0),int(q.u1),unsigned(q.y1),q.tr==0,q.ba==15);
    }
    if(q.ba==12 || q.ba==13){
        static_assert(whalefall::kBudget<=kReedBudget);
        if((q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1) ||
           q.u0!=std::floor(q.u0) || q.v0!=std::floor(q.v0))return 0;
        return whalefall::draw(dst,room,width,height,q.x0,q.y0,q.x1,
            int(q.u0),int(q.v0),unsigned(q.y1),q.tr==0,q.ba==13);
    }
    if(q.ba==10 || q.ba==11){
        static_assert(hollow_sun::kBudget<=kReedBudget);
        if((q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1) ||
           q.u0!=std::floor(q.u0) || q.v0!=std::floor(q.v0))return 0;
        return hollow_sun::draw(dst,room,width,height,q.x0,q.y0,q.x1,
            int(q.u0),int(q.v0),unsigned(q.y1),q.tr==0,q.ba==11);
    }
    if(q.ba==9){
        static_assert(chandelier::kBudget<=kReedBudget);
        if((q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1) ||
           q.u0!=std::floor(q.u0) || q.v0!=std::floor(q.v0) ||
           q.u1!=std::floor(q.u1) || q.v1!=std::floor(q.v1) || q.tg!=std::floor(q.tg) ||
           q.tb!=std::floor(q.tb))return 0;
        return chandelier::draw(dst,room,width,height,q.x0,q.y0,q.x1,
            int(q.u0),int(q.v0),int(q.u1),int(q.tg),int(q.tb),unsigned(q.y1),q.tr==0,int(q.v1));
    }
    if(q.ba==8){
        static_assert(brineglass::kBudget<=kReedBudget);
        if((q.u0!=0 && q.u0!=1) || std::abs(q.v0)!=1 ||
           (q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1) ||
           q.tg<4 || q.tg>15 || q.tg!=std::floor(q.tg))return 0;
        return brineglass::draw(dst,room,width,height,q.x0,q.y0,q.x1,int(q.v0),
            unsigned(q.y1),q.tr==0,q.u0==1,unsigned(q.tg));
    }
    if(q.ba==7){
        static_assert(kilnwing::kBudget<=kReedBudget);
        if((q.u0!=0 && q.u0!=1) || std::abs(q.v0)!=1 ||
           (q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1))return 0;
        return kilnwing::draw(dst,room,width,height,q.x0,q.y0,q.x1,int(q.v0),
            unsigned(q.y1),q.tr==0,q.u0==1);
    }
    if(q.ba==6){
        static_assert(swoop::kBudget<=kReedBudget);
        if((q.u0!=0 && q.u0!=1) || std::abs(q.v0)!=1 || q.y1>=18 ||
           (q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1))return 0;
        return swoop::draw(dst,room,width,height,q.x0,q.y0,q.x1,unsigned(q.y1),
            int(q.v0),q.u0==1,q.tr==1);
    }
    if(q.ba==5){
        static_assert(cloudbreak::kBudget<=kReedBudget);
        if((q.u0!=0 && q.u0!=1) || std::abs(q.v0)!=1 ||
           (q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1))return 0;
        return cloudbreak::draw(dst,room,width,height,q.x0,q.y0,q.x1,int(q.v0),
            unsigned(q.y1),q.tr==0,q.u0==1);
    }
    if(q.ba==4){
        static_assert(nightjar::kBudget<=kReedBudget);
        if(q.u0<0 || q.u0>4 || q.u0!=std::floor(q.u0) || std::abs(q.v0)!=1 ||
           (q.tr!=0 && q.tr!=1) || q.y1!=std::floor(q.y1))return 0;
        return nightjar::draw(dst,room,width,height,q.x0,q.y0,q.x1,int(q.v0),
            unsigned(q.y1),q.tr==0,nightjar::Pose(unsigned(q.u0)));
    }
    if(q.ba==3)return drawAtlasAnimal(q,dst,room,width,height,playback);
    if(q.ba==2)return drawReedBank(q,dst,room,width,height);
    if(q.ba!=1||q.u0<1||q.u0>3||room<48)return 0;
    const int kind=int(q.u0);
    const float u=q.x1,dir=q.v0<0?-1.f:1.f;
    if(q.x0< -3*u||q.x0>width+3*u||q.y0< -3*u||q.y0>height+3*u)return 0;
    const float t=q.y1*.02617994f,beat=std::sin(t*8);
    const bool fold=q.v1==1 && q.u1==2, alarm=q.u1==3;
    unsigned n=0;
    auto part=[&](float x,float y,float w,float h,unsigned c,unsigned d=0){
        if(!d)d=c;
        auto ch=[](unsigned a,int b){return ((a>>b)&255)/255.f;};
        float l=q.x0+(dir<0?-x-w:x)*u,top=q.y0+y*u;
        dst[n++]={l,top,l+w*u,top+h*u,0,0,0,0,ch(c,16),ch(c,8),ch(c,0),ch(c,24),
            ch(d,16),ch(d,8),ch(d,0),ch(d,24),0u};
    };
    constexpr unsigned ink=0xff17162e,brass=0xffffb053,moon=0xfffdf5cd,jade=0xff5effd4;
    if(kind==1){
        for(int side:{-1,1})for(int j=0;j<7;++j){
            float span=j*.21f;
            float x=fold?-.12f-j*.082f:side*span-.12f;
            float y=fold?-.15f+j*.07f:-span*(.48f+.52f*beat+(alarm?.28f:0))+std::max(0,j-4)*.13f;
            part(x,y,.27f,.56f-.05f*j,ink,0xff402747);
            part(x,y,.27f,.09f,alarm?moon:brass);
        }
        part(-.42f,-.09f,.81f,.41f,ink); part(.11f,-.27f,.37f,.33f,ink);
        part(.35f,-.16f,.31f,.11f,brass);part(.27f,-.21f,.09f,.09f,moon);
        part(-.53f,.21f,.28f,.24f,brass);
        for(int s:{-1,1})part(-.38f+s*.17f,.29f,.14f,fold?.2f:.41f,ink);
    }else if(kind==2){
        part(-.86f,-.74f,1.72f,1.48f,0x086acdfa,0x219fffd5);
        for(int s:{-1,1})for(int j=0;j<4;j++){
            float a=j*.15f*(fold?.32f:1.f+.35f*beat);
            part(s*a-.12f,-.21f-a*.52f,.26f,.54f,0xffeae5ff,0xff6b46b7);
            part(s*a-.11f,.13f+a*.18f,.21f,.24f,jade,0xff3c68ab);
        }
        part(-.1f,-.25f,.2f,.62f,ink);part(-.06f,-.14f,.12f,.31f,moon);
        for(int s:{-1,1})part(s*.12f-.025f,-.39f,.05f,.21f,moon);
    }else{
        for(int j=0;j<9;++j)part(-1.39f+j*.11f,.08f*std::sin(j*.5f+2*t),.13f,.07f,jade);
        for(int j=-6;j<=6;j++){
            float d=std::abs(j)/6.f,y=-.26f+d*(.12f+beat*.19f);
            part(j*.14f,y,.16f,.55f-.42f*d,ink,0xff306f88);
            part(j*.14f,y,.16f,.07f,alarm?moon:jade);
        }
        part(.35f,-.12f,.13f,.12f,moon);
    }
    if(alarm)for(int i=0;i<4;i++)part(-.88f-.29f*i,.14f*i-.18f,.19f,.065f,moon);
    return n;
}
}
