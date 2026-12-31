// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <initializer_list>

// Seedkin occupy exactly one existing WLF1 visitor. Each part is a small
// run of solid pixels drawn at the same grounded pivot as the adult atlas.
// The game supplies the smaller pitch. No extra shrink or age estimate.
namespace eidolith::lumen::seedkin {

struct Coat {
    unsigned shade, fur, sun, accent;
};

// The nine ground grazers admitted by wild/brood.rs. No bank pair or
// scripted LEV1 visitor carries the WLF1 young bit.
constexpr Coat coat(int kind) noexcept {
    switch (kind) {
        case 18: return {0xff84402e,0xffd58332,0xffffca45,0xffffed84}; // candle frog
        case 22: return {0xff994651,0xffdb825a,0xffffb57a,0xfffc8886}; // dune hare
        case 24: return {0xff675f82,0xffb8bdd7,0xfffff4d5,0xff92e6ff}; // snow goat
        case 26: return {0xff7d3c3e,0xffbf5e39,0xffed9b53,0xffffd785}; // banner deer
        case 30: return {0xff713a43,0xffa75a3e,0xffe3924f,0xfff8d875}; // bark vole
        case 32: return {0xff56366e,0xff9250ad,0xffe6a7fb,0xff70e0de}; // veil snail
        case 38: return {0xff703f39,0xffb06a34,0xffffc960,0xff76f8de}; // script beetle
        case 40: return {0xff512f43,0xff9a363b,0xffed5932,0xffffce45}; // cinder mite
        case 42: return {0xff38304c,0xff5b466a,0xffe56651,0xffffab49}; // ash salamander
        default: return {};
    }
}

template<class Brush> struct Kit {
    Brush& b;
    const Coat c;
    // Swing follows horizontal distance, even during flight from danger.
    // Tick phases animate small details. A paused pose holds.
    const bool still, tucked, low, blink;
    const int beat, step;

    explicit Kit(Brush& brush) noexcept :
        b(brush), c(coat(b.id)), still(!b.move || b.sleeping || b.strike),
        tucked(b.sleeping || (b.sheltering && b.q.v1==1)),
        low(tucked || b.feed || b.stalking),
        blink(b.sleeping || (!still && (unsigned(b.q.y1)+b.mark)%120u<5u)),
        beat(still?0:int(((unsigned(b.q.y1)+b.mark)%60u)/15u)),
        step(still || b.feed || !b.action ? 0 : int(b.q.tg)/4) {}

    // Aubergine rims read against dusk grass and floor shadow.
    // p is cream, w a sharp catchlight.
    unsigned dye(char key) const noexcept {
        switch (key) {
            case 'd': return c.shade;
            case 'b': return c.fur;
            case 's': return c.sun;
            case 'a': return c.accent;
            case 'p': return 0xffffedce;
            case 'w': return 0xfffffff3;
            case 'r': return 0xffef8580;
            default:  return 0xff21182f;
        }
    }
    void rect(int x, int y, int w, int h, char key) noexcept {
        b.block(x/16.f,.5f+y/16.f,w/16.f,h/16.f,dye(key));
    }
    // Rasters face +x. Brush mirrors a complete run for westbound animals.
    void row(int x, int y, const char* pixels) noexcept {
        for (int i=0; pixels[i];) {
            const char k=pixels[i];
            const int start=i++;
            while (pixels[i]==k) ++i;
            if (k!='.') rect(x+start,y,i-start,1,k);
        }
    }
    template<class... Lines> void part(int x,int y,Lines... lines) noexcept {
        (row(x,y++,lines),...);
    }
    void eye(int x,int y) noexcept {
        if (blink) rect(x,y+1,2,1,'#');
        else {
            rect(x,y,2,2,'#');
            rect(x,y,1,1,'w');
        }
    }

    void hoofed(bool planted) noexcept {
        const bool kid=b.id==24;
        // A stride spans half a tile. The signed WLF1 distance advances
        // one sixteenth at a time, or 10/7 pixels at the young pitch.
        // Two diagonal pairs take turns carrying the body. Keep the hoof
        // grounded for four samples, then fold the knee on the return.
        const bool trotting=!planted && !still && !b.feed && !tucked && b.action!=0;
        const int beat8=trotting ? int(b.q.tg)%8 : 0;
        const int bob=trotting && (beat8%4==0 || beat8%4==3);
        const int back=-11-bob+(tucked?4:b.stalking?2:0);
        if (!tucked) {
            for (int i=0;i<4;++i) {
                const int x=i<2 ? -6+3*i : 2+3*(i-2);
                const bool far=(i==1 || i==3);
                constexpr int sweep[]={2,1,-1,-2,-2,-1,1,2};
                constexpr int lift[]={0,0,0,0,1,2,2,1};
                const int phase=(i==1 || i==2) ? (beat8+4)%8 : beat8;
                const int dx=trotting?sweep[phase]:0;
                const int up=trotting?lift[phase]:0;
                rect(x,back+4,2,-back-7,far?'d':'b');
                if(trotting) {
                    const int knee=up ? (i<2?-1:1) : dx/2;
                    rect(x+knee,-5,2,2,far?'d':'b');
                    rect(x+dx/2,-4,2,1,far?'d':'s');
                }
                rect(x+dx,-4,2,3-up,far?'d':'s');
                rect(x+dx,-1-up,2,1,'#');
            }
        } else {
            rect(-6,-1,12,1,'#');
        }
        // A kid carries a blue-edged fleece and dark horn buds. The fawn
        // has no antlers, just large swivelling ears and a white flag.
        if (kid) {
            part(-9,back+(beat==2),".pp","pss",".dd");
            part(-8,back,"..###.####..#",
                ".#psspsssspss#","#sssbsspbssbss#","#sbbbsbbbsbssd#",
                "#bbdbbbdbbbbd#",".#dbdddbddbd#","..##.###.###");
        } else {
            const bool raised=b.action==3 || beat==2;
            if (raised) part(-10,back-2,".pp","pps",".pss","..dd");
            else part(-10,back+1,"..ss",".pss","ppd","pp");
            part(-8,back,"..##########",
                ".#ssssssssssb#","#sbpbbppbbpbbb#","#sbbbbbbbbbbbd#",
                "#bbbpbbbbpbbpd#",".#ddbbdddpppd#","..##ddppp###");
            if (b.pattern&1u) rect(-3,back+3,1,1,'p');
        }
        const int x=tucked?1:b.feed?4:3;
        const int y=low?-7:b.watch?-16:-15-bob+(beat==3);
        rect(2,back+1,4,4,'d');
        if (low) rect(3,back+3,3,-back-6,'b');
        else {
            rect(3,y+3,3,back-y+1,'b');
            rect(5,y+4,2,back-y+1,'p');
        }
        if (kid) {
            part(x-3,y,"#bss#",".#rs#","..#d#");
            part(x,y-2,".#...#",".d#.d#",".dsbbd");
        } else if (tucked || beat==1) {
            part(x-4,y,".#####","#ssrrb#",".#dds#");
        } else {
            part(x-3,y-3,"##","#sb#",".srdb","..sb#","...d#");
        }
        if (!kid) part(x+4,y-2,"..##",".sb#","#b#");
        part(x,y,".#####","#sssbp#","#ssbbps#","#sbbbpp##",".dbppppp#","..dppdd#","...##");
        eye(x+4,y+2);
        rect(x+7,y+3,2,1,'#');
        if (kid) rect(x+1,y+1,3,1,'a');
    }

    void smallFur() noexcept {
        const bool hare=b.id==22;
        const int up=(step&1)*(hare?2:1);
        const int back=(hare && !tucked?-9:-7)-up;
        const int x=low?1:0, y=low?-6:(hare?-10:-7)-up;
        if (hare) {
            part(-8,back+2,".pp","pwp","ppd");
        } else {
            // Pink, jointed tail and a pair of sunlit dorsal stripes.
            row(-8,back+4,"rrrrd");
            row(-10,back+3,"rrr");
            rect(-10,back+1+(beat==1),1,2,'r');
        }
        part(-7,back,"..######",".#ssssbb#","#sssbbpbb#","#sbbbbbbsd","#bbddbbbsd",".#ddppppd","..######");
        if (hare) {
            part(-7,back+3,".ssb","ssbbd","sbbdd",".ddd");
            if (tucked || beat==2 || b.action==3) {
                part(x-6,y,".#######","#ssrrsss#",".#dddddbb");
            } else {
                part(x-2,y-5,".#...##","#sb..sb","#sr#bsb",".sr#sb#",".#sbssd","..#bsb");
                if (beat==1) rect(x+3,y-6,1,1,'s');
            }
        } else {
            part(-5,back+1,"aaaabs","bbbbb","aaasa");
            part(x-1,y-2,".###","#sbb#","#srr#",".#db#");
        }
        const int paw=tucked?0:step==1?1:step==3?-1:0;
        row(-5-paw,-1,"#spp#");
        row(2+paw,-1,"#pp#");
        if (back<-6) rect(-4,back+5,3,-back-6,'d');
        rect(2,y+4,2,-y-5,'b');
        part(x,y,".####","#ssbs#","#sbbbs#","#bppppp#",".dpppp#","..###");
        eye(x+3,y+1);
        rect(x+6,y+3,1,1,'r');
        if (!hare) {
            rect(x+1,y+3,2,1,'a');
            row(x+5,y+4,"ddd");
        }
    }

    void frog() noexcept {
        const int hop=(step&1)*2;
        const int y=-8-hop+(low?1:0);
        // Translucent-looking flame throat and a little tadpole tail.
        part(-8,y+3+(beat==1),"a","ssbb",".ddbb");
        part(-6,y+1,"...#####",".##ssasb#","#sbsbbbsb#","#bsbsbbbs#","#ssbbdddd#",".#dd####");
        part(-1,y,".##.###","#sa#ssa#","#baasaa#","#sssssab#",".#ppppp#","..ddddd");
        eye(3,y+1);
        if (beat==2 || b.feed) part(1,y+4,".aaa","apppa",".ddd");
        else row(2,y+5,"ppa");
        rect(-5,y+5,2,-y-6,'d');
        rect(2,y+5,2,-y-6,'b');
        row(-6-step%2,-1,"#asa#");
        row(1+step%2,-1,"#asa#");
    }

    void snail() noexcept {
        const int slide=step&1;
        part(-8,-4,"....#########","..##aabbabbba#",".#bbbbbbbaaa#","##dddddddddd#");
        row(-6+slide,-2,"pa..pp..pa");
        const int h=low?-4:-6-(beat==1);
        rect(3,h+1,3,-h-3,'a');
        for (int d:{0,3}) {
            const int x=3+d+(beat==2);
            rect(x,h-1,1,3,'a');
            eye(x,h-2);
        }
        // One luminous pearl spiral around a deep violet centre.
        part(-6,-10+slide,"...#####","..#pssss#",".#psbbbbs#","#ssbdssbs#",
            "#sbdspdbs#","#sbdssdbs#","#ssbddbss#",".#bsbbss#","..#ddbd#");
        if (!tucked) row(4,h+1,"appd");
    }

    void chitin() noexcept {
        const bool beetle=b.id==38;
        const int bob=step&1;
        const int y=(beetle?-9:-8)-bob+(tucked?1:0);
        for (int i=0;i<(beetle?3:4);++i) {
            const int x=-6+(beetle?5:3)*i;
            const int dx=bob?(i%2?1:-1):0;
            rect(x,-4,1,3,'d');
            row(x+dx-1,-2,"#s");
            row(x+dx-1,-1,"##");
        }
        if (beetle) {
            // Wing covers meet at the turquoise fork of an open rune.
            part(-8,y,"...########","..#pssssbbb#",".#sbabbabbbd#","#sbbbaabbbbd#",
                "#sbbaabbbad#","#bbaabbbadd#",".#ddbbddd##","..#######");
            if (b.pattern&1u) rect(-6,y+3,1,1,'p');
            part(3,y+2,".###","#ssb#","#bbbd#","#ddda#",".#aad");
            row(6,y+1+(beat==1),"das");
            rect(5,y+1,1,2,'s');
            eye(5,y+3);
        } else {
            part(-6,y,"...####","..#sssb#",".#sabbas#","#sbabbabs#",
                "#sbbssbbs#",".#bddddb#","..######");
            if (beat==1 || beat==2) row(-4,y+3,"aa..aa");
            part(2,y+3,".###","#sbb#","#sbbd",".#dd#");
            eye(4,y+4);
        }
    }

    void salamander() noexcept {
        const int y=-6-(step&1);
        // A tapering coal tail and bright juvenile gills behind the cheek.
        part(-11,y+(beat==1),"as",".sbb","..dbbbb","....ddd");
        part(-6,y,"..#######",".#bsbbsbb#","#bbbbbbbbb#","#bbaabbbbs#",".#ddddddd#");
        for (int x:{-4,2}) {
            const int dx=(step&1)?(x<0?1:-1):0;
            rect(x,y+3,2,-y-4,'d');
            row(x+dx-1,-1,"#saa");
        }
        const int h=low?-6:y-2;
        part(1,h-(beat==2),"s..a","bs.s",".sbb","asbb");
        part(3,h,".#####","#sbbbb#","#bbbbbb#","#bsbbbba#",".#ssssa#","..####");
        eye(7,h+1);
        rect(4,h+3,1,1,'a');
    }

    void paint(bool planted=false) noexcept {
        switch (b.id) {
            case 24: case 26: hoofed(planted); break;
            case 22: case 30: smallFur(); break;
            case 18: frog(); break;
            case 32: snail(); break;
            case 38: case 40: chitin(); break;
            case 42: salamander(); break;
        }
    }
};

} // namespace eidolith::lumen::seedkin
