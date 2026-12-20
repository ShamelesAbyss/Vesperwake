// SPDX-License-Identifier: Apache-2.0
// GATE 5 — Independent Graphical Client proving EIDOLITH + LUMEN reuse.
// Zero references to game-specific assets, classes, quests, saves, or game rules.
// Uses the EXACT same LUMEN SPIR-V shaders (lumen_quad_vert_spv.hpp / lumen_quad_frag_spv.hpp),
// transform math (eidolith_lumen_transform.hpp), procedural font (eidolith_lumen_font.hpp),
// and C ABI v2 runtime + RESONANCE audio (libeidolith_ffi.a) on headless Vulkan (Mesa Lavapipe).

#include <vulkan/vulkan.h>

#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include "eidolith_lumen_font.hpp"
#include "eidolith_lumen_transform.hpp"
#include "lumen_quad_frag_spv.hpp"
#include "lumen_quad_vert_spv.hpp"

extern "C" {
struct EidolithRuntime;
struct EidolithAudioStream;
struct EidolithRuntimeConfigV2 {
    uint32_t abi_version;
    uint32_t struct_size;
    uint64_t seed;
    uint32_t world_preset;
    uint32_t max_resident_chunks;
    uint32_t display_hz;
    uint32_t sim_tick_hz;
    uint32_t frame_arena_bytes;
    float sample_rate_hz;
};
struct EidolithRuntimeStepInputV2 {
    uint32_t abi_version;
    uint32_t struct_size;
    uint64_t timestamp_us;
    uint32_t display_hz;
    uint8_t thermal_severity;
    uint8_t audio_focus;
    uint8_t jump_pressed;
    uint8_t jump_held;
    uint8_t fold_transition;
    uint8_t reserved[3];
    float move_x;
    float move_y;
};
struct EidolithRuntimeStepOutputV2 {
    uint32_t abi_version;
    uint32_t struct_size;
    uint32_t sim_ticks_run;
    uint32_t cpu_duration_us;
    uint64_t aegis_overhead_ns;
    uint32_t resident_chunks;
    float quality_scale;
    float render_alpha;
    uint8_t over_budget;
    uint8_t reserved[3];
    int64_t player_anchor_x;
    int64_t player_anchor_y;
};

EidolithRuntime* eidolith_runtime_create_v2(const EidolithRuntimeConfigV2* config);
EidolithAudioStream* eidolith_runtime_take_audio_stream_v2(EidolithRuntime* handle);
int32_t eidolith_runtime_step_v2(EidolithRuntime* handle, const EidolithRuntimeStepInputV2* inp, EidolithRuntimeStepOutputV2* out);
int32_t eidolith_runtime_play_sound_v2(EidolithRuntime* handle, uint32_t sound_id, uint8_t priority, float gain, float dx, float dy);
int32_t eidolith_audio_stream_render_v2(EidolithAudioStream* stream, float* out_stereo, size_t frames);
void eidolith_audio_stream_destroy_v2(EidolithAudioStream* stream);
void eidolith_runtime_destroy_v2(EidolithRuntime* handle);
}

