// SPDX-License-Identifier: Apache-2.0
// Include after aurora_pixels.h and uint word(int). The same integer program
// is also callable as the owner's independent CPU reference. Internal RGB order.
int field(int index) { return int(word(index)); }
uint rgbSwap(uint c) {
    return ((c&255u)<<16u)|(c&65280u)|((c>>16u)&255u);
}
uint blendRgb(uint a,uint b,uint t) {
    uint s=255u-t;
    return ((((a>>16u&255u)*s+(b>>16u&255u)*t)/255u)<<16u) |
           ((((a>>8u&255u)*s+(b>>8u&255u)*t)/255u)<<8u) |
           (((a&255u)*s+(b&255u)*t)/255u);
}
int illumination(int i) { return int((word(i)>>17u)&15u); }
int brighter(int a,int b) { return a>b?a:b; }
uint terrainPixel(int x,int y) {
    int pitch=field(1);
    int px=x-field(2),py=y-field(3);
    int col=px/pitch,row=py/pitch;
    int u=((px%pitch)*24+12)/pitch,v=((py%pitch)*24+12)/pitch;
    int tx=field(4)+col,ty=field(5)+row;
    int index=32+row*25+col;
    uint cell=word(index);
    int material=int(cell&255u);
    int depth=int((cell>>8u)&255u);
    if(depth>=128) depth-=256;
    uint layer=pixel(tx,ty,u,v,cell,row==0?0u:word(index-25),row==16?0u:word(index+25),1);
    int wx=tx*24+u,wy=ty*24+v;
    uint environment=word(25);
    bool live=(environment&4096u)!=0u;
    uint sun=environment&255u;
    uint base=0x161932u;
    if(material==0 && depth<0) {
        int band=wy<16?0:(wy>208?12:(wy-16)/16);
        base=blendRgb(0x141b43u,0xd68179u,uint(band*18));
        if(live) {
            uint noon=blendRgb(0x5089b3u,0xffdfa2u,uint(band*18));
            if(sun<128u) base=blendRgb(0x0d1335u,base,sun*2u);
            else base=blendRgb(base,noon,(sun-128u)*2u);
        }
        int dx=wrap(wx+25,768)-192,dy=wrap(wy+154,768)-224;
        int r=dx*dx+dy*dy;
        if(r<2500) base=blendRgb(base,0x95b6f4u,uint((2500-r)/22));
        if(r<625) base=live && sun<100u?0xc3e8ffu:(r<500?0xffedc4u:0xffcf9bu);
        else if((!live || sun<160u) && wrap(wx,13)==0 && wrap(wy+phase(wx),103)<3) base=0xb2dbfdu;
    }
    if(material!=0) {
        int id=int(cell>>24u);
        int at=512+(id/16*28+2+v)*448+id%16*28+2+u;
        uint texel=word(at);
        base=blendRgb(0x322740u,rgbSwap(texel),texel>>24u);
    }
    uint color=blendRgb(base,layer,layer>>24u);
    if(live && depth<2) {
        uint shadow=sun<128u?128u-sun:0u;
        if((environment&256u)!=0u) shadow+=36u;
        if(material==0 || illumination(index)==0)
            color=blendRgb(color,0x0e1840u,depth==1?shadow/2u:shadow);
    }
    if(depth>=0) {
        // Carry filtered light only onto the first solid face bordering lit air.
        int light=illumination(index)*24;
        int north=row>0?illumination(index-25):0;
        int south=row<16?illumination(index+25):0;
        int west=col>0?illumination(index-1):0;
        int east=col<24?illumination(index+1):0;
        if(material!=0) {
            light=brighter(light,brighter(north*(24-v),south*(v+1)));
            light=brighter(light,brighter(west*(24-u),east*(u+1)));
        } else {
            int horiz=u<12?west:east,vert=v<12?north:south;
            int du=abs(2*u-23),dv=abs(2*v-23);
            light=(light*(96-du-dv)+24*(horiz*du+vert*dv))/96;
        }
        int dark=depth>4?125:depth*25;
        dark-=light;
        if(dark>0) color=blendRgb(color,0x080922u,uint(dark));
        if(light>0) {
            color=blendRgb(color,material==0?0x5699cfu:0xffad65u,uint(light/2));
            if(material==3 && v<3 && north>0) color=blendRgb(color,0xffdb95u,uint(70+north*13));
        }
    }
    return color;
}
// Compact 3x5 numerals. EWS1 inventory never exceeds 8192 per material.
bool numeral(int digit,int x,int y) {
    uint bits=digit==0?31599u:digit==1?11415u:digit==2?29671u:digit==3?29647u:
        digit==4?23497u:digit==5?31183u:digit==6?31215u:digit==7?29257u:digit==8?31727u:31695u;
    return (bits&(1u<<uint(14-y*3-x)))!=0u;
}
uint hudPixel(int x,int y,uint color) {
    if(y<2 || y>=11 || x<2 || x>=126) return color;
    if(x<21) {
        if(x>=4 && x<19 && y>=5 && y<8)
            return (x-4)*field(23)<field(22)*15?0xff9973u:0x54304au;
        return 0x19162eu;
    }
    int slot=(x-21)/26;
    int dx=(x-21)%26;
    if(slot>=4 || dx==25) return color;
    if(dx>=1 && dx<7 && y>=4 && y<10)
        return rgbSwap(word(512+((slot*3)*28+2+(y-4)*4)*448+2+(dx-1)*4));
    if(dx>=9 && dx<24 && y>=4 && y<9 && (dx-9)%4!=3) {
        int n=field(10+slot),pos=(dx-9)/4;
        int value=n/(pos==0?1000:pos==1?100:pos==2?10:1);
        if((value>0 || pos==3) && numeral(value%10,(dx-9)%4,y-4)) return 0xffefd1u;
    }
    return field(8)==slot+1?0x546681u:0x19162eu;
}
// Local 8-pixel silhouettes anchored at the confirmed foot position.
// Only a confirmed Glassback telegraph adds crest height. No client animation clock.
uint wildlifePixel(int x,int y,int pitch,uint c) {
    uint mask=word(467+y/8);
    for(int i=0;mask!=0u && i<10;++i) {
        bool visible=(mask&1u)!=0u;
        mask>>=1u;
        if(!visible) continue;
        uint a=word(457+i);
        int dx=x-(int(a&511u)-64),dy=int((a>>9u)&511u)-65-y;
        if(abs(dx)>=pitch || dy<0 || dy>=pitch*2) continue;
        int u=(dx*8/pitch)*((a&524288u)!=0u?-1:1);
        int h=dy*8/pitch;
        int gait=int((a>>21u)&3u)-1;
        if((a&262144u)==0u) {
            if(h==0 && (u==-2+gait || u==2-gait)) c=0xf4b971u;
            if(h>=1 && h<=4 && abs(u)<=4-abs(h-2)) c=h==1?0xd5da83u:0x388572u;
            if(h==2 && u==-4) c=0xffca72u;
            if(h==3 && u==2) c=0x0d162bu;
            if(h==4 && u<=0 && u>=-2) c=0x94df84u;
            if((h==5 && u==-1) || (h==6 && u==-2)) c=0xcaf590u;
        } else {
            bool warning=(a&1048576u)!=0u;
            int crest=int((a>>23u)&3u);
            if(h==0 && (abs(u)==3+gait || abs(u)==1)) c=0xf6ad7eu;
            if(h>=1 && h<=5 && abs(u)<=5-abs(h-2)) c=h<3?0x392743u:0x52759au;
            if(h==2 && u>=3 && u<=4) c=warning?0xff6148u:0xafeaffu;
            if(h>=4 && h<7+crest && abs(u)<5 && (u+4)%2==0 && h+abs(u)/2<8+crest)
                c=warning?(h>=6?0xffde83u:0xff685du):0x9ce4e6u;
            // Keep the tell above the entire Surveyor, including when they overlap.
            if((a&33554432u)!=0u && u==0 && (h==12 || h>=14)) c=0xffffa1u;
        }
    }
    return c;
}
uint expedition(int x,int y) {
    uint c=terrainPixel(x,y);
    int pitch=field(1);
    bool living=(field(25)&4096)!=0;
    if(living && field(24)>0) c=wildlifePixel(x,y,pitch,c);
    int side=(field(7)&1)!=0?-1:1;
    if(field(18)!=0) {
        // The bottom of the legacy EWS1 rectangle is the simulation center.
        int ax=(x-field(16))*side+pitch/2;
        int ay=y-field(17)+(pitch*72+50)/100;
        if(ax>=0 && ax<pitch && ay>=0 && ay*2<3*pitch) {
            int pose=field(6);
            int sx=pose%9*36+2+(ax*32+16)/pitch;
            int sy=pose/9*52+2+(ay*32+16)/pitch;
            uint p=word(512+448*420+sy*324+sx);
            c=blendRgb(c,rgbSwap(p),p>>24u);
        }
        int hand=ax-pitch*3/4;
        int lift=ay-pitch;
        if(!living) {
            lift+=field(9)*pitch/300;
            if(field(8)==0 && hand>=0 && hand<=4) {
                if(hand+lift==0) c=0xb07a55u;
                if(hand>=2 && (lift==-4 || (hand==4 && lift==-3)))
                    c=(field(7)&2)!=0?0x81ffc1u:0xffdd91u;
            }
        } else if(field(8)==0 && hand>=0 && hand<=pitch*3/4) {
            int h=hand*8/pitch;
            int angle=((field(25)>>9)&3)-1;
            // Pivot at the hand. Reduced motion keeps the selected pick still.
            if((field(25)&2048)!=0 && field(9)>0) angle=field(9)*6/100-1;
            int v=lift*8/pitch-angle*h/4;
            if(h<=4 && h+v==0) c=0xb07a55u;
            if(h>=2 && h<=5 && (v==-4 || (h==5 && v==-3)))
                c=(field(7)&2)!=0?0x81ffc1u:0xffdd91u;
        } else if(field(8)>0 && hand>=0 && hand<pitch/2 && lift>=-pitch/2 && lift<0) {
            int id=(field(8)-1)*48;
            int tex=512+(id/16*28+2+(lift+pitch/2)*48/pitch)*448+2+hand*48/pitch;
            c=rgbSwap(word(tex));
        }
    }
    if(field(21)!=0) {
        int halfPitch=living?(pitch+1)/2:pitch/2;
        int dx=x-field(19)+halfPitch,dy=y-field(20)+halfPitch;
        if(dx>=0 && dx<pitch && dy>=0 && dy<pitch) {
            bool corner=(dx<2 || dx>=pitch-2) && (dy<2 || dy>=pitch-2);
            bool edge=dx==0 || dx==pitch-1 || dy==0 || dy==pitch-1;
            if(edge && corner) c=field(8)==0?0xffdf8eu:(field(7)&4)!=0?0x86ffdbu:0xff636eu;
            if(!living && dy==pitch-2 && dx*100<field(9)*pitch) c=0xfff8cbu;
            if(living && field(8)==0 && field(9)>0 && dy==pitch-1 && dx>0 && dx<pitch-1)
                c=(dx-1)*100<field(9)*(pitch-2)?0xfff8cbu:0x2a1634u;
        }
    }
    return 0xff000000u|rgbSwap(hudPixel(x,y,c));
}
