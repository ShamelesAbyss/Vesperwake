// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>

namespace eidolith::lumen {
// Command 8 / revision 2. One native scene allocation, no texture handles.
// Logical coordinates are in tiles relative to the reed's root. The entire
// bank is admitted before writing. The foreground covers submerged legs.
constexpr unsigned kReedBudget=224;
template<class Q> unsigned drawReedBank(const Q& q,Q* dst,unsigned room,float width,float height) noexcept {
    if(!dst || room<kReedBudget || q.u0!=18 || q.u1!=13 || std::abs(q.v0)!=1 ||
       q.v1<0 || q.v1>8191 || std::floor(q.v1)!=q.v1 || q.y1!=std::floor(q.y1) ||
       (q.tr!=0 && q.tr!=1) || q.x0< -4*q.x1 || q.x0>width+4*q.x1 ||
       q.y0< -2*q.x1 || q.y0>height+4*q.x1) return 0;
    const int state=int(q.v1);
    const int dx=state&31, up=(state>>5)&63;
    const bool wade=state&2048, wet=state&4096, quiet=q.tr==0;
    if(dx>16 || up>32 || (wet&&(dx!=16||up))) return 0;
    unsigned n=0;
    const float u=q.x1, tick=q.y1;
    const auto box=[&](float x,float y,float w,float h,unsigned c,unsigned d=0u){
        if(n>=kReedBudget || w<=0 || h<=0)return;
        if(!d)d=c;
        auto channel=[](unsigned a,int b){return float((a>>b)&255)/255.f;};
        const float l=q.x0+(q.v0<0?-x-w:x)*u, t=q.y0+y*u;
        dst[n++]={l,t,l+w*u,t+h*u,0,0,0,0,
          channel(c,16),channel(c,8),channel(c,0),channel(c,24),
          channel(d,16),channel(d,8),channel(d,0),channel(d,24),0u};
    };
    const auto joint=[&](float ax,float ay,float bx,float by,int sections,float r,float end,unsigned color){
        for(int i=0;i<sections;i++){
            float s=(i+.5f)/sections;
            const float radius=r+(end-r)*s;
            box(ax+(bx-ax)*s-radius,ay+(by-ay)*s-radius,radius*2,radius*2,color);
        }
    };
    const auto lens=[&](float x,float y,float a,float b,int bands,unsigned c,unsigned d){
        for(int i=0;i<bands;i++){
            float f=(2.f*i+1)/bands-1, w=a*std::sqrt(1-f*f);
            box(x-w,y-b+2*b*i/bands,2*w,2*b/bands+.009f,i<bands/2?c:d,d);
        }
    };
    const auto ramp=[&](float a,float b){return std::clamp((tick-a)/(b-a),0.f,1.f);};
    constexpr unsigned ink=0xff192339, honey=0xffffba48, edge=0xffffefaa;
    // A narrow local waterline. Contact is an explicit gameplay signal,
    // never inferred from proximity to the bottom of the screen.
    box(.5f,0,1.f+wade,.56f,0xc7348492,0x35233253);
    box(.5f,-.028f,1.f+wade,.05f,0xff7fc9bc);
    if(wet) {
        float a=quiet?.44f:ramp(90,134);
        box(1.f-a*.68f,-.04f,1.36f*a,.042f,0xffc7f8d9);
        if(!quiet && a<1) for(float s:{-1.f,1.f}) {
            box(1.f+s*a*.66f-.085f,.048f,.17f,.025f,edge);
            box(1.f+s*a*.42f,-.06f-.28f*std::sin(a*3.14159f),.051f,.068f,0xff92eae2);
        }
    }
    // Load flexes the stem. At release the head recoils into a damped arc.
    const float bounce=quiet?0.f:ramp(66,69)*(1-ramp(69,93))*std::sin((tick-66)*.35f);
    const float free=ramp(66,74)-ramp(167,175);
    const float tip=-.03f-.21f*free-.11f*bounce;
    joint(-.35f,-.03f,-.30f,-.70f,8,.076f,.058f,0xff526435);
    joint(-.30f,-.70f,tip,-1-.23f*free,7,.058f,.046f,0xff98aa58);
    joint(-.35f,-.19f,-.64f,-.74f,7,.09f,.03f,0xff629557);
    joint(-.34f,-.24f,.34f,-.57f,8,.08f,.028f,0xffa3bd61);
    lens(tip,-1.03f-.23f*free,.128f,.071f,3,edge,honey);

    // Bog Heron. Ankle, reversed knee and hip share the same planted toes.
    const float watch=ramp(24,57)-ramp(108,138);
    const float jab=ramp(102,108)-ramp(111,135);
    const float hip=-1.04f+.16f*watch+.11f*jab, foot=wade?1.f:0.f;
    for(float s:{-1.f,1.f}){
        float knee=2.05f+s*.18f+.13f*watch;
        joint(2.f+s*.11f,hip,knee,hip*.46f+foot*.54f,8,.069f,.05f,0xffad7658);
        joint(knee,hip*.46f+foot*.54f,1.92f+s*.21f,foot-.04f,10,.054f,.042f,0xffc88954);
        box(1.74f+s*.21f,foot-.064f,.25f,.07f,0xffefb972);
    }
    // Broken reflected lines cross the leg at the water plane and die
    // toward the shelf. Seven narrow bands are cheaper than a second pass.
    if(wade) {
        const float drift=quiet?0.f:.042f*std::sin(tick*.07853982f);
        box(1.5f,0,1.f,1.f,0x5434abac,0xa4183658);
        for(int i=0;i<7;i++) {
            float k=i/7.f;
            box(1.6f+drift*(i%2?1.f:-1.f)+.12f*k,.065f+.104f*i,.64f-.37f*k,.029f,
                i%3?0x8a70b9b6:0xa8c49865);
        }
    }
    lens(2.02f,hip-.15f,.57f,.30f,7,0xff994e46,ink);
    for(int i=0;i<7;i++) {
        float j=i/7.f;
        box(1.82f+.41f*j,hip-.42f+.07f*i,.48f-.13f*j,.098f,
            i==0?0xffb7b4bf:0xff55637d,0xff30314e);
    }
    for(int i=0;i<3;i++) box(2.28f+.07f*i,hip-.16f+.078f*i,.32f-.07f*i,.07f,ink);
    // Pale folded pinions taper to a darker blade behind the haunch.
    for(int i=0;i<5;i++)
        box(1.95f+i*.122f,hip-.36f+i*.075f,.27f-i*.024f,.054f,0xff92a0b4,0xff5d708a);
    const float ex=1.46f-.32f*jab, ey=hip-.89f+.34f*watch+1.06f*jab;
    joint(1.73f,hip-.14f,1.83f-.29f*jab,hip-.5f+.4f*jab,6,.16f,.102f,0xff985340);
    joint(1.83f-.29f*jab,hip-.5f+.4f*jab,ex,ey,8,.10f,.094f,0xffd6844e);
    lens(ex,ey,.23f,.126f,4,ink,0xffbf603f);
    box(ex+.11f,ey-.12f,.29f,.042f,0xffed9667);
    box(ex-.133f,ey-.052f,.086f,.068f,honey);
    for(int i=0;i<8;i++)box(ex-.20f-i*.065f,ey+.025f+i*(.012f+.042f*jab),.092f,.096f-i*.009f,i<4?honey:edge);

    // Candle Frog. The throat, hind haunch and articulated forefeet move
    // with the body. Three warm pads stay distinct at normal field zoom.
    const float fx=dx/16.f, ground=-up/16.f;
    const float load=(ramp(51,65)-ramp(65,72))+.62f*(ramp(86,92)-ramp(92,105));
    const float leap=(ramp(65,74)-ramp(77,90))+(ramp(150,158)-ramp(160,174));
    const float back=ground-.25f+.108f*load;
    auto pulse=[&](float center){return std::max(0.f,1-std::abs(tick-center)/7.f);};
    const float light=quiet?.38f:pulse(27)+pulse(44);
    const float face=tick>=150 && tick<=186?-1.f:1.f;
    const auto frog=[&](float x,float y,float a,float b,int bands,unsigned hi,unsigned lo){
        lens(fx+face*x,back+y,a,b,bands,hi,lo);
    };
    if(!quiet && light>0.f) {
        const unsigned alpha=unsigned(light*56.f)<<24;
        frog(.23f,.045f,.41f,.34f,7,alpha|0xffb129,alpha|0xff651d);
    }
    frog(-.02f,-.047f,.461f,.24f-.055f*load,7,ink,ink);
    frog(-.04f,-.074f,.416f,.183f-.04f*load,6,0xffb5b755,0xff61742e);
    frog(.22f,.052f,.19f+.035f*light,.135f+.058f*light,6,light>.2f?edge:honey,0xffc66f28);
    frog(.23f,-.102f,.248f,.132f,5,0xffbdc557,0xff829338);
    frog(.207f,-.224f,.105f,.107f,4,ink,ink);
    frog(.222f,-.229f,.062f,.062f,3,edge,honey);
    const float gaze=.188f+.072f*(ramp(32,48)-ramp(116,132));
    box(fx+gaze*face-.031f,back-.271f,.062f,.085f,ink);
    box(fx+gaze*face-.026f,back-.283f,.047f,.039f,edge);
    box(fx+face*.30f-.168f,back-.032f,.336f,.026f,ink);
    frog(-.284f,.031f,.195f,.14f,5,0xffa8af43,0xff49592b);
    joint(fx-.19f*face,back+.046f,fx-face*(.30f+.42f*leap),ground-.055f,5,.062f,.043f,0xff909c35);
    joint(fx+.024f*face,back+.018f,fx+face*(.123f+.32f*leap),ground-.052f,5,.069f,.04f,0xffd8a13e);
    for(int i=0;i<3;++i)box(fx+face*(.04f+i*.114f+.32f*leap)-.041f,ground-.069f,.082f,.075f,edge,honey);
    if(wet && !quiet) {
        // Moving wavelets break the warm throat reflection, never in air.
        const float spread=ramp(90,150);
        for(int i=0;i<4;i++) {
            const float drift=(i%2?1.f:-1.f)*(.04f+.16f*spread);
            box(.84f+drift,.07f+.071f*i,.36f-.053f*i,.033f,i%2?0xb2f1b24b:0x9eb7cf75);
        }
    }
    if(wet) box(.57f,-.025f,.86f,.065f,0xcbdaf9df,0xa8349393);
    return n;
}
} // namespace eidolith::lumen