namespace {

constexpr uint32_t kWidth = 320;
constexpr uint32_t kHeight = 240;

struct QuadInstance {
    float x0, y0, x1, y1;
    float u0, v0, u1, v1;
    float tr, tg, tb, ta;
    float br, bg, bb, ba;
    uint32_t flags;
};

struct PushConstants {
    float view_w, view_h, pad0, pad1;
    float m00, m01, m10, m11;
};

void pushRect(std::vector<QuadInstance>& q, float x0, float y0, float x1, float y1,
              float r, float g, float b, float a) {
    q.push_back(QuadInstance{x0, y0, x1, y1, 0, 0, 0, 0, r, g, b, a, r, g, b, a, 0u});
}

void pushText(std::vector<QuadInstance>& q, const char* str, float x, float y, float scale) {
    float cx = x;
    const float gw = static_cast<float>(eidolith::lumen::font::kGlyphW * eidolith::lumen::font::kScale) * scale;
    const float gh = static_cast<float>(eidolith::lumen::font::kGlyphH * eidolith::lumen::font::kScale) * scale;
    for (const char* p = str; *p; ++p) {
        const auto uv = eidolith::lumen::font::uvForCodepoint(static_cast<uint8_t>(*p));
        q.push_back(QuadInstance{cx, y, cx + gw, y + gh, uv.u0, uv.v0, uv.u1, uv.v1,
                                 0.96f, 0.94f, 1.0f, 1.0f, 0.96f, 0.94f, 1.0f, 1.0f, 3u});
        cx += gw + 2.0f * scale;
    }
}

uint32_t findMemType(VkPhysicalDevice pd, uint32_t bits, VkMemoryPropertyFlags req) {
    VkPhysicalDeviceMemoryProperties mp{};
    vkGetPhysicalDeviceMemoryProperties(pd, &mp);
    for (uint32_t i = 0; i < mp.memoryTypeCount; ++i) {
        if ((bits & (1u << i)) && ((mp.memoryTypes[i].propertyFlags & req) == req)) return i;
    }
    std::fprintf(stderr, "No suitable Vulkan memory type\n");
    std::exit(2);
}

void writePpm(const char* path, const uint8_t* rgba) {
    FILE* f = std::fopen(path, "wb");
    if (!f) { std::perror("fopen"); std::exit(3); }
    std::fprintf(f, "P6\n%u %u\n255\n", kWidth, kHeight);
    for (uint32_t i = 0; i < kWidth * kHeight; ++i) {
        std::fwrite(rgba + i * 4, 1, 3, f);
    }
    std::fclose(f);
}

void checkVk(VkResult r, const char* what) {
    if (r != VK_SUCCESS) {
        std::fprintf(stderr, "Vulkan failure in %s: %d\n", what, static_cast<int>(r));
        std::exit(1);
    }
}

void transition(VkCommandBuffer cmd, VkImage img, VkImageLayout oldL, VkImageLayout newL,
                VkAccessFlags srcA, VkAccessFlags dstA,
                VkPipelineStageFlags srcS, VkPipelineStageFlags dstS) {
    VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.oldLayout = oldL; b.newLayout = newL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = img;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    b.srcAccessMask = srcA; b.dstAccessMask = dstA;
    vkCmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

struct Tex {
    VkImage img{VK_NULL_HANDLE};
    VkDeviceMemory mem{VK_NULL_HANDLE};
    VkImageView view{VK_NULL_HANDLE};
    VkSampler sampler{VK_NULL_HANDLE};
};

Tex uploadTex(VkDevice dev, VkPhysicalDevice pd, VkCommandPool pool, VkQueue queue,
              uint32_t w, uint32_t h, const uint8_t* rgba, VkFilter filter) {
    Tex t{};
    const VkDeviceSize sz = static_cast<VkDeviceSize>(w) * h * 4;
    VkBuffer sb{}; VkDeviceMemory sm{};
    VkBufferCreateInfo bci{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bci.size = sz; bci.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
    checkVk(vkCreateBuffer(dev, &bci, nullptr, &sb), "staging buf");
    VkMemoryRequirements mr{}; vkGetBufferMemoryRequirements(dev, sb, &mr);
    VkMemoryAllocateInfo mai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, mr.size,
                             findMemType(pd, mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)};
    checkVk(vkAllocateMemory(dev, &mai, nullptr, &sm), "staging mem");
    checkVk(vkBindBufferMemory(dev, sb, sm, 0), "staging bind");
    void* ptr = nullptr;
    checkVk(vkMapMemory(dev, sm, 0, sz, 0, &ptr), "staging map");
    std::memcpy(ptr, rgba, sz);
    vkUnmapMemory(dev, sm);

    VkImageCreateInfo ici{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ici.imageType = VK_IMAGE_TYPE_2D; ici.format = VK_FORMAT_R8G8B8A8_UNORM;
    ici.extent = {w, h, 1}; ici.mipLevels = 1; ici.arrayLayers = 1;
    ici.samples = VK_SAMPLE_COUNT_1_BIT; ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    ici.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    checkVk(vkCreateImage(dev, &ici, nullptr, &t.img), "tex img");
    vkGetImageMemoryRequirements(dev, t.img, &mr);
    VkMemoryAllocateInfo imai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, mr.size,
                              findMemType(pd, mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT)};
    checkVk(vkAllocateMemory(dev, &imai, nullptr, &t.mem), "tex mem");
    checkVk(vkBindImageMemory(dev, t.img, t.mem, 0), "tex bind");

    VkCommandBuffer cmd{};
    VkCommandBufferAllocateInfo cbai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, nullptr, pool, VK_COMMAND_BUFFER_LEVEL_PRIMARY, 1};
    checkVk(vkAllocateCommandBuffers(dev, &cbai, &cmd), "tex cmd");
    VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO, nullptr, VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT, nullptr};
    checkVk(vkBeginCommandBuffer(cmd, &bi), "tex begin");
    transition(cmd, t.img, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 0, VK_ACCESS_TRANSFER_WRITE_BIT,
               VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
    VkBufferImageCopy r{}; r.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1}; r.imageExtent = {w, h, 1};
    vkCmdCopyBufferToImage(cmd, sb, t.img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &r);
    transition(cmd, t.img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
               VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
               VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
    checkVk(vkEndCommandBuffer(cmd), "tex end");
    VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO}; si.commandBufferCount = 1; si.pCommandBuffers = &cmd;
    checkVk(vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE), "tex submit");
    checkVk(vkQueueWaitIdle(queue), "tex wait");
    vkFreeCommandBuffers(dev, pool, 1, &cmd);
    vkDestroyBuffer(dev, sb, nullptr);
    vkFreeMemory(dev, sm, nullptr);

    VkImageViewCreateInfo vci{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    vci.image = t.img; vci.viewType = VK_IMAGE_VIEW_TYPE_2D; vci.format = VK_FORMAT_R8G8B8A8_UNORM;
    vci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    checkVk(vkCreateImageView(dev, &vci, nullptr, &t.view), "tex view");
    VkSamplerCreateInfo sci{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    sci.magFilter = filter; sci.minFilter = filter; sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    sci.addressModeU = sci.addressModeV = sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    checkVk(vkCreateSampler(dev, &sci, nullptr, &t.sampler), "tex sampler");
    return t;
}

} // namespace

