// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include "eidolith_foundry.hpp"
#include "eidolith_habitat.hpp"
#include "eidolith_seedkin.hpp"
#include <cmath>
#include <cstdint>

namespace eidolith::lumen {
// Command 8 revision 3. Positions are the existing WLD1 centre, not the
// ground plane. Foot species stand half a cell below that point. No timers,
// entity storage, extra textures or additional simulation on the render side.
constexpr unsigned kAtlasAnimalBudget=176;
namespace bestiary {
constexpr unsigned ink=0xff201c36, ivory=0xffffecc3, gold=0xffffb551,
                  cool=0xff91dbdb, red=0xffe1674c, night=0xff313451;
constexpr float tau=6.283185307f;

template<class Q> struct Brush {
    const Q& q;
    Q* out;
    unsigned n=0;
    bool overflow=false;
    const int id, action;
    // Optional WLF1 home-cell mark in command 8 revision 3's unused tb.
    // Zero is the legacy WLD1 projection. Never seed from the screen pose.
    const unsigned mark, pattern;
    const bool move, watch, strike, feed, sleeping, stalking, sheltering;
    const float wing, stride;
    explicit Brush(const Q& source,Q* dst) noexcept:
        q(source),out(dst),id(int(q.u0)),action(int(q.u1)),
        mark(unsigned(q.tb)),pattern((mark^(mark>>7))&3u),
        move(q.tr!=0 && q.v1==0 && action!=8),watch(action==8),strike(action==9),feed(action==11),
        sleeping(action==4),stalking(action==5),sheltering(action==7),
        wing(move?std::sin(q.y1*tau*(id==12?19.f:id==8?14.f:id==4?2.f:7.f)/240.f
                          +float(mark&31u)*(tau/32.f)):0.f),
        stride(move?q.tg*tau/16.f:0.f) {}
    void block(float x,float y,float w,float h,unsigned a,unsigned b=0) noexcept {
        if(w<=0||h<=0)return;
        if(n>=kAtlasAnimalBudget){overflow=true;return;}
        if(!b)b=a;
        auto ch=[](unsigned c,unsigned shift){return float((c>>shift)&255)/255.f;};
        float l=q.x0+q.x1*(q.v0<0?-x-w:x),t=q.y0+q.x1*y;
        out[n++]={l,t,l+w*q.x1,t+h*q.x1,0,0,0,0,ch(a,16),ch(a,8),ch(a,0),ch(a,24),
                 ch(b,16),ch(b,8),ch(b,0),ch(b,24),0u};
    }
    void oval(float x,float y,float rx,float ry,unsigned a,unsigned b,int rows=6) noexcept {
        for(int i=0;i<rows;++i) {
            float f=(2*i+1.f)/rows-1.f;
            float half=rx*std::sqrt(1.f-f*f);
            block(x-half,y+ry*(f-1.f/rows),2*half,2*ry/rows+.007f,i*2<rows?a:b,i*2+2==rows?b:i*2<rows?a:b);
        }
    }
    void bone(float x,float y,float u,float v,float r,float tip,unsigned a,int steps=6) noexcept {
        for(int i=0;i<steps;++i) {
            float f=float(i)/(steps-1);
            float k=r+(tip-r)*f;
            block(x+(u-x)*f-k,y+(v-y)*f-k,k*2,k*2,a);
        }
    }
    void eye(float x,float y) noexcept {
        if(sleeping) {
            // Closed lids stay at the anatomical eye rather than using a
            // floating sleep marker. Sleep does not advance the gait.
            block(x-.062f,y-.008f,.126f,.032f,ink);
            return;
        }
        block(x-.057f,y-.054f,.116f,.112f,ink);
        block(x-.023f,y-.046f,.073f,stalking?.043f:.064f,watch||strike||stalking?gold:ivory);
    }
    void signal() noexcept {
        // Never tied to decorative motion. Same action intervals as the HUD.
        if(watch||strike) {
            block(-.084f,-1.09f,.168f,.30f,ink);
            if(strike)for(float s:{-1.f,1.f})
                bone(.224f*s,-.945f,0,-.805f,.046f,.027f,red);
            block(-.052f,-1.07f,.104f,.26f,strike?red:gold);
            block(-.06f,-.75f,.12f,.108f,ivory);
        } else if(feed||action==12) {
            block(-.12f,-.93f,.24f,.06f,feed?0xffb6ffa9:cool);
            block(-.06f,-.87f,.12f,.12f,ivory);
        }
    }
    // Two motes lifted from the trailing foot on a confirmed stride.
    // Colour follows the species' home, not a second terrain query. The
    // phase is measured in distance, so panning cannot throw more debris.
    void footfall() noexcept {
        if (stalking || q.x1<12.f) return;
        unsigned tint;
        switch(id) {
            case 22: case 23: tint=0xffd28c; break; // Sunscar
            case 24: case 25: tint=0xcbf3ff; break; // Rimepeak
            case 26: case 27: tint=0xbced86; break; // Windgrass
            case 32: case 33: tint=0xdeb9ff; break; // Sporewood
            case 40: case 41: case 42: case 43: tint=0xff9b59; break;
            default: return;
        }
        const auto step=unsigned(q.tg)&7u;
        const float f=float(step)*.125f;
        const float lift=f*(1.f-f);
        const float heel=id==22 || id==32 || id==40 ? -.24f : -.43f;
        const unsigned alpha=188u-18u*step;
        block(heel-.47f*f,.438f-.63f*lift,.081f,.052f,tint|(alpha<<24));
        block(heel-.13f-.28f*f,.446f-.32f*lift,.047f,.039f,tint|((alpha-40u)<<24));
    }
    // Banners drag at rest and rise in flight. Offsetting each leg by the
    // signed sub-cell distance locks the loaded foot to the ground.
    void fourFeet() noexcept {
        const bool deer=id==26, goat=id==24, bear=id==29, hare=id==22, vole=id==30;
        const bool jackal=id==21, lynx=id==25, wolf=id==27;
        const bool tall=deer||goat;
        const float back=(tall?-.095f:hare||vole?.265f:bear?.018f:.109f)
                         +(watch?.105f:strike?-.035f:sleeping?.106f:stalking?.079f:sheltering?.056f:0.f);
        const float span=vole?.236f:hare?.285f:bear?.45f:wolf?.44f:lynx?.301f:.37f;
        constexpr unsigned briar[]={0xff594254,0xff77514c,0xff5b3b39,0xff67526a};
        constexpr unsigned shard[]={0xff93587d,0xffb45f86,0xff875499,0xff865d7a};
        unsigned fur=deer?0xffbf663d:goat?0xffe0e1ce:bear?briar[pattern]:hare?0xfff1c076:
            jackal?shard[pattern]:lynx?0xff9398a8:wolf?0xff70534c:0xff945b40;
        unsigned shade=goat?0xff7c8198:hare?0xffa65143:0xff412f44;
        if(deer||wolf||jackal||vole) {
            float ty=back+(vole?.17f:deer?(action==3?-.42f:.17f):watch?.19f:-.15f+.07f*wing);
            bone(-span,back,-span-(deer?.14f:.42f),ty,vole?.036f:.10f,vole?.019f:.04f,deer?ivory:fur,8);
            if(wolf){
                bone(-span,back-.013f,-span-.319f,ty-.097f,.122f,.112f,fur);
                bone(-span-.321f,ty-.097f,-span-.527f,ty-.027f,.119f,.036f,ivory);
            } else if(jackal)bone(-span-.33f,ty,-span-.49f,ty-.245f,.067f,.026f,ivory,7);
        }
        for(int j=0;j<4;++j) {
            const float hip=(j<2?-1.f:1.f)*span*.72f+(j%2?.04f:-.046f);
            const float phase=std::fmod(stride/tau+(j%2?.5f:0.f)+(j<2?.4f:0.f),1.f);
            const float sweep=move&&!sleeping?(phase<.50f?.25f-phase:phase-.75f):0.f;
            const float lift=move && !sleeping && phase>.5f?.13f*std::sin((phase-.5f)*tau):0.f;
            float ankle=hip+sweep+(sleeping?(j<2?.08f:-.08f):0.f),sole=.468f-lift;
            float knee=hip+(j<2?.098f:-.055f)+sweep*.42f;
            float mid=(back+sole)*.5f;
            auto color=j%2?fur:shade;
            bone(hip,back+.06f,knee,mid,bear?.102f:.069f,.041f,color,5);
            bone(knee,mid,ankle,sole-.04f,.046f,.028f,color,6);
            block(ankle-.036f,sole-.036f,.12f,.067f,ink);
        }
        oval(0,back,span+.066f,bear?.27f:hare?.172f:.18f,fur,shade,8);
        if(hare||bear||vole)oval(-span*.53f,back+.012f,span*.67f,.16f,fur,shade);
        if(lynx) {
            bone(-span,back,-span-.133f,back-.195f,.077f,.05f,night);
            oval(.181f,back-.082f,.217f,.188f,ivory,fur);
        }
        if(bear||wolf){
            oval(span*.56f,back-.101f,.237f,bear?.276f:.198f,fur,shade);
            for(int i=0;i<4;i++)
                bone(span*.31f+.064f*i,back-.168f,span*.13f+.06f*i,back-.324f+i*.026f,.062f,.02f,bear?gold:fur,5);
        }
        if(bear) {
            // Serrated ochre guard hairs continue the gold shoulder ridge.
            for(int i=0;i<3;i++){
                float x=-.284f+.115f*i;
                float tip=back-.248f-((pattern>>i)&1u)*.065f;
                bone(x,back-.119f,x-.087f,tip,.068f,.027f,0xffb17449,4);
                block(x-.117f,tip-.032f,.062f,.062f,ivory);
            }
        }
        if(jackal||lynx||wolf) for(int i=0;i<4;i++){
            float x=-.23f+i*.11f;
            if(jackal) {
                // Angled flashes on the flanks echo the glass shelves.
                float y=back-.138f+((pattern+i)%2)*.081f;
                block(x-.043f,back-.178f,.078f,y-back+.238f,0xffe2aec9);
                block(x,y,.071f,.089f,(i%2)?cool:ivory);
            } else block(x,back-.177f,.066f,.084f+(i%2)*.057f,night);
        }
        float hx=span+.094f+(feed?.085f:sleeping?-.141f:stalking?.077f:0.f);
        float hy=feed?.295f:sleeping?.244f:back-(sheltering?.052f:stalking?.017f:tall?.31f:vole?.058f:watch?.01f:.126f);
        bone(span*.72f,back,hx,hy,.155f,.099f,fur);
        oval(hx,hy,.169f,.149f,fur,shade);
        block(hx+.062f,hy+.016f,vole?.11f:.205f,.105f,ivory,fur);
        block(hx+(vole?.145f:.234f),hy+.006f,.074f,.06f,ink);
        for(int s:{-1,1}){
            float ear=hx+s*.078f;
            float length=hare?.37f:jackal?.216f:lynx?.17f:.115f;
            if(bear||vole)oval(ear,hy-.115f,.073f,.085f,shade,fur,4);
            else {
                const bool flattened=watch||sleeping||stalking||sheltering;
                bone(ear,hy-.085f,ear-(flattened?.179f:.066f),hy-.085f-length*(flattened?.30f:1.f),.078f,.033f,lynx?ink:fur,7);
                if(lynx&&!flattened)bone(ear-.054f,hy-.225f,ear-.092f,hy-.369f,.033f,.015f,ink,6);
                if(hare&&!flattened)block(ear-.079f,hy-.38f,.049f,.215f,red);
            }
            if(tall && !feed) {
                float tx=ear+s*.108f-(goat?.273f:.084f);
                bone(ear,hy-.13f,tx,hy-.36f,.044f,.025f,goat?night:gold,7);
                if(deer){
                    bone(tx,hy-.275f,tx+.119f,hy-.458f,.037f,.024f,ivory,6);
                    bone(tx,hy-.357f,tx-.063f,hy-.497f,.03f,.022f,gold,5);
                }
            }
        }
        if(deer)block(hx-.156f,hy+.029f,.06f,.181f,ivory);
        eye(hx+.052f,hy-.037f);
    }
    void wings() noexcept {
        const bool moth=id==12||id==20, bat=id==34||id==36, dragon=id==9||id==11;
        const bool owl=id==28, hawk=id==13, swift=id==8;
        const bool folded=sleeping||sheltering||(q.v1==1 && (bat||moth||owl));
        const bool spire=id==11, kite=id==7, hollow=id==36, prism=id==34;
        const float reach=spire?.73f:dragon?.99f:hawk?.83f:swift?.64f:kite?.77f:hollow?.69f:owl?.48f:.52f;
        const float beat=folded?-.39f:stalking?-.14f+wing*.1f:.30f+wing*.42f;
        constexpr unsigned mirror[]={0xfff59fcc,0xffbc9ff3,0xffe881aa,0xff91c7df};
        constexpr unsigned spark[]={0xffcf813e,0xffdd9350,0xffc66345,0xffb87644};
        constexpr unsigned tuft[]={0xff986349,0xffaa764f,0xff865b56,0xff85614b};
        unsigned hue=id==12?spark[pattern]:id==20?mirror[pattern]:id==34?0xffb6a1ff:id==36?0xff624575:
            dragon?(id==9?0xff579dc1:0xffc18c57):owl?tuft[pattern]:hawk?0xffa57469:
            swift?0xff425d96:id==7?0xffa24452:0xffdface6;
        if(dragon)for(int i=0;i<14;i++)
            block(-.15f-i*.066f,.065f+.118f*std::sin(.38f*i+wing),.119f,.135f-i*.006f,hue,night);
        if(swift)for(float s:{-1.f,1.f})bone(-.103f,.005f,-.59f,.169f*s,.067f,.024f,ink,10);
        if(kite){
            bone(-.056f,.078f,-.689f,.448f,.094f,.015f,hue,15);
            bone(-.078f,.119f,-.233f,.484f,.067f,.02f,night,10);
        }
        if(spire) {
            for(int i=0;i<5;i++)
                bone(-.26f-.129f*i,.115f,-.281f-.123f*i,-.118f+i*.026f,.064f,.02f,gold);
            bone(-.937f,.014f,-1.043f,-.234f,.064f,.028f,gold,8);
        }
        if(hawk||owl)for(int i=0;i<5;i++)
            bone(0,.109f,.096f*(i-2),.376f-.04f*std::abs(i-2),.061f,.042f,hue);
        for(float s:{-1.f,1.f}) {
            for(int i=0;i<13;++i){
                float f=(i+.5f)/13;
                float dx=f*reach*(folded?.465f:1.f);
                float arch=std::sin(3.141593f*f);
                float edge=-beat*f-(dragon||bat?.22f:.11f)*arch;
                if(hollow)edge+=.203f*f*f;
                if(owl)edge+=.13f*f;
                if(hawk)edge+=.18f*f*f;
                if(swift)edge+=.244f*f*f;
                if(kite)edge+=.212f*arch;
                if(prism)edge-=.095f*(1.f-std::abs(2*f-1));
                float depth=.08f+(moth?.334f:dragon?.27f:.182f)*arch;
                if(bat||dragon)depth+=.062f*std::sin(f*15.7f);
                if(swift||kite)depth*=.72f;
                if(owl||hawk||spire)depth+=.114f*arch+(i%3==0?.066f:0.f);
                if(hollow)depth+=.108f*arch;
                if(id==20)depth+=.109f*(1-f);
                if(id==12)edge+=.158f*f;
                block(dx*s-.048f,edge,.096f,depth,hue,ink);
                block(dx*s-.043f,edge,.086f,.037f,(moth||i%4==1)?ivory:night);
                if(id==12&&i%3==0)block(dx*s-.038f,edge+.093f,.08f,.086f,ink);
                if(id==20&&i%4==0)block(dx*s-.038f,edge+.042f,.08f,.084f,cool);
                if(owl && i>3 && (i+(pattern&1u))%3==0)
                    block(dx*s-.038f,edge+depth-.092f,.076f,.079f,ivory);
                if((bat||dragon)&&i%4==0)block(dx*s-.018f,edge,.04f,depth,night);
            }
            if(moth) {
                if(id==20){
                    // Swallowtail follows the wing rather than hanging in
                    // midair as the front pair close. Mirror the two eyespots.
                    float x=folded?.118f:.239f+.015f*float(pattern);
                    float y=folded?.253f:.163f-beat*.126f;
                    bone(s*x,y,s*(x+(folded?.062f:.164f)),y+.241f,.055f,.019f,cool,7);
                    oval(s*x,y,folded?.112f:.216f,.148f,hue,night,6);
                    block(s*x-.081f,y-.079f,.162f,.162f,ivory);
                    block(s*x-.055f,y-.049f,.11f,.105f,ink);
                    block(s*x-.033f,y-.062f,.066f,.064f,cool);
                } else oval(s*(folded?.116f:.186f),.197f,.121f,.205f,hue,night,5);
                bone(0,-.095f,s*.115f,-.29f,.025f,.018f,gold,4);
            }
        }
        oval(.015f,.042f,moth?.065f:dragon?.31f:.16f,owl?.234f:.16f,hue,night);
        if(moth){block(-.033f,-.105f,.066f,.287f,ivory);return;}
        if(owl||bat) {
            for(float s:{-1.f,1.f}) {
                bone(s*.086f,-.065f,s*.135f,-.234f,.06f,.025f,ink,4);
                if(owl){
                    bone(s*.102f,-.108f,s*.196f,-.282f,.046f,.022f,hue,5);
                    oval(s*.075f,-.043f,.082f,.091f,ivory,gold,4);
                }
                eye(s*.077f,-.04f);
            }
            block(-.031f,.05f,.062f,.074f,gold);
        } else {
            float x=dragon?.456f:.17f;
            if(dragon)bone(.12f,0,x,-.086f,.099f,.07f,hue);
            if(spire)for(int i=0;i<3;i++)
                bone(x-.13f+i*.092f,-.1f,x-.187f+i*.088f,-.39f+.04f*i,.051f,.019f,gold,7);
            if(id==10){
                oval(.032f,.095f,.18f,.177f,ivory,hue);
                bone(.115f,-.149f,.018f,-.347f,.064f,.025f,red,6);
            }
            oval(x,-.072f,.142f,.115f,hue,ink);
            block(x+.1f,-.044f,dragon?.201f:.108f,.061f,dragon?night:gold);
            if(hawk)block(x+.169f,.007f,.04f,.059f,gold);
            if(kite)bone(x+.104f,-.041f,x+.418f,-.007f,.045f,.014f,gold,9);
            eye(x+.042f,-.094f);
        }
    }
    void ray() noexcept {
        const bool cloud=id==6, skate=id==14;
        const unsigned top=cloud?0xffecc2ba:skate?0xff379d94:0xff5d62ad;
        const unsigned light=cloud?ivory:skate?0xff9effcc:0xff78ddff;
        for(int i=0;i<14;i++){
            float f=i/13.f;
            block(-.14f-f*.72f,.18f*f+.058f*std::sin(f*4+wing),.077f,.041f,light);
        }
        for(float s:{-1.f,1.f})for(int i=0;i<19;i++){
            float f=float(i)/19.f;
            float bend=.31f*std::sin(3.141593f*f)+.37f*wing*f;
            float x=(1.f-f)*.35f-f*.47f;
            float y=s*(.015f+bend*(skate?.68f:1.f));
            if(skate||cloud) {
                float edge=y+(s>0?.075f:0.f);
                block(x-.041f,std::min(0.f,edge),.087f,std::abs(edge)+.044f,top,top);
            }
            block(x-.08f,y-.046f,.15f,.109f+(1-f)*.09f,light,top);
            if(!skate&&i%4==2)block(x-.021f,y-.054f,.043f,.062f,ivory);
        }
        oval(.075f,.022f,.339f,.13f,top,night);
        eye(.257f,.016f);
        for(int i=0;i<3;i++)block(.005f+i*.062f,.063f,.03f,.06f,light);
        if(id==4)for(int i=0;i<7;i++)block(-.4f+i*.108f,-.5f+.02f*std::abs(i-3),.05f,.041f,light);
        if(cloud)for(float s:{-1.f,1.f})bone(.257f,0,.449f,.109f*s,.056f,.02f,ivory,5);
    }
    void coil() noexcept {
        const bool sea=id==15||id==17, snake=id==23, grub=id==31;
        const bool crust=id==41, sky=id==5;
        unsigned top=crust?0xff814342:snake?0xffdb8243:grub?0xff9ba860:sky?0xff544079:
            id==15?0xff469994:0xff26658a;
        unsigned rim=crust?red:snake||grub?gold:sky?0xffb295ec:cool;
        float head=0;
        for(int j=0;j<19;j++){
            float f=j/18.f;
            float x=(f-.5f)*(grub?.79f:sky||id==17?1.79f:1.16f);
            float amp=(sea||sky?.089f:.046f)*(move?1.f:.63f);
            float y=(sea||sky?0.f:.30f)+amp*std::sin(9*f-stride)-(snake||grub?f*f*f*(watch?.46f:.241f):0.f);
            float h=(grub?.115f:.058f)+f*.078f;
            block(x-.079f,y-h,.16f,2*h,top,ink);
            if(crust||j%3==0)block(x-.063f,y-h-.02f,.104f,.05f,rim);
            if((sky||id==17) && j%3==2)bone(x,y-h,x-.089f,y-h-.108f*f,.044f,.02f,rim,4);
            if(grub||crust)block(x-.025f,y+.093f,.055f,.076f,night);
            head=y;
        }
        float x=grub?.391f:sky||id==17?.895f:.58f;
        oval(x,head,.146f,.132f,top,ink);
        if(id==17){
            oval(.704f,head,.305f,.218f,top,ink);
            bone(.683f,head+.016f,.481f,head+.288f,.089f,.025f,top,7);
            for(int i=0;i<5;i++)block(.596f+i*.064f,head-.127f,.035f,.151f,cool);
            block(.888f,head+.024f,.238f,.086f,red);
            block(.913f,head+.116f,.196f,.055f,ivory);
        }
        if(sky)for(float s:{-1.f,1.f})
            bone(x-.066f,head,x-.219f,head+s*.342f,.063f,.022f,rim,9);
        if(crust)block(x+.075f,head+.024f,.115f,.049f,red);
        if(snake)bone(x+.137f,head+.06f,x+.222f,head+.075f,.019f,.013f,red,4);
        eye(x+.055f,head-.052f);
    }
    void whale() noexcept {
        float tail=.185f*wing;
        for(float s:{1.f,-1.f})bone(-.75f,tail,-1.04f,tail+s*.202f,.11f,.036f,0xff487e97);
        bone(-.78f,tail,-.142f,-.041f,.095f,.27f,night,10);
        oval(.127f,0,.71f,.286f,0xff30637d,ink,11);
        for(int i=0;i<7;i++) {
            float f=i/7.f;
            bone(.116f+f*.65f,.043f,.02f+f*.75f,.248f-f*f*.139f,.026f,.02f,cool,5);
        }
        bone(-.017f,.094f,-.494f,.388f,.088f,.026f,0xff407991,10);
        eye(.548f,-.06f);
    }
    void plated() noexcept {
        const bool crab=id==35, spider=id==37, beetle=id==38, crawler=id==33;
        unsigned shell=crab?0xff9b77d9:spider?0xff725d95:beetle?0xff339483:
            crawler?0xff9d4687:0xffb44e35;
        float y=watch?.32f:crab?.196f:.236f;
        int legs=spider||crab?4:3;
        for(float s:{-1.f,1.f})for(int i=0;i<legs;i++){
            float f=float(i)/legs;
            float ankle=(.227f+f*(spider?.52f:.342f))*s;
            float tip=.474f-(move?.113f*std::max(0.f,std::sin(stride+3.14f*i+s)):0);
            float mid=y-(spider?.245f:.07f)+f*.114f;
            bone(.11f*s,y,ankle*.91f,mid,.039f,.031f,shell,6);
            bone(ankle*.91f,mid,ankle,tip,.034f,.019f,night,8);
        }
        oval(-.045f,y,crab?.339f:.27f,.175f,shell,ink,7);
        if(crawler)for(int i=0;i<5;i++){
            float a=-2.94f+i*.61f;
            float dx=-.112f+.238f*std::cos(a);
            float dy=y+.347f*std::sin(a);
            bone(-.095f,y,dx,dy,.056f,.095f,shell);
            block(dx-.034f,dy-.043f,.079f,.067f,ivory);
        }
        if(beetle){
            oval(-.096f,y-.087f,.26f,.206f,0xff83decc,shell,8);
            for(float s:{-1.f,1.f}){
                float spread=move?.113f*wing:0;
                bone(.03f,y-.099f,-.408f,y-.248f+s*spread,.087f,.044f,cool,8);
                bone(.136f,y-.041f,.37f,y-.171f+s*.08f,.03f,.023f,gold,7);
            }
            for(int i=0;i<3;i++)
                block(-.238f+.083f*i,y-.242f,.034f,.076f+(i%2)*.054f,ink);
        }
        if(crab)for(float s:{-1.f,1.f}){
            bone(s*.25f,y,s*.49f,y-.169f,.057f,.074f,ink,5);
            oval(s*.51f,y-.182f,.124f,.112f,shell,night,4);
            block(s*.51f-.044f,y-.295f,.086f,.134f,ivory);
        }
        if(spider)block(-.024f,y-.156f,.066f,.134f,red);
        else if(!beetle)for(int i=0;i<3;i++)block(-.175f+.104f*i,y-.179f,.069f,.107f,id==40?gold:ivory);
        eye(.161f,y-.029f);
    }
    void sentinel() noexcept {
        const bool demon=id==43;
        const unsigned armor=demon?0xff833943:0xff806038;
        const unsigned heat=demon?0xffff6942:cool;
        float shoulder=watch?-.118f:-.24f;
        for(float s:{-1.f,1.f}){
            const float toe=s*.186f+(move?.093f*s*std::sin(stride):0);
            bone(.155f*s,.084f,toe,.435f,.102f,.075f,night);
            block(toe-.076f,.398f,.207f,.099f,ink);
            const float hand=shoulder+(strike?.018f:.41f);
            bone(.286f*s,shoulder,.438f*s,hand,.121f,.082f,armor,7);
            block(.438f*s-.102f,hand,.198f,.142f,night);
            if(demon)bone(.099f*s,shoulder-.208f,.247f*s,shoulder-.432f,.062f,.028f,gold,6);
        }
        for(int i=0;i<4;++i){
            float w=.377f-i*.043f;
            block(-w,shoulder+i*.108f,2*w,.11f,armor,night);
            block(-w+.018f,shoulder+i*.108f,2*w-.036f,.02f,heat);
        }
        oval(0,shoulder-.094f,.177f,.193f,armor,ink);
        block(-.113f,shoulder-.124f,.233f,.048f,heat);
        block(-.036f,shoulder+.024f,.072f,.27f,heat);
        if(!demon)for(int i=0;i<3;i++)block(-.118f+i*.088f,shoulder-.354f,.055f,.136f,gold);
    }
    void little() noexcept {
        if(id==32) {
            block(-.56f,.455f,.572f,.04f,0x8067dfc8);
            oval(.043f,.407f,.424f,.086f,ivory,0xffb98172);
            oval(-.103f,.176f,.268f,.272f,0xffd294ce,0xff775694,9);
            for(int i=0;i<22;i++){
                float a=.42f*i,r=.011f+.0073f*i;
                block(-.124f+std::cos(a)*r,.156f+std::sin(a)*r,.046f,.045f,ivory);
            }
            for(int i=0;i<2;i++){
                float x=.337f+i*.119f;
                bone(.327f,.373f,x,.182f,.033f,.019f,ivory,6);
                eye(x,.165f);
            }
        } else if(id==19) {
            float head=strike?.217f:stalking?-.313f:sheltering?-.465f:-.823f;
            for(float s:{-1.f,1.f}){
                bone(s*.094f,-.084f,s*.127f-.09f,.218f,.046f,.03f,gold,7);
                bone(s*.127f-.09f,.218f,s*.125f,.46f,.036f,.025f,gold,7);
                block(s*.125f,.448f,.184f,.047f,gold);
            }
            oval(-.061f,-.178f,.366f,.197f,0xff7e93af,night);
            bone(.164f,-.201f,.135f,-.43f,.104f,.053f,red);
            bone(.135f,-.43f,.39f,head,.068f,.08f,red,11);
            for(int i=0;i<5;i++)bone(-.062f,-.27f+i*.055f,-.481f+.025f*i,-.117f+.036f*i,.057f,.026f,i%2?night:0xff89adb9,9);
            oval(.382f,head,.147f,.107f,ink,red);
            bone(.461f,head,.869f,head+.052f,.057f,.018f,gold,9);
            eye(.412f,head-.021f);
        } else {
            bool frog=id==18;
            constexpr unsigned reed[]={0xffaaba4e,0xff8db85b,0xffc8bc57,0xff78b37a};
            unsigned hide=frog?reed[pattern]:0xffd34b42;
            if(!frog)bone(-.116f,.285f,-.68f,.35f+.05f*wing,.109f,.025f,red,10);
            oval(0,.285f,frog?.307f:.395f,.15f,hide,night);
            oval(.222f,.284f,.148f,.122f,hide,gold);
            for(float s:{-1.f,1.f}){
                float x=.204f*s+(move?.08f*std::sin(stride)*s:0);
                bone(s*.155f,.319f,x,.46f,.081f,.051f,hide);
                for(int i=0;i<3;i++)block(x+i*.05f,.459f,.034f,.04f,ivory);
            }
            if(frog){
                oval(-.192f,.319f,.169f,.118f,hide,0xff537338);
                for(int i=0;i<3;++i)block(-.21f+.12f*i,.179f+.042f*((pattern+i)%2),.067f,.067f,ivory);
                oval(.215f,.361f,.11f,.085f,gold,red,5);
                oval(.207f,.174f,.112f,.092f,hide,hide,5);
                for(int i=0;i<3;i++)block(.165f+i*.081f,.439f,.055f,.06f,gold);
            }
            else for(int i=0;i<4;i++)block(-.236f+.097f*i,.16f,.053f,.116f,gold);
            eye(.242f,.184f);
        }
    }
    void paint() noexcept {
        switch(id) {
            case 4: case 6: case 14: ray();break;
            case 5: case 15: case 17: case 23: case 31: case 41: coil();break;
            case 7: case 8: case 9: case 10: case 11: case 12: case 13: case 20:
            case 28: case 34: case 36: wings();break;
            case 16: whale();break;
            case 21: case 22: case 24: case 25: case 26: case 27: case 29: case 30: fourFeet();break;
            case 33: case 35: case 37: case 38: case 40: plated();break;
            case 39: case 43: sentinel();break;
            case 18: case 19: case 32: case 42: little();break;
        }
        signal();
    }
};
} // namespace bestiary
template<class Q> unsigned drawAtlasAnimal(const Q& q,Q* dst,unsigned room,float width,float height,
                                            foundry::Playback* playback=nullptr) noexcept {
    if(!dst||room<kAtlasAnimalBudget||q.u0<4||q.u0>43||std::floor(q.u0)!=q.u0||
       std::abs(q.v0)!=1||q.u1<0||q.u1>12||q.u1!=std::floor(q.u1)||
       (q.v1!=0&&q.v1!=1)||(q.tr!=0&&q.tr!=1)||q.tg<0||q.tg>=16||
       q.tg!=std::floor(q.tg)||q.y1!=std::floor(q.y1)||
       q.tb<0||q.tb>32768||q.tb!=std::floor(q.tb)||
       q.x0< -2*q.x1||q.x0>width+2*q.x1||q.y0< -2*q.x1||q.y0>height+2*q.x1)return 0;
    // Command 8 v3 reserves br (word 12) for the confirmed WLF1 young
    // flag. An ordinary visitor, even at the same pitch, stays on Foundry.
    if (q.br!=0.f && (q.br!=1.f || !seedkin::coat(int(q.u0)).fur)) return 0;
    bestiary::Brush<Q> brush(q,dst);
    if (q.br==1.f) {
        const bool planted=playback && (brush.id==24 || brush.id==26) && playback->hoovesPlanted(q);
        seedkin::Kit<bestiary::Brush<Q>>(brush).paint(planted);
        brush.signal();
        if (playback && brush.n<kAtlasAnimalBudget &&
            habitat::draw<foundry::width,foundry::height>(q,dst[brush.n])) ++brush.n;
    } else if (playback) {
        const bool stride=playback->body(q,dst[0]);
        brush.n=1;
        brush.signal(); // Preserve existing combat and feeding cues.
        if (stride) brush.footfall();
        if (brush.n<kAtlasAnimalBudget &&
            habitat::draw<foundry::width,foundry::height>(q,dst[brush.n])) ++brush.n;
    } else brush.paint();
    return brush.overflow?0:brush.n;
}
} // namespace eidolith::lumen
