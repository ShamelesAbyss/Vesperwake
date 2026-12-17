"""Derive a disposable paired C++ oracle from the exact Vesperwake readback source."""
import hashlib
from pathlib import Path
import sys
if len(sys.argv)!=3:
    raise SystemExit("usage: gen_vulkan_paired.py PINNED_ORACLE_CPP NEW_CPP")
raw=Path(sys.argv[1]).read_bytes()
if hashlib.sha256(raw).hexdigest()!="800c80ce1e62ccd241bcb522c16348ffb14dd0487655f6805f7cbca1a62254eb":
    raise SystemExit("unexpected canonical Vulkan test source bytes")
source=raw.decode("utf-8")
h=source[:source.index('int main(')]
h=h.replace('#include <array>','#include <array>\n#include <algorithm>\n#include <chrono>\n#include <memory>')
h=h.replace('    bool mapped = false;','    bool mapped = false;\n    bool ownDevice = true;')
h=h.replace('            vkDestroyDevice(device, nullptr);','            if (ownDevice) vkDestroyDevice(device, nullptr);')
device=source[source.index('    State s;'):source.index('    VkImageCreateInfo ii')]
device=device.replace('State s;', 'State parent;').replace('s.instance','parent.instance').replace('s.device','parent.device')
record=source[source.index('    VkImageCreateInfo ii'):source.index('    VkFenceCreateInfo fi')]
record=record.replace('begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT','begin.flags=0')
record=record.replace('VkCommandBuffer cmd{}; check','cmd=VK_NULL_HANDLE; check')
body=r'''int main(int argc, char** argv) try {
    if (argc!=8) throw std::runtime_error("single.spv batch.spv oracle.rgba and 4 grids required");
    const bool atlas=true;
    std::array<vesper::atlas::PushRows,4> all{};
    std::array<uint32_t,16> batchRows{};
    for(size_t j=0;j<4;++j) {
        all[j]=readGrid(argv[4+j]);
        for(size_t k=0;k<4;++k) batchRows[j*4+k]=all[j][k];
    }
''' + device.replace('    const VkDeviceSize bytes=side*side*4*layers;\n','') + r'''
    std::array<std::unique_ptr<State>,5> targets{};
    std::array<VkCommandBuffer,5> commands{};
    std::array<const unsigned char*,5> mapped{};
    for(size_t j=0;j<targets.size();++j) {
        targets[j]=std::make_unique<State>();
        auto& s=*targets[j]; s.device=parent.device; s.ownDevice=false;
        auto& cmd=commands[j]; const bool batch=j==4;
        const auto& rows=all[batch?0:j]; const uint32_t layers=batch?4:1;
        const VkDeviceSize bytes=side*side*4*layers;
        const char* shader=argv[batch?2:1];
''' + record + r'''
        void* ptr=nullptr;
        check(vkMapMemory(s.device,s.bm,0,VK_WHOLE_SIZE,0,&ptr),"map");
        s.mapped=true; mapped[j]=static_cast<unsigned char*>(ptr);
    }
    std::array<unsigned char,16384> oracle{};
    std::ifstream in(argv[3],std::ios::binary|std::ios::ate);
    if(in.tellg()!=static_cast<std::streamoff>(oracle.size())) throw std::runtime_error("oracle size");
    in.seekg(0);
    if(!in.read(reinterpret_cast<char*>(oracle.data()),oracle.size())) throw std::runtime_error("oracle read");
    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    fi.flags=VK_FENCE_CREATE_SIGNALED_BIT;
    check(vkCreateFence(parent.device,&fi,nullptr,&parent.fence),"fence");
    std::array<VkSubmitInfo,5> each{};
    for(size_t j=0;j<each.size();++j) {
        each[j].sType=VK_STRUCTURE_TYPE_SUBMIT_INFO;
        each[j].commandBufferCount=1; each[j].pCommandBuffers=&commands[j];
    }
    VkSubmitInfo combined{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    combined.commandBufferCount=4; combined.pCommandBuffers=commands.data();
    using clk=std::chrono::steady_clock;
    auto sample=[&](size_t mode) {
        check(vkResetFences(parent.device,1,&parent.fence),"reset");
        const auto start=clk::now();
        if(mode==0) {
            for(size_t j=0;j<4;++j) check(vkQueueSubmit(queue,1,&each[j],j==3?parent.fence:VK_NULL_HANDLE),"submit single");
        } else if (mode==1) {
            check(vkQueueSubmit(queue,1,&combined,parent.fence),"submit combined singles");
        } else {
            check(vkQueueSubmit(queue,1,&each[4],parent.fence),"submit batch");
        }
        const auto submitted=clk::now();
        check(vkWaitForFences(parent.device,1,&parent.fence,VK_TRUE,5'000'000'000ULL),"wait");
        const auto ended=clk::now();
        for(size_t j=(mode==2?4:0);j<(mode==2?5:4);++j) {
            VkMappedMemoryRange range{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE};
            range.memory=targets[j]->bm; range.size=VK_WHOLE_SIZE;
            check(vkInvalidateMappedMemoryRanges(parent.device,1,&range),"invalidate");
            const auto* exp=oracle.data()+(j==4?0:j*4096);
            if (!std::equal(exp,exp+(j==4?16384:4096),mapped[j])) throw std::runtime_error("qualified bytes diverged");
        }
        return std::array<long long,2>{
            std::chrono::duration_cast<std::chrono::nanoseconds>(submitted-start).count(),
            std::chrono::duration_cast<std::chrono::nanoseconds>(ended-start).count()};
    };
    constexpr size_t warmup=36,samples=180;
    enum { separate, combinedSingle, batchMode };
    const std::array<std::array<size_t,3>,6> orders{{{{0,1,2}},{{0,2,1}},{{1,0,2}},{{1,2,0}},{{2,0,1}},{{2,1,0}}}};
    std::fprintf(stderr,"CPU ICD: %s; queue family %u; %zu warmups, %zu measured per mode\n",chosen.deviceName,qf,warmup,samples);
    std::puts("round,order,mode,enqueue_ns,submit_to_fence_ns");
    for(size_t j=0;j<warmup+samples;++j)
        for(size_t k=0;k<3;++k) {
            const auto mode=orders[j%6][k];
            const auto r=sample(mode);
            if(j>=warmup) std::printf("%zu,%zu,%zu,%lld,%lld\n",j-warmup,k,mode,r[0],r[1]);
        }
    std::fprintf(stderr,"PAIRED_PASS exact 16384 bytes per completed sample (%zu rounds times 3 modes including warmup)\n",warmup+samples);
    return 0;
} catch(const std::exception& e) { std::fprintf(stderr,"FAILED: %s\n",e.what()); return 1; }
'''
with Path(sys.argv[2]).open("x",encoding="utf-8") as output:
    output.write(h+body)