int main(int argc, char** argv) {
    const std::string out_dir = (argc > 1) ? argv[1] : ".";

    // 1. Create generic EIDOLITH runtime & RESONANCE audio stream (zero game rules!).
    EidolithRuntimeConfigV2 cfg{2, sizeof(EidolithRuntimeConfigV2), 1337, 2, 16, 120, 60, 32768, 48000.0f};
    EidolithRuntime* rt = eidolith_runtime_create_v2(&cfg);
    if (!rt) { std::fprintf(stderr, "Failed to create EidolithRuntime\n"); return 1; }
    EidolithAudioStream* audio = eidolith_runtime_take_audio_stream_v2(rt);
    eidolith_runtime_play_sound_v2(rt, 5 /*Placement*/, 6, 0.85f, 0.0f, 0.0f);
    std::vector<float> pcm(512 * 2, 0.0f);
    eidolith_audio_stream_render_v2(audio, pcm.data(), 512);
    float audio_peak = 0.0f;
    for (float s : pcm) {
        if (!std::isfinite(s) || std::fabs(s) > 1.0f) { std::fprintf(stderr, "Invalid PCM sample\n"); return 1; }
        audio_peak = std::fmax(audio_peak, std::fabs(s));
    }

    // 2. Initialize headless Vulkan device (Mesa Lavapipe or first graphics device).
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "EidolithClientDemo";
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo ici{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    ici.pApplicationInfo = &app;
    VkInstance inst{};
    checkVk(vkCreateInstance(&ici, nullptr, &inst), "vkCreateInstance");

    uint32_t pd_count = 0;
    vkEnumeratePhysicalDevices(inst, &pd_count, nullptr);
    if (pd_count == 0) { std::fprintf(stderr, "NO_VULKAN_DEVICE\n"); return 4; }
    std::vector<VkPhysicalDevice> pds(pd_count);
    vkEnumeratePhysicalDevices(inst, &pd_count, pds.data());
    VkPhysicalDevice pd = pds[0];
    VkPhysicalDeviceProperties props{};
    vkGetPhysicalDeviceProperties(pd, &props);

    uint32_t qf_count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(pd, &qf_count, nullptr);
    std::vector<VkQueueFamilyProperties> qfs(qf_count);
    vkGetPhysicalDeviceQueueFamilyProperties(pd, &qf_count, qfs.data());
    uint32_t qf = 0;
    for (uint32_t i = 0; i < qf_count; ++i) {
        if (qfs[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) { qf = i; break; }
    }
    const float prio = 1.0f;
    VkDeviceQueueCreateInfo qci{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO, nullptr, 0, qf, 1, &prio};
    VkDeviceCreateInfo dci{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, nullptr, 0, 1, &qci};
    VkDevice dev{};
    checkVk(vkCreateDevice(pd, &dci, nullptr, &dev), "vkCreateDevice");
    VkQueue queue{};
    vkGetDeviceQueue(dev, qf, 0, &queue);
    VkCommandPool pool{};
    VkCommandPoolCreateInfo pci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, nullptr, VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT, qf};
    checkVk(vkCreateCommandPool(dev, &pci, nullptr, &pool), "vkCreateCommandPool");

    // 3. Create offscreen render target + readback buffer.
    VkImage target{}; VkDeviceMemory target_mem{};
    VkImageCreateInfo tici{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    tici.imageType = VK_IMAGE_TYPE_2D; tici.format = VK_FORMAT_R8G8B8A8_UNORM;
    tici.extent = {kWidth, kHeight, 1}; tici.mipLevels = 1; tici.arrayLayers = 1;
    tici.samples = VK_SAMPLE_COUNT_1_BIT; tici.tiling = VK_IMAGE_TILING_OPTIMAL;
    tici.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    checkVk(vkCreateImage(dev, &tici, nullptr, &target), "target img");
    VkMemoryRequirements mr{}; vkGetImageMemoryRequirements(dev, target, &mr);
    VkMemoryAllocateInfo mai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, mr.size,
                             findMemType(pd, mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT)};
    checkVk(vkAllocateMemory(dev, &mai, nullptr, &target_mem), "target mem");
    checkVk(vkBindImageMemory(dev, target, target_mem, 0), "target bind");
    VkImageView target_view{};
    VkImageViewCreateInfo tvci{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    tvci.image = target; tvci.viewType = VK_IMAGE_VIEW_TYPE_2D; tvci.format = VK_FORMAT_R8G8B8A8_UNORM;
    tvci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    checkVk(vkCreateImageView(dev, &tvci, nullptr, &target_view), "target view");

    VkBuffer rb{}; VkDeviceMemory rb_mem{};
    VkBufferCreateInfo rbci{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    rbci.size = kWidth * kHeight * 4; rbci.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    checkVk(vkCreateBuffer(dev, &rbci, nullptr, &rb), "readback buf");
    vkGetBufferMemoryRequirements(dev, rb, &mr);
    VkMemoryAllocateInfo rmai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, mr.size,
                              findMemType(pd, mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)};
    checkVk(vkAllocateMemory(dev, &rmai, nullptr, &rb_mem), "readback mem");
    checkVk(vkBindBufferMemory(dev, rb, rb_mem, 0), "readback bind");

    // 4. Create exact same 3-binding descriptor set & LUMEN SPIR-V graphics pipeline!
    const uint8_t white[4] = {255, 255, 255, 255};
    const auto font_rgba = eidolith::lumen::font::rasterizeAtlasRgba();
    Tex tex0 = uploadTex(dev, pd, pool, queue, 1, 1, white, VK_FILTER_NEAREST);
    Tex tex1 = uploadTex(dev, pd, pool, queue, 1, 1, white, VK_FILTER_NEAREST);
    Tex tex2 = uploadTex(dev, pd, pool, queue, eidolith::lumen::font::kAtlasSize, eidolith::lumen::font::kAtlasSize, font_rgba.data(), VK_FILTER_NEAREST);

    VkDescriptorSetLayoutBinding bindings[4]{};
    for (uint32_t i = 0; i < 4; ++i) {
        bindings[i] = {i, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr};
    }
    VkDescriptorSetLayoutCreateInfo dslci{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, nullptr, 0, 4, bindings};
    VkDescriptorSetLayout dsl{}; checkVk(vkCreateDescriptorSetLayout(dev, &dslci, nullptr, &dsl), "dsl");
    VkDescriptorPoolSize dps{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 4};
    VkDescriptorPoolCreateInfo dpci{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, nullptr, 0, 1, 1, &dps};
    VkDescriptorPool dp{}; checkVk(vkCreateDescriptorPool(dev, &dpci, nullptr, &dp), "dp");
    VkDescriptorSetAllocateInfo dsai{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, nullptr, dp, 1, &dsl};
    VkDescriptorSet ds{}; checkVk(vkAllocateDescriptorSets(dev, &dsai, &ds), "ds");
    VkDescriptorImageInfo dii[4] = {
        {tex0.sampler, tex0.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL},
        {tex1.sampler, tex1.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL},
        {tex2.sampler, tex2.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL},
        // Demo has no scene sprites. Keep the statically referenced descriptor valid.
        {tex0.sampler, tex0.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL},
    };
    VkWriteDescriptorSet wds[4]{};
    for (uint32_t i = 0; i < 4; ++i) {
        wds[i] = {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, nullptr, ds, i, 0, 1, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, &dii[i]};
    }
    vkUpdateDescriptorSets(dev, 4, wds, 0, nullptr);

    VkPushConstantRange pcr{VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(PushConstants)};
    VkPipelineLayoutCreateInfo plci{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, nullptr, 0, 1, &dsl, 1, &pcr};
    VkPipelineLayout pl{}; checkVk(vkCreatePipelineLayout(dev, &plci, nullptr, &pl), "pl");

    VkAttachmentDescription att{};
    att.format = VK_FORMAT_R8G8B8A8_UNORM; att.samples = VK_SAMPLE_COUNT_1_BIT;
    att.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR; att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED; att.finalLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    VkAttachmentReference ar{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription sp{}; sp.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS; sp.colorAttachmentCount = 1; sp.pColorAttachments = &ar;
    VkRenderPassCreateInfo rpci{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO, nullptr, 0, 1, &att, 1, &sp};
    VkRenderPass rp{}; checkVk(vkCreateRenderPass(dev, &rpci, nullptr, &rp), "rp");

    VkFramebufferCreateInfo fbci{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO, nullptr, 0, rp, 1, &target_view, kWidth, kHeight, 1};
    VkFramebuffer fb{}; checkVk(vkCreateFramebuffer(dev, &fbci, nullptr, &fb), "fb");

    VkShaderModule vm{}, fm{};
    VkShaderModuleCreateInfo vsm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, nullptr, 0,
                                 eidolith::lumen::kLumenQuadVertSpvSizeBytes, eidolith::lumen::kLumenQuadVertSpv};
    VkShaderModuleCreateInfo fsm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, nullptr, 0,
                                 eidolith::lumen::kLumenQuadFragSpvSizeBytes, eidolith::lumen::kLumenQuadFragSpv};
    checkVk(vkCreateShaderModule(dev, &vsm, nullptr, &vm), "vert");
    checkVk(vkCreateShaderModule(dev, &fsm, nullptr, &fm), "frag");

    VkPipelineShaderStageCreateInfo stages[2] = {
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, nullptr, 0, VK_SHADER_STAGE_VERTEX_BIT, vm, "main"},
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, nullptr, 0, VK_SHADER_STAGE_FRAGMENT_BIT, fm, "main"},
    };
    VkVertexInputBindingDescription vbd{0, sizeof(QuadInstance), VK_VERTEX_INPUT_RATE_INSTANCE};
    VkVertexInputAttributeDescription vad[5] = {
        {0, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, x0)},
        {1, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, u0)},
        {2, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, tr)},
        {3, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, br)},
        {4, 0, VK_FORMAT_R32_UINT, offsetof(QuadInstance, flags)},
    };
    VkPipelineVertexInputStateCreateInfo vi{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO, nullptr, 0, 1, &vbd, 5, vad};
    VkPipelineInputAssemblyStateCreateInfo ia{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO, nullptr, 0, VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST};
    VkViewport vp{0, 0, static_cast<float>(kWidth), static_cast<float>(kHeight), 0, 1};
    VkRect2D sc{{0, 0}, {kWidth, kHeight}};
    VkPipelineViewportStateCreateInfo vps{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO, nullptr, 0, 1, &vp, 1, &sc};
    VkPipelineRasterizationStateCreateInfo rs{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
    rs.polygonMode = VK_POLYGON_MODE_FILL; rs.cullMode = VK_CULL_MODE_NONE; rs.lineWidth = 1.0f;
    VkPipelineMultisampleStateCreateInfo ms{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
    ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
    VkPipelineColorBlendAttachmentState cba{};
    cba.blendEnable = VK_TRUE;
    cba.srcColorBlendFactor = VK_BLEND_FACTOR_SRC_ALPHA; cba.dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    cba.colorBlendOp = VK_BLEND_OP_ADD;
    cba.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE; cba.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    cba.alphaBlendOp = VK_BLEND_OP_ADD;
    cba.colorWriteMask = 0xFu;
    VkPipelineColorBlendStateCreateInfo cb{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
    cb.attachmentCount = 1; cb.pAttachments = &cba;
    VkGraphicsPipelineCreateInfo gpci{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
    gpci.stageCount = 2; gpci.pStages = stages; gpci.pVertexInputState = &vi; gpci.pInputAssemblyState = &ia;
    gpci.pViewportState = &vps; gpci.pRasterizationState = &rs; gpci.pMultisampleState = &ms;
    gpci.pColorBlendState = &cb; gpci.layout = pl; gpci.renderPass = rp;
    VkPipeline pipe{};
    checkVk(vkCreateGraphicsPipelines(dev, VK_NULL_HANDLE, 1, &gpci, nullptr, &pipe), "pipeline");

    // Host-visible instance buffer.
    VkBuffer ib{}; VkDeviceMemory ib_mem{};
    VkBufferCreateInfo ibci{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    ibci.size = 512 * sizeof(QuadInstance); ibci.usage = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;
    checkVk(vkCreateBuffer(dev, &ibci, nullptr, &ib), "ib");
    vkGetBufferMemoryRequirements(dev, ib, &mr);
    VkMemoryAllocateInfo imai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, mr.size,
                              findMemType(pd, mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)};
    checkVk(vkAllocateMemory(dev, &imai, nullptr, &ib_mem), "ib mem");
    checkVk(vkBindBufferMemory(dev, ib, ib_mem, 0), "ib bind");
    void* ib_ptr = nullptr;
    checkVk(vkMapMemory(dev, ib_mem, 0, ibci.size, 0, &ib_ptr), "ib map");

    auto renderOnce = [&](const std::vector<QuadInstance>& quads, std::vector<uint8_t>& out_rgba) {
        std::memcpy(ib_ptr, quads.data(), quads.size() * sizeof(QuadInstance));
        VkCommandBuffer cmd{};
        VkCommandBufferAllocateInfo cbai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, nullptr, pool, VK_COMMAND_BUFFER_LEVEL_PRIMARY, 1};
        checkVk(vkAllocateCommandBuffers(dev, &cbai, &cmd), "cmd");
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO, nullptr, VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT, nullptr};
        checkVk(vkBeginCommandBuffer(cmd, &bi), "begin");
        VkClearValue cv{}; cv.color = {{0.07f, 0.08f, 0.14f, 1.0f}};
        VkRenderPassBeginInfo rpbi{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO, nullptr, rp, fb, {{0, 0}, {kWidth, kHeight}}, 1, &cv};
        vkCmdBeginRenderPass(cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pl, 0, 1, &ds, 0, nullptr);
        const auto pm = eidolith::lumen::preRotationFor(eidolith::lumen::SurfaceTransform::Identity);
        PushConstants pc{static_cast<float>(kWidth), static_cast<float>(kHeight), 0, 0, pm.m00, pm.m01, pm.m10, pm.m11};
        vkCmdPushConstants(cmd, pl, VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(pc), &pc);
        VkDeviceSize off = 0;
        vkCmdBindVertexBuffers(cmd, 0, 1, &ib, &off);
        vkCmdDraw(cmd, 6, static_cast<uint32_t>(quads.size()), 0, 0);
        vkCmdEndRenderPass(cmd);
        VkBufferImageCopy bic{}; bic.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1}; bic.imageExtent = {kWidth, kHeight, 1};
        vkCmdCopyImageToBuffer(cmd, target, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, rb, 1, &bic);
        checkVk(vkEndCommandBuffer(cmd), "end");
        VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO}; si.commandBufferCount = 1; si.pCommandBuffers = &cmd;
        checkVk(vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE), "submit");
        checkVk(vkQueueWaitIdle(queue), "wait");
        vkFreeCommandBuffers(dev, pool, 1, &cmd);
        void* p = nullptr;
        checkVk(vkMapMemory(dev, rb_mem, 0, kWidth * kHeight * 4, 0, &p), "rb map");
        out_rgba.resize(kWidth * kHeight * 4);
        std::memcpy(out_rgba.data(), p, out_rgba.size());
        vkUnmapMemory(dev, rb_mem);
    };

    auto buildScene = [&](int64_t anchor_x, const char* label) {
        std::vector<QuadInstance> q;
        // Reference grid
        for (uint32_t gx = 0; gx < kWidth; gx += 32) pushRect(q, gx, 0, gx + 1, kHeight, 0.2f, 0.25f, 0.35f, 1.0f);
        for (uint32_t gy = 0; gy < kHeight; gy += 32) pushRect(q, 0, gy, kWidth, gy + 1, 0.2f, 0.25f, 0.35f, 1.0f);
        // Moving sprite driven by KINETIC anchor
        const float sx = 40.0f + static_cast<float>((anchor_x * 6) % 200);
        pushRect(q, sx, 110, sx + 28, 138, 0.35f, 0.88f, 0.68f, 1.0f);
        // HUD panel & label via pure C++17 procedural font
        pushRect(q, 12, 12, 220, 40, 0.14f, 0.12f, 0.22f, 0.92f);
        pushText(q, label, 20, 19, 1.0f);
        return q;
    };

    // Frame 0 (before input)
    EidolithRuntimeStepInputV2 inp0{2, sizeof(EidolithRuntimeStepInputV2), 16667, 60, 0, 0, 0, 0, 0, {0, 0, 0}, 0.0f, 0.0f};
    EidolithRuntimeStepOutputV2 out0{};
    eidolith_runtime_step_v2(rt, &inp0, &out0);
    std::vector<uint8_t> img0, img1;
    char lbl0[64], lbl1[64];
    std::snprintf(lbl0, sizeof(lbl0), "DEMO X=%lld", static_cast<long long>(out0.player_anchor_x));
    renderOnce(buildScene(out0.player_anchor_x, lbl0), img0);
    writePpm((out_dir + "/frame_before.ppm").c_str(), img0.data());

    // Step 120 ticks with rightward input
    EidolithRuntimeStepOutputV2 out1{};
    for (int f = 1; f <= 120; ++f) {
        EidolithRuntimeStepInputV2 inp{2, sizeof(EidolithRuntimeStepInputV2), static_cast<uint64_t>((f + 1) * 16667),
                                       60, 0, 0, 0, 0, 0, {0, 0, 0}, 1.0f, 0.0f};
        eidolith_runtime_step_v2(rt, &inp, &out1);
    }
    std::snprintf(lbl1, sizeof(lbl1), "DEMO X=%lld", static_cast<long long>(out1.player_anchor_x));
    renderOnce(buildScene(out1.player_anchor_x, lbl1), img1);
    writePpm((out_dir + "/frame_after.ppm").c_str(), img1.data());

    // Programmatic pixel diffs (sprite band y=105..145, label band y=12..40)
    size_t sprite_diff = 0, label_diff = 0;
    for (uint32_t y = 0; y < kHeight; ++y) {
        for (uint32_t x = 0; x < kWidth; ++x) {
            const size_t i = (static_cast<size_t>(y) * kWidth + x) * 4;
            if (std::memcmp(&img0[i], &img1[i], 3) != 0) {
                if (y >= 105 && y <= 145) ++sprite_diff;
                if (y >= 12 && y <= 40) ++label_diff;
            }
        }
    }

    std::printf("GATE5_CLIENT_DEMO device=\"%s\" x0=%lld x1=%lld sprite_diff_px=%zu label_diff_px=%zu audio_peak=%.4f\n",
                props.deviceName,
                static_cast<long long>(out0.player_anchor_x),
                static_cast<long long>(out1.player_anchor_x),
                sprite_diff, label_diff, audio_peak);
    const bool ok = (out1.player_anchor_x != out0.player_anchor_x) &&
                    (sprite_diff > 500) && (label_diff > 10) && (audio_peak > 0.001f);

    eidolith_audio_stream_destroy_v2(audio);
    eidolith_runtime_destroy_v2(rt);
    vkDestroyDevice(dev, nullptr);
    vkDestroyInstance(inst, nullptr);
    return ok ? 0 : 5;
}
