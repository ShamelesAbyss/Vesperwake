// SPDX-License-Identifier: Apache-2.0
// Run AuroraEdges.kt first. The art layer sees no raw ore or light data.
#include "../app/src/main/cpp/aurora.hpp"
#include <algorithm>
#include <array>
#include <chrono>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <vector>
using namespace eidolith::aurora;
using Clock = std::chrono::steady_clock;
using Words = std::vector<uint>;
using Crop = std::array<uint,100>;

static void require(bool ok) {
    if (!ok) throw std::runtime_error("AURORA edge comparison failed");
}

struct Board {
    int x, y;
    std::array<Crop,4> chunks{};
    explicit Board(int left,int top):x(left),y(top) {}
    PreparedSource view(int i,bool detail) const {
        return {x+i%2*8,y+i/2*8,10,10,chunks[i].data(),100,detail,1};
    }
};

static void report(const char* label, std::vector<long long> times) {
    std::sort(times.begin(),times.end());
    std::cout << label << " n=" << times.size() << " ns p50=" << times[(times.size()-1)/2]
              << " p95=" << times[(times.size()*95+99)/100-1] << '\n';
}

int main(int argc,char** argv) {
    if (argc!=2) return 2;
    std::vector<long long> incremental[2], full[2];
    for (bool detail : {false,true}) {
        std::ifstream file(argv[1],std::ios::binary);
        for (int scenario=0;scenario<16;++scenario) {
            const int cx=file.get(), cy=file.get(), ox=file.get(), oy=file.get();
            require(cx>=1 && cy>=1 && ox>=1 && oy>=1 && cx<=16 && cy<=16 && ox<=16 && oy<=16);
            require(abs(cx-ox)+abs(cy-oy)==1 && ((cx-1)/8!=(ox-1)/8 || (cy-1)/8!=(oy-1)/8));
            Board prior(-9,15), next(-9,15);
            std::array<Words,4> patched;
            for (auto& block:patched) block.resize(192*192);
            std::array<Words,4> fresh;
            for(auto& block:fresh) block.resize(192*192);
            Words original, unlit, joined(384*384), reference(joined.size());
            for (int state=0;state<9;++state) {
                std::array<uint,324> cells{};
                for (int i=0;i<324;++i) {
                    int id=file.get();
                    require(id==0 || id==3 || id==4);
                    cells[i]=uint(id) | (uint(7+i/18)<<8);
                }
                const bool visible=state==3 || state==6 || state==8;
                require((cells[oy*18+ox]&255u)==(visible?4u:3u));
                for (int k=0;k<4;++k) for (int r=0;r<10;++r)
                    std::copy_n(cells.data()+(r+k/2*8)*18+k%2*8,10,next.chunks[k].data()+10*r);

                // Same four destinations, same inputs. Exclude splitting and stitching.
                std::array<std::size_t,4> writes{};
                auto begin=Clock::now();
                for (int k=0;k<4;++k) {
                    auto prev=prior.view(k,detail);
                    require(refresh(next.view(k,detail),state?&prev:nullptr,
                                    patched[k].data(),patched[k].size(),writes[k]));
                }
                auto end=Clock::now();
                for (int k=0;k<4;++k) for (int r=0;r<192;++r)
                    std::copy_n(patched[k].data()+192*r,192,joined.data()+(r+k/2*192)*384+k%2*192);

                // Independent monolithic oracle: no dirty checks and no crop indexing.
                for (int y=0;y<384;++y) for (int x=0;x<384;++x) {
                    int i=(1+y/24)*18+1+x/24;
                    reference[y*384+x]=pixel(-8+x/24,16+y/24,x%24,y%24,
                        cells[i],cells[i-18],cells[i+18],int(detail));
                }
                require(joined==reference);
                std::size_t total=0;
                for (auto n:writes) total+=n;
                if (state==0) original=joined;
                if (state==1) require(total==0 && original==joined);
                if (state==2) { unlit=joined; require(unlit!=original && total==3); }
                if (state==4) require(unlit==joined);
                if (state==5 || state==7) require(original==joined);
                if (state==6 || state==7) {
                    require(total==(cx==ox?4u:6u));
                    require(writes[(oy-1)/8*2+(ox-1)/8]>0);
                }
                for (int y=(oy-1)*24;y<oy*24;++y) for(int x=(ox-1)*24;x<ox*24;++x)
                    if (visible) require(joined[y*384+x]==0);

                // Compare against fresh full bakes as well, without destroying the
                // incrementally maintained layers used by the next transition.
                auto start=Clock::now();
                for (int k=0;k<4;++k) {
                    auto src=next.view(k,detail);
                    require(prepare(src.left,src.top,10,10,src.cells,100,
                                    fresh[k].data(),fresh[k].size(),detail));
                }
                auto stop=Clock::now();
                require(fresh==patched);
                if (detail && (state==2 || state==5 || state==6 || state==7)) {
                    int kind=state>=6;
                    incremental[kind].push_back(std::chrono::duration_cast<std::chrono::nanoseconds>(end-begin).count());
                    full[kind].push_back(std::chrono::duration_cast<std::chrono::nanoseconds>(stop-start).count());
                }
                prior=next;
            }
        }
        require(file.peek()==EOF);
    }
    report("dark update",incremental[0]); report("dark full",full[0]);
    report("reveal or seal update",incremental[1]); report("reveal or seal full",full[1]);
    std::cout<<"PASS 16 seam cases x 9 states x 2 quality levels\n";
}
