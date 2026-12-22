// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <cstdint>
#include <vector>

// Paint once at font upload. Rows 0..111 are reserved for the font, and each
// mark keeps a transparent gutter. FieldStrip.kt selects these same rectangles.
namespace eidolith::lumen::field_marks {
using Ink = uint32_t;
inline constexpr Ink
    plum=0x42345a, ink=0x231d36, violet=0x9070bf, lilac=0xd4b3ff,
    copper=0xc47455, wood=0x80455a, orange=0xff9e5c, gold=0xffdb88,
    mint=0x90f4cb, leaf=0x40b29d, fir=0x286375, white=0xfff2d5,
    steel=0x7996cd, ice=0xc4e3f8, sky=0x72c8f4, rose=0xf5728d;

struct Tile {
    std::vector<uint8_t>& rgba;
    int x0, y0, width, height;

    void box(int x, int y, int w, int h, Ink color) const {
        for (int py=y; py<y+h; ++py) for (int px=x; px<x+w; ++px) {
            if (px<0 || px>=width || py<0 || py>=height) continue;
            auto* dst=&rgba[static_cast<size_t>(((y0+py)*256+x0+px)*4)];
            dst[0]=static_cast<uint8_t>(color>>16);
            dst[1]=static_cast<uint8_t>(color>>8);
            dst[2]=static_cast<uint8_t>(color);
            dst[3]=255;
        }
    }
    void dot(int x,int y,Ink c) const { box(x,y,1,1,c); }
    void star(int x,int y,Ink c) const {
        box(x-1,y,3,1,c); box(x,y-2,1,5,c); dot(x,y,white);
    }
    void coin(int x,int y) const {
        box(x+1,y,5,7,copper); box(x,y+1,7,5,orange);
        box(x+1,y,5,5,gold); box(x+2,y+1,2,2,white); box(x+4,y+2,1,3,copper);
    }
    void hut(int x,int y,bool stall) const {
        box(x+2,y+6,12,8,wood); box(x+4,y+7,8,6,ink);
        box(x+3,y+7,1,6,copper); box(x+12,y+7,1,6,copper);
        if (stall) {
            for (int i=0;i<4;++i) {
                box(x+3+i*3,y+2,3,4,i%2?orange:rose);
                box(x+2+i*3,y+4,3,4,i%2?white:rose);
                box(x+2+i*3,y+7,3,1,i%2?gold:copper);
            }
            box(x+1,y+1,14,1,gold); box(x+1,y+11,14,2,orange);
            box(x+5,y+10,2,1,mint); box(x+8,y+9,3,2,gold);
        } else {
            box(x+11,y+2,2,5,orange);
            for (int i=0;i<7;++i) {
                box(x+7-i,y+1+i,i*2+2,1,plum);
                box(x+7-i,y+1+i,2,1,gold); box(x+7+i,y+1+i,2,1,copper);
            }
            box(x+5,y+9,2,4,copper); box(x+9,y+9,2,2,gold); dot(x+9,y+9,white);
        }
        box(x+1,y+14,14,1,plum);
    }
    void tree(int x,int y,Ink shade,Ink leaves) const {
        box(x+5,y+7,2,7,copper); box(x+4,y+13,5,1,wood);
        for (int i=0; i<3; ++i) {
            box(x+4-i,y+i*3,4+i*2,2,leaves);
            box(x+3-i,y+i*3+2,6+i*2,2,shade);
            box(x+3-i,y+i*3+1,3,1,leaves);
        }
    }
    void wheel(int x,int y) const {
        for (int i=0;i<11;++i) {
            box(x+2+i,y+2+i,2,1,copper); box(x+2+i,y+12-i,2,1,copper);
        }
        box(x+7,y,2,16,orange); box(x,y+7,16,2,copper);
        for (int i=0;i<2;++i) {
            box(x+4,y+1+i*12,8,2,gold); box(x+1+i*12,y+4,2,8,orange);
            box(x+2+i*9,y+2,3,3,orange); box(x+2+i*9,y+11,3,3,copper);
        }
        box(x+6,y+6,4,4,wood); box(x+7,y+7,2,2,white);
    }
    void mark(int id) const {
        const auto handle=[&] {
            for (int i=0;i<11;++i) {
                box(1+i,12-i,2,3,copper); dot(1+i,12-i,gold);
            }
        };
        switch(id) {
        case 0: // Trail
            box(7,1,2,14,copper); box(6,13,4,2,wood);
            box(2,3,11,4,gold); box(13,4,2,2,gold); box(3,6,9,1,orange);
            box(3,8,9,3,leaf); dot(2,9,mint); box(4,8,5,1,mint); break;
        case 1: tree(2,1,fir,leaf); box(7,1,2,2,mint); star(12,5,gold); break;
        case 2: handle(); box(4,1,6,2,white); box(8,2,4,2,ice); box(10,4,3,2,ice);
            box(12,6,2,4,steel); box(13,8,2,4,ice); box(8,4,2,2,orange); break;
        case 3: hut(0,0,true); break;
        case 4: // Water curling over a ledge
            box(2,5,6,3,steel); box(6,2,7,3,sky); box(9,4,6,3,ice);
            box(7,3,4,1,white); box(4,6,5,3,sky); box(2,8,5,4,leaf);
            box(1,11,8,2,sky); box(7,10,8,3,mint); box(4,13,7,1,steel);
            box(9,8,3,1,ice); dot(13,8,white); break;
        case 5: // Kit satchel
            box(5,1,6,4,gold); box(6,2,4,2,ink); box(2,5,12,10,wood);
            box(1,7,14,5,copper); box(3,4,10,4,orange); box(4,4,8,1,gold);
            box(4,10,8,4,copper); box(5,10,6,1,gold); box(6,7,4,2,mint); break;
        case 6: hut(0,0,false); break;
        case 7: // Loft
            box(1,5,14,9,copper); box(2,3,12,5,orange); box(3,3,10,1,gold);
            box(1,8,14,1,ink); box(3,5,1,9,wood); box(12,5,1,9,wood);
            box(6,7,4,4,gold); box(7,8,2,2,wood); break;
        case 8: // Branch
            handle(); box(6,5,2,4,copper); box(3,2,4,3,leaf);
            box(2,1,3,2,mint); box(11,1,4,3,mint); box(10,3,3,2,leaf); break;
        case 9: // Cord
            for (int i=0;i<3;++i) {
                box(4,3+i*4,8,2,copper); box(5,2+i*4,6,2,gold);
                box(2,4+i*4,3,2,orange); box(11,4+i*4,3,2,wood);
            }
            box(7,3,2,10,wood); box(8,4,1,8,orange); break;
        case 10: case 30: // Flake / crystal
            for (int i=0;i<7;++i) {
                box(7-i/2,1+i,2+i,13-2*i,id==10?steel:violet);
                box(6-i/2,2+i,2,2,id==10?ice:lilac);
            }
            box(6,5,2,5,white); box(10,7,1,4,plum); break;
        case 11: case 26: // Axe / hammer
            handle(); box(6,1,5,3,steel); box(9,3,5,3,ice);
            box(11,5,4,3,steel); box(9,7,6,2,white);
            if (id==11) { box(8,6,4,2,ice); box(7,8,4,2,white); }
            else box(4,2,4,3,ice);
            box(8,4,2,2,gold); break;
        case 12: // timber
            for (int i=0;i<2;++i) {
                box(3+i,3+i*6,10,5,wood); box(3+i,3+i*6,9,2,copper);
                box(2+i,3+i*6,4,5,orange); box(2+i,4+i*6,4,2,gold); dot(4+i,5+i*6,wood);
            }
            box(9,3,1,11,leaf);break;
        case 13: case 34: // Seedling / moss
            box(7,6,2,6,leaf); box(3,4,4,4,leaf); box(1,3,4,3,mint);
            box(9,4,4,3,leaf); box(10,2,5,3,mint);
            box(3,11,10,3,id==13?copper:leaf); box(5,10,6,2,id==13?gold:mint); break;
        case 14: // Timber brace
            box(6,4,4,11,copper); box(1,2,14,3,orange); box(3,2,10,1,gold);
            for (int i=0;i<4;++i) { box(2+i,5+i,2,1,wood); box(12-i,5+i,2,1,wood); }
            box(5,12,6,2,steel); break;
        case 15: // Pruning knife
            handle(); box(9,1,5,4,ice); box(8,4,5,2,steel); box(8,3,3,2,white);
            box(3,10,3,3,wood); box(10,10,4,2,leaf); box(12,9,3,2,mint); break;
        case 16: case 33: // sand / soil
            for (int i=0;i<5;++i) box(5-i,8+i,6+i*2,2,id==16?orange:wood);
            box(3,9,8,2,id==16?gold:copper); box(6,7,4,2,id==16?white:orange);
            if (id==16) { dot(8,2,gold); box(6,4,2,2,gold); dot(10,5,orange); }
            else { box(4,7,2,1,copper); box(9,12,3,1,copper); } break;
        case 17: // Lamp
            box(6,0,4,4,gold); box(4,3,8,11,copper); box(5,5,6,7,orange);
            box(6,6,4,5,gold); box(7,7,2,3,white); box(3,3,10,2,steel);
            box(3,12,10,2,wood); box(4,12,8,1,gold); break;
        case 18: // Blade
            handle(); for (int i=0;i<8;++i) { box(6+i,8-i,2,3,steel); dot(6+i,8-i,white); }
            for (int i=0;i<5;++i) box(3+i,7+i,2,2,gold);
            break;
        case 19: // Life
            box(2,3,5,8,rose); box(9,3,5,8,rose); box(1,5,14,4,rose);
            for(int i=0;i<5;++i) box(3+i,9+i,10-i*2,1,rose);
            box(3,4,3,2,white); box(5,10,4,1,orange); break;
        case 20: coin(2,7); coin(7,2); break;
        case 21: // Float and line
            box(7,0,1,5,ice); box(5,4,6,6,rose); box(6,3,4,2,rose);
            box(5,7,6,3,white); box(7,10,2,2,copper);
            box(1,11,5,1,sky); box(10,11,5,1,mint); box(4,13,8,1,ice); break;
        case 22: // Catch
            box(2,6,10,5,leaf); box(4,5,6,7,sky); box(3,8,7,3,mint);
            box(6,3,4,2,orange); box(11,7,3,3,leaf); box(13,5,2,7,mint);
            dot(4,7,ink); box(3,10,4,1,white); break;
        case 23: // Supper
            box(1,8,14,2,gold); box(2,10,12,2,copper); box(4,12,8,2,orange);
            box(3,7,10,2,rose); box(5,7,3,1,mint);
            for(int i=0;i<2;++i){ box(5+4*i,4,1,2,white); box(6+4*i,1,1,3,ice); } break;
        case 24: // Gate
            for(int i=0;i<3;++i) box(3+4*i,3,2,11,steel);
            box(1,2,14,2,ice); box(2,6,12,2,copper); box(2,11,12,2,copper);
            box(7,6,2,2,gold); break;
        case 25: wheel(0,0); break;
        case 27: case 28: // Previous / next
            for(int i=0;i<6;++i) {
                const int x=id==27?3+i:10-i;
                box(x,7-i,3,2,mint); box(x,7+i,3,2,leaf);
            }
            box(4,7,8,2,white); break;
        case 29: // Shield
            box(3,3,10,7,gold); box(5,2,6,10,orange);
            box(4,4,8,5,violet); box(6,5,4,8,plum);
            box(6,12,4,2,gold); star(8,7,white); break;
        case 31: // Quiver
            for (int i=0;i<3;++i) {
                box(3+4*i,3,1,10,copper); box(2+4*i,9,3,3,leaf);
                box(2+4*i,3,3,2,gold); dot(3+4*i,2,white);
            }
            break;
        case 32: // Wing
            for(int i=0;i<4;++i) {
                box(2+i*2,3+i*2,11-i*2,2,i%2?steel:ice);
                box(2+i*2,3+i*2,4,1,white);
            }
            box(10,5,3,7,violet); box(12,9,2,4,gold); break;
        case 35: // Remedy
            box(6,1,4,5,ice); box(5,1,6,2,copper); box(3,6,10,6,white);
            box(4,5,8,9,ice); box(4,8,8,4,leaf); box(5,12,6,1,fir);
            box(5,7,2,3,mint); dot(5,6,white); break;
        default: break;
        }
    }

