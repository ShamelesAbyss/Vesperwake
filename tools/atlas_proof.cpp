// SPDX-License-Identifier: Apache-2.0
// Host QA. g++ -std=c++17 -Iapp/src/main/cpp tools/atlas_proof.cpp -l:libcairo.so.2
// Run from the repository root with one output PNG path. No Android dependencies.
#include "eidolith_wild.hpp"
#include <array>
#include <fstream>
#include <sstream>
#include <string>
#include <stdexcept>
#include <cctype>
extern "C" {
struct C;struct S;struct P;
S* cairo_image_surface_create(int,int,int);
C* cairo_create(S*);
void cairo_set_source_rgb(C*,double,double,double);
void cairo_set_source(C*,P*);
void cairo_set_antialias(C*,int);
P* cairo_pattern_create_linear(double,double,double,double);
void cairo_pattern_add_color_stop_rgba(P*,double,double,double,double,double);
void cairo_pattern_destroy(P*);
void cairo_paint(C*);
void cairo_select_font_face(C*,const char*,int,int);
void cairo_set_font_size(C*,double);
void cairo_move_to(C*,double,double);
void cairo_show_text(C*,const char*);
void cairo_rectangle(C*,double,double,double,double);
void cairo_fill(C*);
int cairo_surface_write_to_png(S*,const char*);
void cairo_destroy(C*);
void cairo_surface_destroy(S*);
}
struct Q {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    unsigned flags;
};
void tint(C*c,unsigned rgb){cairo_set_source_rgb(c,(rgb>>16)/255.,((rgb>>8)&255)/255.,(rgb&255)/255.);}
void label(C*c,int x,int y,int size,const std::string& s,unsigned col=0xd1e4ef){
    tint(c,col);cairo_set_font_size(c,size);cairo_move_to(c,x,y);cairo_show_text(c,s.c_str());
}
void bar(C*c,int x,int y,int w,int h,unsigned col){tint(c,col);cairo_rectangle(c,x,y,w,h);cairo_fill(c);}
void sample(C*c,int id,float x,float y,float u,float side,float action,float time,bool silhouette){
    using namespace eidolith::lumen;
    Q in{x,y,u,time,float(id),side,action,0,1,4,0,0,0,0,0,3,8};
    Q parts[kAtlasAnimalBudget];
    unsigned n=drawWild(in,parts,kAtlasAnimalBudget,2000,2000);
    if(!n)throw std::runtime_error("empty native animal");
    cairo_set_antialias(c,1);
    for(unsigned i=0;i<n;++i){
        auto q=parts[i];
        if(silhouette)tint(c,0x172239);
        else {
            auto p=cairo_pattern_create_linear(0,q.y0,0,q.y1);
            cairo_pattern_add_color_stop_rgba(p,0,q.tr,q.tg,q.tb,q.ta);
            cairo_pattern_add_color_stop_rgba(p,1,q.br,q.bg,q.bb,q.ba);
            cairo_set_source(c,p);cairo_pattern_destroy(p);
        }
        cairo_rectangle(c,q.x0,q.y0,q.x1-q.x0,q.y1-q.y0);cairo_fill(c);
    }
    cairo_set_antialias(c,0);
}
int main(int argc,char**argv){
    if(argc!=2)return 2;
    std::array<std::string,44> names{};
    std::ifstream file("docs/LIVING_ATLAS.tsv");
    std::string line;
    while(std::getline(file,line)){
        std::istringstream fields(line);
        std::string id,role,home,link;
        for(auto s:{&id,&role,&home,&link})std::getline(fields,*s,'\t');
        if(link.rfind("WLD1 actor ",0)!=0)continue;
        int key=std::stoi(link.substr(11));
        auto name=id.substr(4+home.size());
        bool start=true;
        for(char&ch:name){
            if(ch=='-')ch=' ';
            else if(!start)ch=char(std::tolower(static_cast<unsigned char>(ch)));
            start=ch==' ';
        }
        names.at(key)=name;
    }
    auto s=cairo_image_surface_create(1,1520,1748);
    auto c=cairo_create(s);
    cairo_select_font_face(c,"DejaVu Sans",0,1);
    tint(c,0x0e1525);cairo_paint(c);
    label(c,30,48,31,"VESPERWAKE     /     A field guide in motion",0xffdd95);
    label(c,32,82,18,"Native command 8    •    72 px per tile      /      20 px      /      reversed silhouette at 48 px     •     host pose study, no GPU or encounter evidence");
    for(int id=4;id<=43;++id){
        if(names[id].empty())throw std::runtime_error("missing ID "+std::to_string(id));
        int i=id-4,x=30+i%4*368,y=106+i/4*162;
        bar(c,x,y,354,150,0x24334a);
        bar(c,x,y+34,177,116,0x53687b);
        bar(c,x+177,y+34,66,116,0x354560);
        bar(c,x+243,y+34,111,116,0xb7d5d7);
        label(c,x+13,y+24,18,std::to_string(id)+"    "+names[id]);
        sample(c,id,x+88,y+105,72,1,1,7,false);
        sample(c,id,x+210,y+101,20,1,1,7,false);
        sample(c,id,x+298,y+103,48,-1,1,7,true);
    }
    int result=cairo_surface_write_to_png(s,argv[1]);
    cairo_destroy(c);cairo_surface_destroy(s);
    return result;
}
