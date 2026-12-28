// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <cstdint>
#include <initializer_list>

namespace eidolith::lumen::nightjar {
enum class Pose : unsigned { Flight, Bank, Perch, Call, Depart };
inline constexpr unsigned kBudget=192;

namespace detail {
// Rasters face east. # is the plum cut line, n/b/v/l the four wing
// values, t/* the moon bars, m/r/o/g/a the copper-to-ivory throat.
constexpr unsigned dye(char c) noexcept {
    switch(c) {
        case '#': return 0xff17132e;
        case 'n': return 0xff272654;
        case 'b': return 0xff41488b;
        case 'v': return 0xff766fc5;
        case 'l': return 0xffb5baff;
        case 't': return 0xff55e5de;
        case '*': return 0xffddfff6;
        case 'm': return 0xff793456;
        case 'r': return 0xffc34546;
        case 'o': return 0xffff8743;
        case 'g': return 0xffffca69;
        case 'a': return 0xfffff6c8;
        default: return 0;
    }
}

struct Run { std::int8_t x,y,w,h; unsigned color; };
struct Sprite { Run runs[kBudget]{}; unsigned count=0; };

// Compose the cels at compile time. Consume each opaque pixel once,
// including the far wing behind the shoulder. No atlas or frame scratch.
struct Cel {
    char pixels[32][32]{};
    constexpr void part(int x,int y,std::initializer_list<const char*> rows) noexcept {
        for(const char* row:rows) {
            for(int i=0;row[i];++i)
                if(row[i]!='.')pixels[17+y][16+x+i]=row[i];
            ++y;
        }
    }
    constexpr Sprite pack() noexcept {
        Sprite art{};
        for(int y=0;y<32;++y)for(int x=0;x<32;++x) {
            const char c=pixels[y][x];
            if(!c)continue;
            int w=1,h=1;
            while(x+w<32 && pixels[y][x+w]==c)++w;
            while(y+h<32) {
                int n=0;
                while(n<w && pixels[y+h][x+n]==c)++n;
                if(n<w)break;
                ++h;
            }
            for(int j=0;j<h;++j)for(int i=0;i<w;++i)pixels[y+j][x+i]=0;
            art.runs[art.count++]={std::int8_t(x-16),std::int8_t(y-17),
                std::int8_t(w),std::int8_t(h),dye(c)};
        }
        return art;
    }
    constexpr void mask(int x,int y,bool blink=false) noexcept {
        part(x,y,{
            "...#####",
            ".##vvvvv##",
            "#bbbblbbbb#",
            ".#nroooggg##",
            "..#roo###oo###",
            "...#ro##a#gggg#",
            "...#nr###o##",
            "....#naaag#",
            ".....#rrr#"});
        if(blink)part(x+6,y+4,{"ooo","###","roo"});
    }

    constexpr void rising() noexcept {
        part(-14,-16,{
            "###",
            ".#lv##",
            "..#bbv##",
            "...#bbbbb#",
            "....#nbbbb##",
            "....#ntbbbbv#",
            ".....#n**tbbb#",
            "....#nnnt***bb#",
            ".....#nnnnnt*bb#",
            "......#ngnnntbb#",
            ".....#nnnnnnnbb#",
            "......##nnnbbnnb#",
            ".......#nnnbblnb#",
            ".......##nnnnbbb#",
            ".........##nnbbb#",
            "...........##nb#",
            ".............##"});
    }

    constexpr void sweep() noexcept {
        part(-16,-10,{
            "#####",
            ".#lvv####",
            "..#bbbbbv###",
            "...##nbbtbbv###",
            "....#nnbt*bbbbv##",
            "......#nnt**tbbbv#",
            ".....#nnnbnt**tbbb#",
            ".......#nbngnntbnbb#",
            "........##nnnbnnlbv#",
            "..........#nnnnbbb#",
            "...........##nbnv#",
            ".............###"});
    }