    // A scene is a continuous inlay behind the four action positions. A
    // vacant position exposes landscape, never a button or a placeholder.
    void scene(int id) const {
        const bool below=id==2 || id==5;
        const bool water=id==3 || id==4;
        const Ink sun=id==4?ice:gold;
        for (int y=0; y<18; ++y) {
            const int v=y<12?y:12;
            box(0,y,width,1,below?0x282139+v*0x020102:0x272444+v*0x070404);
        }
        for (int i=0;i<22;++i) dot((i*37+5)%width,1+i*i%11,i%6?steel:white);
        const int moon=below?94:78;
        for (int i=0;i<4;++i) box(moon-4+i,6-1-i,9-2*i,3+2*i,below?orange:sun);
        box(moon-7,7,10,1,below?wood:0xe99d84);
        for (int x=0;x<width;++x) {
            const int a=x%31, b=(x+11)%23;
            const int ridge=6+(a<=15?a:30-a)/3;
            const int bank=9+(b<=11?b:22-b)/3;
            box(x,ridge,1,18-ridge,0x494469);
            box(x,bank,1,18-bank,0x343459);
            if (below) {
                box(x,0,1,1+(x*7%13)/4+(x%14==1?4:0),ink);
            }
        }
        if (water) {
            box(0,12,width,6,0x335279); box(0,12,width,1,0x4d90a1);
            for(int i=0;i<18;++i) box((i*43+9)%width,13+i%5,2+i%6,1,i%3?steel:mint);
            for(int i=0;i<4;++i) box(moon-2+i%2,12+i,5-i,1,i%2?orange:gold);
        } else {
            box(0,13,width,5,ink);
            for(int i=0;i<19;++i) box((i*31)%width,12-i%2,2+i%8,2,i%2?plum:fir);
        }
        switch(id) {
        case 0: // Walking trail
            for(int i=0;i<6;++i) box(66-i*4,12+i,4+2*i,1,i%2?wood:copper);
            tree(96,0,ink,fir); tree(103,2,ink,fir); break;
        case 1:
            for(int x:{15,31,44,88,97}) tree(x,(x/3)%3,ink,fir);
            tree(20,1,fir,leaf); tree(29,3,ink,fir);
            for(int i=0;i<9;++i) dot(10+i*12,11-i%7,mint);
            break;
        case 2:
            for(int x:{16,42,79,100}) {
                box(x,3,3,13,wood); box(x,4,1,10,copper); box(x-5,2,13,2,copper);
                box(x+2,6,2,3,gold); dot(x+3,6,white);
            }
            for(int i=0;i<8;++i) box(55+i*2,14-i%4,2,2+i%4,i%2?lilac:violet);
            break;
        case 3: // Leaping fish at dusk
            box(59,7,6,3,leaf); box(60,6,4,2,mint); box(65,8,2,3,orange);
            dot(60,7,ink); box(61,9,2,1,white); dot(56,10,ice); dot(69,9,mint);
            box(53,12,5,1,white); box(64,13,5,1,sky); box(51,14,10,1,steel); break;
        case 4: hut(20,0,false); wheel(35,1); box(52,7,24,2,copper);
            for (int i=0;i<4;++i) box(53+6*i,9,2,5,wood);
            break;
        case 5: // Forge
            for(int x:{23,66,92}) {
                box(x,10,15,6,wood); box(x-1,9,17,2,copper); box(x+2,12,11,4,orange);
                for(int i=0;i<5;++i) box(x+3+2*i,9-i%3,1,3+i%3,i%2?gold:orange);
                box(x+5,13,5,2,white);
            }
            break;
        case 6: case 7:
            hut(23,1,id==7); tree(37,0,ink,fir);
            hut(84,0,false); tree(98,1,ink,fir);
            if (id==7) hut(54,0,true);
            else { box(56,14,8,2,wood); box(58,11,4,4,orange); box(59,10,2,4,gold); }
            break;
        default: break;
        }
        for (int j=0;j<2;++j) {
            const int edge=j?width-1:0;
            for(int i=0;i<16;++i) {
                const int x=edge+(j?-i:i);
                const int h=(i*3)%8+2;
                box(x,18-h,1,h,ink);
                if(i%3==1) box(x,17-h,1,3,leaf);
                if(i==7 || i==12) { box(x,7,1,8,leaf); box(x-1,6,2,3,gold); }
            }
        }
    }
};

inline void paint(std::vector<uint8_t>& rgba) {
    if (rgba.size()!=256u*256u*4u) return;
    for (int i=0;i<36;++i) Tile{rgba,2+(i%12)*20,114+(i/12)*20,16,16}.mark(i);
    for (int i=0;i<8;++i) Tile{rgba,2+(i%2)*128,177+(i/2)*20,124,18}.scene(i);
}
} // namespace eidolith::lumen::field_marks
