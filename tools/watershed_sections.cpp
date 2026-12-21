// QA only. g++ -std=c++17 tools/watershed_sections.cpp -l:libcairo.so.2 -o sections
// ./sections <survey-dir> <output-dir> < tests/watershed-cohort.txt
#include <array>
#include <string>
#include <iostream>
#include <fstream>
#include <vector>
#include <cmath>
#include <map>
#include <stdexcept>
#include <algorithm>
// Cairo's stable C ABI. The offline headless QA host has only the runtime.
extern "C" {
struct _cairo; struct _cairo_surface;
using C=_cairo;using S=_cairo_surface;
S* cairo_image_surface_create(int,int,int);
S* cairo_image_surface_create_for_data(unsigned char*,int,int,int,int);
C* cairo_create(S*);
void cairo_set_source_rgb(C*,double,double,double);
void cairo_set_source_surface(C*,S*,double,double);
void cairo_paint(C*);
void cairo_select_font_face(C*,const char*,int,int);
void cairo_set_font_size(C*,double);
void cairo_move_to(C*,double,double);
void cairo_show_text(C*,const char*);
void cairo_rectangle(C*,double,double,double,double);
void cairo_arc(C*,double,double,double,double,double);
void cairo_fill(C*);
int cairo_surface_write_to_png(S*,const char*);
void cairo_destroy(C*);
void cairo_surface_destroy(S*);
}
constexpr unsigned palette[]={0xaca4eb,0x7cc8ab,0xa0c6cd,0xf1c387,0x6a6db1,0x55c9dc,0x4968b3,0x7ecf88,0xdf829d,0xe0a05e,0xc7e1fa,0xecce7d,0x4e9880,0x9d7358,0x76956a,0xa080bb,0x55647e,0xa49273,0x78546a,0xb3523d};
const char* names[]={"Astral","Gardens","Zephyr","Cities","Storm","Auroral","Dreadtide","Fen","Vitrial","Sunscar","Rime","Grass","Pine","Roots","Spore","Crystal","Hollow","Buried","Crust","Infernum"};
void tint(C* c,unsigned rgb){cairo_set_source_rgb(c,((rgb>>16)&255)/255.,((rgb>>8)&255)/255.,(rgb&255)/255.);}
void label(C*c,int x,int y,int size,const std::string& s,unsigned col=0xe4eff0){
    tint(c,col);cairo_set_font_size(c,size);cairo_move_to(c,x,y);cairo_show_text(c,s.c_str());
}
void dot(C*c,int x,int y,int r,unsigned col){tint(c,col);cairo_arc(c,x,y,r,0,6.284);cairo_fill(c);}
void bar(C*c,int x,int y,int w,int h,unsigned col){tint(c,col);cairo_rectangle(c,x,y,w,h);cairo_fill(c);}
void embed(C*c,std::vector<unsigned>& px,int x,int y,int w,int h){
    auto s=cairo_image_surface_create_for_data(reinterpret_cast<unsigned char*>(px.data()),1,w,h,w*4);
    cairo_set_source_surface(c,s,x,y);cairo_paint(c);tint(c,0);cairo_surface_destroy(s);
}
unsigned dim(unsigned rgb){return ((rgb&0xfcfcfc)>>2)+0x080d19;}
void sheet(const std::vector<std::string>& seeds,const std::string& dir,const std::string& out,int mode) {
    bool detail=mode==2, marks=mode==1;
    int count=12;
    const int width=detail?2140:4256,height=226+(detail?628:594)*6;
    auto s=cairo_image_surface_create(1,width,height);
    auto c=cairo_create(s);
    cairo_select_font_face(c,"DejaVu Sans",0,1);
    tint(c,0x0c1420);cairo_paint(c);
    label(c,36,52,36,detail?"UNDER THE DIVIDE    /    Watershed transects":"VESPERWAKE    /    Twelve blind worlds",0xf6db9c);
    label(c,36,93,22,detail?"Tiny    •    x = −256 to +255    •    y = 96 to 367    •    two pixels per tile    •    same depth in every panel":"Tiny    •    Medium    •    unbound    /    left   Deep Country 02     +     right   Watershed 03     /     original coordinates at one pixel per tile     /     dark patches show openings, bright blue marks water");
    for(int i=0;i<20;i++){
        int x=36+(i%10)*206,y=132+34*(i/10);
        bar(c,x,y-19,22,22,palette[i]);label(c,x+29,y,18,names[i]);
    }
    if(marks) {
        label(c,2160,130,23,"S  Landing     M  Mill     F  Flint reservation     D  Descent     B  Belfry     R  Buried stair     W  Beacon",0xffdb9c);
        label(c,2160,169,21,"Marked sites are generated candidates. Nearby labels are staggered. Travel may require excavation.");
    }
    std::map<std::string,std::string> code={{"Spawn","S"},{"AqueductSpan","M"},{"EarlyDiscovery","F"},{"DescentMouth","D"},{"Ruin1","B"},{"Ruin2","R"},{"Ruin3","W"}};
    for(int i=0;i<count;i++)for(int rev=detail?3:2;rev<=3;rev++){
        int x=36+(i%2)*2110+(detail?0:rev-2)*1036,y=252+(i/2)*(detail?628:594);
        if(detail) x=36+(i%2)*1054;
        auto root=dir+"/"+seeds[i]+"-"+std::to_string(rev);
        std::ifstream f(root+".raw",std::ios::binary);
        std::vector<unsigned char> data(1024*512*3);
        if(!f.read(reinterpret_cast<char*>(data.data()),data.size()))throw std::runtime_error(root);
        std::vector<unsigned> px(1024*512);
        for(int j=0;j<512;j++)for(int k=0;k<1024;k++){
            auto p=&data[3*(1024*j+k)];
            auto col=palette[p[0]];
            if(p[1]==1)col=p[0]==6?0x3049a2:0x2c99c3;
            else if(p[1]==2)col=0xff8135;
            else if(p[2]==0)col=dim(col);
            else if(p[1]==10)col=0x24182a;
            else if(p[2]==4)col=0xe4dda7;
            px[1024*j+k]=col;
        }
        std::string side=data[3*1024*160]==5?"Auroral":"Dreadtide";
        label(c,x,y-16,21,std::to_string(i+1)+"    /    "+seeds[i]+"       "+(rev==2?"DEEP COUNTRY":"WATERSHED"),rev==2?0x9aafc1:0x8cdbc8);
        if(!detail)label(c,x+671,y-16,18,side+"     —     "+(side=="Dreadtide"?"Auroral":"Dreadtide"));
        if(detail){
            std::vector<unsigned> crop(1024*544);
            for(int b=0;b<544;b++)for(int a=0;a<1024;a++)crop[b*1024+a]=px[(96+b/2)*1024+256+a/2];
            embed(c,crop,x,y,1024,544);
            for(int d:{160,256,320}) {bar(c,x,y+2*(d-96),17,2,0xffdda1);label(c,x+22,y+2*(d-96),16,std::to_string(d),0xffdda1);}
        } else embed(c,px,x,y,1024,512);
        if(!marks)continue;
        std::ifstream meta(root+".txt");std::string key;
        int a,b;
        std::array<int,5> last{};last.fill(-90);
        std::map<int,std::vector<std::pair<std::string,int>>> sites;
        while(meta>>key>>a>>b)if(code.count(key))sites[a+512].push_back({code[key],b});
        for(auto &site:sites)for(auto &z:site.second){
            int u=site.first,v=z.second,level=0;
            while(level<4 && last[level]>u-30)level++;
            last[level]=u;
            int cx=x+u,top=y+25+level*24;
            auto color=z.first=="S"?0xfff2a9:0xeffafa;
            bar(c,cx,top,1,std::max(1,y+v-top),color);
            dot(c,cx,y+v,5,0x080f17);dot(c,cx,y+v,3,color);
            dot(c,cx,top,13,color);label(c,cx-7,top+6,17,z.first,0x101829);
        }
    }
    const auto path=out+"/Watershed-"+(detail?"transects":marks?"annotated":"clean")+".png";
    if(cairo_surface_write_to_png(s,path.c_str())) throw std::runtime_error(path);
    cairo_destroy(c);cairo_surface_destroy(s);
}
int main(int argc,char**argv){
    if(argc!=3)return 2;
    std::vector<std::string> seeds;std::string row;
    while(std::cin>>row)seeds.push_back(row);
    if(seeds.size()!=12)return 1;
    for(int i=0;i<3;i++)sheet(seeds,argv[1],argv[2],i);
}