    constexpr void falling() noexcept {
        part(-13,-2,{
            "..........######",
            "........##vvvbbb#",
            "......##bbbbbbbb#",
            "......#nnngnnbbb#",
            "....##nnnnnnnbb#",
            ".....#nnnnnntb#",
            "...##nnnlnnt*b#",
            "....#nnnnt**b#",
            "...#nnt***bb#",
            "...#nt**bbb#",
            "..#ntbbbb##",
            "..#nbbb##",
            ".#nbbb#",
            ".#bv##",
            "#lv#",
            "##"});
    }
};

enum class Wing { Up, Reach, Level, Down, Fold, Turn, Dive };
constexpr Sprite flying(Wing wing) noexcept {
    Cel c{};
    const bool bank=wing==Wing::Turn || wing==Wing::Dive;
    if(bank) {
        // The leading edge of the lifted wing lines up with the other
        // wrist below the breast. Keep the far primary tips exposed.
        if(wing==Wing::Turn)c.rising();
        else c.sweep();
    } else if(wing==Wing::Up || wing==Wing::Reach) {
        c.part(0,wing==Wing::Up?-13:-10,{
            "##",".#v#",".#bb##","..#bbb#","..#ntbb#",
            "..#nn*bb#","...#nntb#","...#nnbb#","....#nnb#"});
    } else if(wing==Wing::Down || wing==Wing::Fold) {
        c.part(-3,2,{
            "..#nnbbbb#","..#nbbbnb#",".#nbbtbb#",".#nnttb#",
            ".#nbbb#","#nbb##","#bv#","##"});
    }
    // A fork of two uneven copper streamers trims the broad fan.
    c.part(-16,bank?1:-1,{
        "......######",
        "..####ooorrr#",
        "#agoorrrnnnnn#",
        ".###mmnnnnbb#",
        "....##roo##",
        "..#agor##",
        ".#oo###",
        ".###"});
    c.part(-8,-4,{
        "......########",
        "....##vvbbbbbb##",
        "..##bbbbbbbbbbbb#",
        ".#bbnnnnnnnnnnnn#",
        "#nnnnnnnnnnnnnnr#",
        ".#nnnnnnnnnnnnog#",
        "..##nnnnnnnrooo#",
        "....###rrrrrr##",
        ".......######"});
    c.mask(0,-6);
    switch(wing) {
        case Wing::Up: c.rising(); break;
        case Wing::Reach: c.sweep(); break;
        case Wing::Level:
            c.part(-16,-5,{
                "#########",
                ".#lvbbbbb#######",
                "...##bbbtbbbbbbv###",
                ".....#nnb**ttbbblbb#",
                ".......##nnt***bbbn#",
                ".........#nnnnbbnv#",
                "...........##ngnb#",
                ".............###"});
            break;
        case Wing::Down: case Wing::Turn: c.falling(); break;
        case Wing::Fold: case Wing::Dive:
            c.part(-15,-2,{
                "............#####",
                ".........###vvbbb#",
                "........#bbnbbblb#",
                "......##nbngbnbbv#",
                ".....#bnnbnnntbv#",
                "......#nnt****b#",
                "....##n**ttbbv#",
                "...#nttbbbv###",
                ".##bbbbb###",
                "#lv#####",
                "###"});
            break;
    }
    return c.pack();
}

constexpr Sprite settled(bool call,bool high,bool blink=false) noexcept {
    Cel c{};
    // Toes keep the same top-of-lantern contact during a breath or trill.
    c.part(-3,-3,{"#o#.#o#",".g#..g#","#go##go#"});
    c.part(-15,high?-10:-9,{
        ".........#######",
        "......###vvbbnn#",
        "....##gogrrrnnn#",
        "..##agrrmnnnnn#",
        "#agorm###roo##",
        "#####.#gor##",
        "....#agor#",
        "....#####"});
    c.part(-7,-12,{
        "......######",
        "....##bbbbbb#",
        "...#bbnnnnbnn#",
        "..#nbnbnbbnnbr#",
        "..#nnnnnbbmmro#",
        ".#nnnbnbmmroog#",
        "#nnnnnbbmrogag#",
        "..#nnnnmmrogo#",
        "...#nbnmrrro#",
        "....##mmrr##",
        "......####"});
    if(call) {
        c.part(-3,high?-17:-16,{
            "...#####",
            ".##vvvvv##",
            "#bbblbbbo#..##",
            ".#nnrogggo##g#",
            "..#mog###ogo#",
            "..#mro##ar##",
            "..#nro###mro#",
            "..#bnroogaag#",
            "..#bnngaag##",
            "..#bnngggg#",
            "..#bbnnoog#"});
    } else c.mask(-3,high?-15:-14,blink);
    c.part(-10,-11,{
        "......#####",
        "....##vvbbb#",
        "...#bbbbbbbn#",
        "..#nbntbbagb#",
        ".#bnnbt*bbbb#",
        ".#nnnnnt**tn#",
        "#nbngbnnnnt#",
        ".##nnnbbg##",
        "...######"});
    return c.pack();
}

// Separate constant initializers allow a strict C++17 constexpr step
// limit per cel. Leaving the array bounds is a compile error.
inline constexpr auto up=flying(Wing::Up), reach=flying(Wing::Reach),
    level=flying(Wing::Level), down=flying(Wing::Down), fold=flying(Wing::Fold),
    turn=flying(Wing::Turn), dive=flying(Wing::Dive);
inline constexpr auto perch=settled(false,false), watch=settled(false,true),
    blink=settled(false,false,true), song=settled(true,true), trill=settled(true,false);

constexpr const Sprite& body(Pose pose,unsigned t) noexcept {
    switch(pose) {
        case Pose::Perch:
            if(t>=111 && t<116)return blink;
            return t%60<21?watch:perch;
        case Pose::Call: return t%30<19?song:trill;
        case Pose::Bank: return t%60<39?turn:dive;
        default:
            // Hang on the upstroke. The wrist folds on the way back.
            switch((t%24)/3) {
                case 0: case 1: return up;
                case 2: case 7: return reach;
                case 3: case 6: return level;
                case 4: return down;
                default: return fold;
            }
    }
}
// Count the decorations as well as the body. Every future edit to an
// animated cel has to fit the same single-visitor allocation.
constexpr bool fits() noexcept {
    for(auto pose:{Pose::Flight,Pose::Bank,Pose::Perch,Pose::Call,Pose::Depart}) {
        const unsigned extra=pose==Pose::Call?6:pose==Pose::Depart?16:0;
        for(unsigned t=0;t<240;++t)
            if(body(pose,t).count+extra>kBudget)return false;
    }
    return true;
}
static_assert(fits());
} // namespace detail

// x,y are projected screen pixels at the lantern contact for Perch/Call
// and at the torso otherwise. One tile is 16 art pixels. Only the caller
// chooses the pose, direction and position. Tick is the 240-step clock.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,
              float tile,int facing,unsigned tick,bool reducedMotion,Pose pose) noexcept {
    if(!dst || room<kBudget || unsigned(pose)>unsigned(Pose::Depart) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && tile>=1 && tile<=2048 &&
         x>=-2*tile && x<=width+2*tile && y>=-tile && y<=height+2*tile))return 0;
    const unsigned t=reducedMotion?0:tick%240;
    const auto& bird=detail::body(pose,t);
    const float pitch=tile/16;
    unsigned n=0;
    auto paint=[&](int l,int top,int w,int h,unsigned c) {
        if(facing<0)l=-l-w;
        const auto channel=[c](unsigned shift){return float((c>>shift)&255)/255.f;};
        const float r=channel(16),g=channel(8),b=channel(0),a=channel(24);
        dst[n++]={x+l*pitch,y+top*pitch,x+(l+w)*pitch,y+(top+h)*pitch,
                  0,0,0,0,r,g,b,a,r,g,b,a,0u};
    };
    for(unsigned i=0;i<bird.count;++i) {
        const auto& p=bird.runs[i];
        paint(p.x,p.y,p.w,p.h,p.color);
    }
    if(pose==Pose::Call) {
        // A pair of travelling parentheses beside the open bill.
        for(int i=0;i<2;++i) {
            const int d=(int(t/5)+3*i)%6;
            const unsigned c=(unsigned(255-32*d)<<24)|0xffeb9a;
            const int u=12+d, v=-15-d/2, r=1+d/2;
            paint(u-1,v-r-1,1,1,c);
            paint(u,v-r,1,2*r+1,c);
            paint(u-1,v+r+1,1,1,c);
        }
    } else if(pose==Pose::Depart) {
        // Turn two falling quills edge-on, then show the other vane.
        // Phases are functions of the supplied tick, never particle state.
        for(int i=0;i<2;++i) {
            const int d=(int(t/4)+7*i)%15;
            const int u=-16-d, v=4+d/2, side=(d/3)%2?-1:1;
            const unsigned a=unsigned(255-12*d)<<24;
            paint(u,v,1,3,a|0xffeea7);
            paint(u+side,v-1,1,3,a|0xffb858);
            if(d%3!=1) {
                paint(u-side,v+1,1,1,a|0x7dfce7);
                paint(u+2*side,v-1,1,1,a|0xfff6cb);
            }
            paint(u-1,v-6,1,3,a|0x82f3ff);
            paint(u-2,v-5,3,1,a|0xd6fff5);
            paint(u-2,v+3,1,1,a|0xffba7b);
            paint(u+3,v+2,1,1,a|0xffd890);
        }
    }
    return n;
}
} // namespace eidolith::lumen::nightjar
