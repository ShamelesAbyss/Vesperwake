// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_vulkan_scene.hpp"
#include <cassert>
using namespace eidolith;
int main() {
 std::array<uint8_t,68+12+272+28+12> b{};
 auto set=[&](size_t i,uint32_t v){for(unsigned j=0;j<4;++j)b[4*i+j]=uint8_t(v>>(8*j));};
 set(0,0x31535745);set(1,1);for(unsigned j=0;j<5;++j)set(2+j*2,j+1);
 set(12,64);set(13,48);set(14,284);set(15,28);set(16,12);
 set(17,64);set(18,48);set(19,1);set(22,64);set(23,64);
 for(unsigned j=24;j<88;++j)set(j,0xffffffff);
 set(24,96); set(25,144);
 set(88,10);set(89,20);set(90,8);set(91,12);set(92,1);set(93,2);set(94,1);
 set(95,40);set(96,30);set(97,1);
 vulkan_scene::GpuPacket p{};
 assert(vulkan_scene::encode(b.data(),b.size(),{1,2,3,4,5},p));
 assert(vulkan_scene::valid(p.words.data(),p.count)&&p.words[7]==96&&p.words[8]==144&&p.words[9]==0xffffffff);
 assert(p.words[71]==9&&p.words[72]==10&&p.words[73]==20&&p.words[74]==18&&p.words[75]==32);
 assert(p.words[87]==34&&p.words[88]==30&&p.words[89]==38&&p.words[90]==31);
 assert(!vulkan_scene::encode(b.data(),b.size(),{1,2,3,3,5},p));
 set(97,0);assert(vulkan_scene::encode(b.data(),b.size(),{1,2,3,4,5},p)&&p.words[71]==5);
 set(24,240);assert(!vulkan_scene::encode(b.data(),b.size(),{1,2,3,4,5},p));
 return 0;
}
