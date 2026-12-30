// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_vk.hpp"

#include <android/log.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <thread>
#include <zlib.h>
#undef far // zconf.h defines a legacy pointer qualifier that shadows skyline depth.

// Keep compressed art in read-only storage. No AssetManager call on the
// animation path. The build dependency follows changes to the binary page.
asm(".pushsection .rodata.vesperwake,\"a\",%progbits\n"
    ".balign 16\n.hidden vesper_body_page\nvesper_body_page:\n"
    ".incbin \"" VESPER_FOUNDRY_PAGE "\"\n"
    ".hidden vesper_body_end\nvesper_body_end:\n.popsection\n");
extern "C" const uint8_t vesper_body_page[], vesper_body_end[];

#include "eidolith_arsenal.hpp"
#include "eidolith_velvetdeep.hpp"
#include "eidolith_bridle.hpp"
#include "eidolith_echohover.hpp"
#include "eidolith_chorusglass.hpp"
#include "eidolith_lumen_budget.hpp"
#include "eidolith_lumen_present.hpp"
#include "eidolith_display_intervals.hpp"
#include "eidolith_ruins.hpp"
#include "eidolith_wild.hpp"
#include "eidolith_owners.hpp"
#include "eidolith_grove.hpp"
#include "eidolith_vitrial.hpp"
#include "eidolith_vista_ledger.hpp"
#include "eidolith_hearth.hpp"
#include "eidolith_beds.hpp"
#include "eidolith_strata.hpp"
#include "eidolith_waterlight.hpp"
#include "eidolith_idle_transfer.hpp"
#include "eidolith_renderer_retirement.hpp"
#include "eidolith_lumen_transform.hpp"
#include "lumen_quad_frag_spv.hpp"
#include "lumen_quad_vert_spv.hpp"

#define LUMEN_LOG_TAG "EIDOLITH-LUMEN"

namespace eidolith::lumen {

namespace {

// Must match core PrismaAtlas.kt byte-for-byte.
constexpr int32_t kTilePx = 24;
constexpr int32_t kAtlasPadding = 2;
constexpr int32_t kAtlasStride = kTilePx + kAtlasPadding * 2; // 28
constexpr int32_t kAtlasCols = 16;
constexpr int32_t kTerrainCount = 240;
constexpr int32_t kMaxColsRows = 128;
constexpr int32_t kMaxTiles = kMaxColsRows * kMaxColsRows;
// JNI validOverlayPlane bounds each plane independently. Reuse the
// unreachable 12,288 background reservations for the two expanded skies.
constexpr uint32_t kMaxOverlayQuads = kTotalOverlayQuadBudget;
// Reserve independently so a change in HUD, weather or actor count cannot
// evict the last tree or an entire skyline. One tree per column at most,
// plus both falling-crown margins. Allocated once per in-flight buffer.
constexpr unsigned kMaxTrees = kMaxColsRows + 2u * 16u + 1u;
constexpr unsigned kMaxVisitors = 16u;
constexpr uint32_t kFixedInstances = 1u + kMaxTiles * 2u + kMaxOverlayQuads +
    kTotalOverlayQuadBudget + kMaxTrees * kTreeBudget + kMaxVisitors * kReedBudget +
    400u + 3u * kHearthBudget;
constexpr uint32_t instancesFor(unsigned vista) noexcept {
    return kFixedInstances+2u*std::min(vista,kVistaMaximum);
}
constexpr uint32_t kMaxInstances=instancesFor(kVistaMaximum);
static_assert(kVistaMaximum==8192 && kMaxInstances<100000 && kVistaBudget==800);
static_assert(kDeepAllowance <= kVistaBudget);
constexpr uint64_t kFrameWaitTimeoutNs = 100'000'000ULL;      // 100 ms
constexpr uint64_t kTeardownWaitTimeoutNs = 250'000'000ULL;   // 250 ms
constexpr uint32_t kDetachAckTimeoutMs = 20u;

// No swapchain, queue work, allocations, descriptors, textures, session or
// surface references cross this boundary. Transfer only on a retiring worker.
struct IdleCore {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    uint32_t family{}, timestamp_bits{};
    bool caps{}, maintenance{}, fences{}, display_times{};
};

#ifdef VESPER_RIVER_IDLE_TRANSFER
constexpr bool transfer_enabled = true;
#else
constexpr bool transfer_enabled = false;
#endif

auto& idleCoreSlot() noexcept {
    // The synchronizer must outlive detached shutdown workers at process exit.
    // It never owns a Vulkan handle, even while a producer is asleep.
    static auto* const slot = new IdleTransfer<IdleCore>();
    return *slot;
}

// Process counters contain no world state. An incoming field can report the
// outcome of earlier workers even after their individual backends disappear.
std::atomic<uint32_t> devices_opened{0}, devices_destroyed{0}, devices_held{0}, late_reaps{0};

struct QuadInstance {
    float x0, y0, x1, y1; // location 0: vec4 rect_px
    float u0, v0, u1, v1; // location 1: vec4 uv_rect
    float tr, tg, tb, ta; // location 2: vec4 color_top
    float br, bg, bb, ba; // location 3: vec4 color_bot
    uint32_t flags;       // location 4: uint (bit 0 = sample atlas)
};
static_assert(sizeof(QuadInstance) == 68, "QuadInstance must be 68 bytes");

struct PushConstants {
    float view_w, view_h, pad0, pad1; // vec4 view_size_pad
    float m00, m01, m10, m11;         // vec4 pre_rot
};
static_assert(sizeof(PushConstants) == 32, "PushConstants must be 32 bytes");

void transitionImage(
    VkCommandBuffer cmd,
    VkImage image,
    VkImageLayout old_layout,
    VkImageLayout new_layout,
    VkAccessFlags src_access,
    VkAccessFlags dst_access,
    VkPipelineStageFlags src_stage,
    VkPipelineStageFlags dst_stage) noexcept {
    VkImageMemoryBarrier barrier{};
    barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    barrier.oldLayout = old_layout;
    barrier.newLayout = new_layout;
    barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = image;
    barrier.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    barrier.subresourceRange.baseMipLevel = 0;
    barrier.subresourceRange.levelCount = 1;
    barrier.subresourceRange.baseArrayLayer = 0;
    barrier.subresourceRange.layerCount = 1;
    barrier.srcAccessMask = src_access;
    barrier.dstAccessMask = dst_access;
    vkCmdPipelineBarrier(cmd, src_stage, dst_stage, 0, 0, nullptr, 0, nullptr, 1, &barrier);
}

bool hasInstanceExt(const char* name) noexcept {
    uint32_t count = 0;
    if (vkEnumerateInstanceExtensionProperties(nullptr, &count, nullptr) != VK_SUCCESS || count == 0) {
        return false;
    }
    std::vector<VkExtensionProperties> exts(count);
    vkEnumerateInstanceExtensionProperties(nullptr, &count, exts.data());
    for (const auto& e : exts) {
        if (std::strcmp(e.extensionName, name) == 0) return true;
    }
    return false;
}

bool hasDeviceExt(VkPhysicalDevice pd, const char* name) noexcept {
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(pd, nullptr, &count, nullptr) != VK_SUCCESS || count == 0) {
        return false;
    }
    std::vector<VkExtensionProperties> exts(count);
    vkEnumerateDeviceExtensionProperties(pd, nullptr, &count, exts.data());
    for (const auto& e : exts) {
        if (std::strcmp(e.extensionName, name) == 0) return true;
    }
    return false;
}

SurfaceTransform toSurfaceTransform(VkSurfaceTransformFlagBitsKHR bit) noexcept {
    return static_cast<SurfaceTransform>(static_cast<uint32_t>(bit));
}

} // namespace

struct DirectVulkanRenderer::WorkerState : std::enable_shared_from_this<DirectVulkanRenderer::WorkerState> {
    RIVER_ACCOUNT("renderer")
    struct FrameSlot {
        VkCommandBuffer cmd{VK_NULL_HANDLE};
        VkFence in_flight{VK_NULL_HANDLE};
        bool submit_in_flight{false};
        bool submit_failed_after_reset{false};
        int32_t acquire_sem_index{-1};
        VkBuffer instance_buf{VK_NULL_HANDLE};
        VkDeviceMemory instance_mem{VK_NULL_HANDLE};
        void* instance_mapped{nullptr};
        uint64_t instance_bytes{};
        unsigned vista_capacity{};
        bool has_submitted{false};
        bool gpu_ts_written{false};
        BufferLease active_lease{};
    };

    struct AcquireSemEntry {
        VkSemaphore sem{VK_NULL_HANDLE};
        bool in_flight_wait{false};
        bool quarantined{false};
    };

    struct SwapchainImageState {
        VkImage image{VK_NULL_HANDLE};
        VkImageView view{VK_NULL_HANDLE};
        VkFramebuffer framebuffer{VK_NULL_HANDLE};
        VkSemaphore render_finished{VK_NULL_HANDLE};
        VkFence present_fence{VK_NULL_HANDLE};
        bool present_fence_submitted{false};
        VkFence last_submit_fence{VK_NULL_HANDLE};
        SwapchainImageLifecycle lifecycle{};
    };

    struct QuarantinedGeneration {
        VkSwapchainKHR swapchain{VK_NULL_HANDLE};
        VkSurfaceKHR surface{VK_NULL_HANDLE};
        ANativeWindow* window{nullptr};
        std::vector<VkImageView> views;
        std::vector<VkFramebuffer> framebuffers;
        std::vector<VkSemaphore> semaphores;
        std::vector<VkFence> fences;
        std::vector<VkFence> retirement_fences;
        bool has_unprovable_present{false};
    };

    struct AtlasData {
        int32_t width{0};
        int32_t height{0};
        std::vector<uint8_t> rgba;
        bool valid() const noexcept {
            return width > 0 && height > 0 &&
                   rgba.size() == static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
        }
    };

    struct PendingFrame {
        bool valid{false};
        uint64_t epoch{0};
        int32_t cols{0};
        int32_t rows{0};
        float origin_x{0.0f};
        float origin_y{0.0f};
        float tile_pitch_px{1.0f};
        int32_t view_w{1};
        int32_t view_h{1};
        int32_t sky_top_argb{0};
        int32_t sky_horizon_argb{0};
        float daylight{1.0f};
        uint64_t enqueue_ns{0};
        std::vector<int16_t> terrain_ids;
        std::vector<uint8_t> light_levels;
        std::vector<QuadInstance> bg_quads;
        std::vector<QuadInstance> fg_quads;
    };

    mutable std::mutex mu;
    std::condition_variable cv;
    std::condition_variable cv_done;
    static RendererRetirement& retirements() noexcept {
        // Process lifetime, like the parked worker. Never owns a device.
        static auto* const registry = new RendererRetirement();
        return *registry;
    }
    RendererRetirement::Entry retirement;
    bool worker_started{false};
    bool shutdown_requested{false};

    uint64_t latest_epoch{1};
    PresentedCosts cached_costs{};
    VistaLedger last_ledger{},cached_ledger{};
    unsigned device_vista=kVistaBudget;
    uint64_t cached_backend_epoch{1};
    DisplayIntervals published_times{};
    uint64_t published_query_peak{};
    uint32_t published_time_errors{};
    bool timings_available{};

    bool has_pending_attach{false};
    ANativeWindow* pending_attach_window{nullptr};
    int32_t pending_attach_w{0};
    int32_t pending_attach_h{0};
    uint64_t pending_attach_epoch{0};

    bool has_pending_resize{false};
    int32_t pending_resize_w{0};
    int32_t pending_resize_h{0};
    uint64_t pending_resize_epoch{0};

    bool paused{false};
    bool has_pending_resume{false};
    uint64_t pending_resume_epoch{0};

    uint64_t detach_requested_seq{0};
    uint64_t detach_completed_seq{0};
    uint64_t detach_epoch{0};

    AtlasData pending_atlas{};
    bool has_pending_atlas{false};
    AtlasData pending_surveyor_atlas{};
    bool has_pending_surveyor_atlas{false};
    AtlasData pending_ui_atlas{};
    AtlasData pending_scene_atlas{};
    bool has_pending_ui_atlas{false};
    bool has_pending_scene_atlas{false};
    PendingFrame pending_frame{};
    int32_t cached_cols{0};
    int32_t cached_rows{0};
    bool cached_terrain_valid{false};
    bool cached_light_valid{false};
    std::vector<int16_t> cached_terrain_ids;
    std::vector<uint8_t> cached_light_levels;

    std::atomic<bool> proven_active{false};
    std::atomic<bool> swapchain_ready{false};
    std::atomic<uint64_t> frames_presented{0};
    std::atomic<uint64_t> proven_epoch{0};
    std::atomic<uint64_t> proven_generation{0};
    std::atomic<uint64_t> swapchain_recreations{0};
    std::atomic<int64_t> last_gpu_pass_us{-1};
    std::atomic<uint64_t> worker_coalesces{0};
    std::atomic<uint64_t> dropped_cosmetic_quads{0};
    std::atomic<uint64_t> dropped_critical_quads{0};
    std::string cached_backend_json{
        "{\"active_backend\":\"SURFACE_UNAVAILABLE\",\"render_path\":\"GPU_GRAPHICS_PIPELINE\","
        "\"device_name\":\"unavailable\",\"api_version\":\"0.0.0\","
        "\"swapchain_ready\":false,\"proven_direct_vulkan\":false,\"pipeline_ready\":false,"
        "\"atlas_gpu_resident\":false,\"pre_transform\":\"IDENTITY\","
        "\"swapchain_width\":0,\"swapchain_height\":0,\"frames_presented\":0,"
        "\"actual_presents_accepted\":0,\"frames_presented_this_gen\":0,\"quad_count\":0,"
        "\"display_timing_fps\":\"unmeasured\",\"swapchain_recreations\":0,"
        "\"surface_generation\":0,\"proven_generation\":0,\"request_epoch\":1,"
        "\"retirement_uncertain\":false,\"quarantine_overflow\":false,"
        "\"active_quarantined_generations\":0,\"present_fence_ext\":false,"
        "\"atlas_loaded\":false,\"quarantined_semaphores\":0,\"quarantined_retirements\":0,"
        "\"fallback_reason\":\"surface_not_attached\"}"};

    // Worker-thread-only state.
    StagingRing staging_ring{kStagingSlotCount};
    GenerationTracker lifecycle{};
    struct GpuTexture {
        VkImage image{VK_NULL_HANDLE};
        VkDeviceMemory mem{VK_NULL_HANDLE};
        VkImageView view{VK_NULL_HANDLE};
        VkSampler sampler{VK_NULL_HANDLE};
        int32_t w{0};
        int32_t h{0};
        bool resident{false};
    };

    AtlasData atlas_cpu{};
    bool atlas_dirty{false};
    AtlasData surveyor_cpu{};
    bool surveyor_dirty{false};
    AtlasData ui_cpu{};
    AtlasData scene_cpu{};
    mutable foundry::Playback foundry_clock{};
    mutable WingLight<QuadInstance> wingLight;
#ifdef VESPER_RIVER_OWNERS
    mutable uint64_t foundry_seen=0;
#endif
    bool ui_dirty{false};
    bool scene_dirty{false};
    bool placeholders_bound{false};

    VkInstance instance{VK_NULL_HANDLE};
    VkPhysicalDevice phys_device{VK_NULL_HANDLE};
    VkDevice device{VK_NULL_HANDLE};
    VkQueue queue{VK_NULL_HANDLE};
    uint32_t queue_family{0};
    VkCommandPool cmd_pool{VK_NULL_HANDLE};
    bool has_surface_caps2{false};
    bool has_surface_maint1{false};
    bool use_present_fence{false};
    bool display_times{false};
    PFN_vkGetPastPresentationTimingGOOGLE past_times{};
    uint32_t timing_id{};
    DisplayIntervals display_history{};
    uint64_t timing_query_peak_us{};
    uint32_t timing_errors{};
    std::string status_scratch;
    // Never call the driver from an app thread or under the lifecycle lock.
    void collectTimes() noexcept {
        if (!past_times || (timing_id % 6u) != 0) return;
        VkPastPresentationTimingGOOGLE rows[16]{};
        uint32_t n=16;
        const auto start=std::chrono::steady_clock::now();
        const auto result=past_times(device,swapchain,&n,rows);
        timing_query_peak_us=std::max(timing_query_peak_us,static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now()-start).count()));
        if (result!=VK_SUCCESS && result!=VK_INCOMPLETE) {
            ++timing_errors;
            past_times=nullptr;
            return;
        }
        for (uint32_t i=0;i<n && i<16;++i)
            display_history.accept(rows[i].presentID,rows[i].actualPresentTime);
    }

    // Vulkan GPU timestamp query pool (async readback on completed slot fences).
    VkQueryPool gpu_ts_pool{VK_NULL_HANDLE};
    float timestamp_period_ns{0.0f};
    uint32_t timestamp_valid_bits{0};
    bool gpu_ts_supported{false};
    uint64_t last_queue_age_us{0};
    uint64_t selected_age_us{0};
    uint64_t refreshed_frames{0};
    uint64_t refreshed_ns{0};
    uint64_t last_fence_wait_us{0};
    uint64_t last_build_quads_us{0};
    uint64_t last_acquire_us{0};
    uint64_t last_record_us{0};
    uint64_t last_submit_us{0};
    uint64_t last_present_us{0};
    uint64_t gpu_ts_sample_count{0};
    double gpu_ts_mean_us{0.0};

    // Resident GPU atlas textures (binding 0 = terrain, 1 = surveyor, 2 = UI glyph atlas).
    VkImage atlas_image{VK_NULL_HANDLE};
    VkDeviceMemory atlas_mem{VK_NULL_HANDLE};
    VkImageView atlas_view{VK_NULL_HANDLE};
    VkSampler atlas_sampler{VK_NULL_HANDLE};
    int32_t atlas_gpu_w{0};
    int32_t atlas_gpu_h{0};
    bool atlas_gpu_resident{false};
    GpuTexture surveyor_tex{};
    GpuTexture ui_tex{};
    GpuTexture scene_tex{};

    // Graphics pipeline state (rebuilt only when swapchain format changes).
    VkDescriptorSetLayout desc_layout{VK_NULL_HANDLE};
    VkDescriptorPool desc_pool{VK_NULL_HANDLE};
    VkDescriptorSet desc_set{VK_NULL_HANDLE};
    VkPipelineLayout pipeline_layout{VK_NULL_HANDLE};
    VkRenderPass render_pass{VK_NULL_HANDLE};
    VkPipeline pipeline{VK_NULL_HANDLE};
    VkFormat pipeline_format{VK_FORMAT_UNDEFINED};

    VkSurfaceKHR surface{VK_NULL_HANDLE};
    ANativeWindow* window{nullptr};
    VkSwapchainKHR swapchain{VK_NULL_HANDLE};
    VkFormat swapchain_format{VK_FORMAT_R8G8B8A8_UNORM};
    VkExtent2D swapchain_extent{0, 0};
    VkSurfaceTransformFlagBitsKHR current_transform{VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR};
    std::vector<SwapchainImageState> swapchain_images;
    std::vector<AcquireSemEntry> acquire_semaphores;
    std::vector<QuarantinedGeneration> quarantined_generations;
    FrameSlot slots[kStagingSlotCount]{};
    std::size_t frame_cursor{0};

    uint64_t snapshot_rev{1};
    uint32_t last_quad_count{0};
    uint32_t last_bg_quads{0};
    uint32_t last_fg_quads{0};
    uint32_t api_version{0};
    std::string device_name{"unavailable"};
    std::string fallback_reason{"surface_not_attached"};

#if (defined(VESPER_RIVER_OWNERS) || defined(VESPER_NIGHTFALL)) && !defined(VESPER_RIVER_IDLE_TRANSFER)
    // Park a single bare thread between overlapping
    // activities. This process-lifetime mailbox never owns a Vulkan resource.
    static WaitingWorker<std::shared_ptr<WorkerState>>& parked() noexcept {
        static auto* const idle = new WaitingWorker<std::shared_ptr<WorkerState>>();
        return *idle;
    }
#endif

    void ensureWorkerStarted() noexcept {
        if (worker_started) return;
        worker_started = true;
        auto self = shared_from_this();
#if (defined(VESPER_RIVER_OWNERS) || defined(VESPER_NIGHTFALL)) && !defined(VESPER_RIVER_IDLE_TRANSFER)
        if (parked().submit(self)) return;
        std::thread([self = std::move(self)]() mutable {
#if defined(VESPER_RIVER_OWNERS)
            unsigned ordinal = 0;
#endif
            do {
#if defined(VESPER_RIVER_OWNERS)
                self->account.mark(ordinal ? "worker-reused" : "worker-start", ordinal);
                ++ordinal;
#endif
                IdleCore retiring{};
                self->workerLoop(retiring);
                const bool safe = !retiring.device && !self->instance && !self->device &&
                    !self->surface && !self->window && self->quarantined_generations.empty() &&
                    self->lifecycle.permitsFinalDestruction() &&
                    !self->lifecycle.retirementUncertain() && !self->lifecycle.quarantineOverflow();
                self.reset();
                if (!safe) return;
            } while (parked().wait(self, std::chrono::seconds(45)));
        }).detach();
#else
        std::thread([self = std::move(self)]() mutable {
            IdleCore retiring{};
            self->workerLoop(retiring);
            self.reset(); // release CPU frames and atlas copies before waiting
            if (retiring.device && !idleCoreSlot().offer(retiring, std::chrono::seconds(20))) {
                vkDestroyDevice(retiring.device, nullptr);
                vkDestroyInstance(retiring.instance, nullptr);
                devices_destroyed.fetch_add(1, std::memory_order_relaxed);
            }
        }).detach();
#endif
    }

    void publishStatus() noexcept {
        // UI rebind/pause/detach revoke and publication share one lock. An
        // already submitted frame from the previous request cannot win the race.
        std::unique_lock<std::mutex> lock(mu);
        const bool current = lifecycle.requestEpoch() == latest_epoch && !paused && !shutdown_requested;
        const bool proven = current && lifecycle.hasFreshVulkanProof();
        const bool ready = current && lifecycle.swapchainReady();
        // Status formatting used to hold the very lock that the UI needs
        // to enqueue a frame and to sample proof. Format on the worker,
        // recheck the epoch under the lock, then publish the whole snapshot.
        lock.unlock();
        char buf[2560];
        char gpu_us_buf[32];
        char gpu_mean_buf[32];
        const int64_t gpu_us = last_gpu_pass_us.load(std::memory_order_relaxed);
        if (gpu_ts_supported && gpu_us >= 0) {
            std::snprintf(gpu_us_buf, sizeof(gpu_us_buf), "%lld", static_cast<long long>(gpu_us));
            std::snprintf(gpu_mean_buf, sizeof(gpu_mean_buf), "%.2f", gpu_ts_mean_us);
        } else {
            std::snprintf(gpu_us_buf, sizeof(gpu_us_buf), "\"unmeasured\"");
            std::snprintf(gpu_mean_buf, sizeof(gpu_mean_buf), "\"unmeasured\"");
        }
        std::snprintf(
            buf, sizeof(buf),
            "{\"active_backend\":\"%s\",\"render_path\":\"GPU_GRAPHICS_PIPELINE\","
            "\"device_name\":\"%s\",\"api_version\":\"%u.%u.%u\","
            "\"swapchain_ready\":%s,\"proven_direct_vulkan\":%s,"
            "\"pipeline_ready\":%s,\"atlas_gpu_resident\":%s,"
            "\"pre_transform\":\"%s\","
            "\"swapchain_width\":%u,\"swapchain_height\":%u,"
            "\"frames_presented\":%llu,\"actual_presents_accepted\":%llu,"
            "\"frames_presented_this_gen\":%llu,\"quad_count\":%u,\"bg_quads\":%u,\"fg_quads\":%u,"
            "\"display_timing_fps\":\"unmeasured\",\"swapchain_recreations\":%llu,"
            "\"surface_generation\":%llu,\"proven_generation\":%llu,"
            "\"request_epoch\":%llu,"
            "\"retirement_uncertain\":%s,\"quarantine_overflow\":%s,"
            "\"active_quarantined_generations\":%llu,\"present_fence_ext\":%s,"
            "\"devices_opened\":%u,\"devices_destroyed\":%u,\"devices_held\":%u,\"late_reaps\":%u,"
            "\"gpu_timestamps_supported\":%s,\"gpu_pass_us\":%s,\"gpu_pass_mean_us\":%s,"
            "\"worker_queue_age_us\":%llu,\"worker_coalesces\":%llu,"
            "\"selected_age_us\":%llu,\"refreshed_frames\":%llu,\"refreshed_us\":%llu,"
            "\"fence_wait_us\":%llu,\"build_quads_us\":%llu,"
            "\"acquire_us\":%llu,\"record_us\":%llu,\"submit_us\":%llu,\"present_us\":%llu,"
            "\"dropped_cosmetic_quads\":%llu,\"dropped_critical_quads\":%llu,"
            "\"atlas_loaded\":%s,"
            "\"quarantined_semaphores\":%llu,\"quarantined_retirements\":%llu,"
            "\"fallback_reason\":\"%s\"}",
            proven ? "DIRECT_VULKAN" : "SURFACE_UNAVAILABLE",
            device_name.c_str(),
            VK_VERSION_MAJOR(api_version),
            VK_VERSION_MINOR(api_version),
            VK_VERSION_PATCH(api_version),
            ready ? "true" : "false",
            proven ? "true" : "false",
            (pipeline != VK_NULL_HANDLE) ? "true" : "false",
            atlas_gpu_resident ? "true" : "false",
            surfaceTransformName(toSurfaceTransform(current_transform)),
            swapchain_extent.width,
            swapchain_extent.height,
            static_cast<unsigned long long>(lifecycle.framesPresentedTotal()),
            static_cast<unsigned long long>(lifecycle.framesPresentedTotal()),
            static_cast<unsigned long long>(lifecycle.framesPresentedThisGen()),
            last_quad_count,
            last_bg_quads,
            last_fg_quads,
            static_cast<unsigned long long>(swapchain_recreations.load(std::memory_order_relaxed)),
            static_cast<unsigned long long>(lifecycle.surfaceGeneration()),
            static_cast<unsigned long long>(lifecycle.provenGeneration()),
            static_cast<unsigned long long>(lifecycle.requestEpoch()),
            lifecycle.retirementUncertain() ? "true" : "false",
            lifecycle.quarantineOverflow() ? "true" : "false",
            static_cast<unsigned long long>(lifecycle.activeQuarantinedGenerations()),
            use_present_fence ? "true" : "false",
            devices_opened.load(std::memory_order_relaxed), devices_destroyed.load(std::memory_order_relaxed),
            devices_held.load(std::memory_order_relaxed), late_reaps.load(std::memory_order_relaxed),
            gpu_ts_supported ? "true" : "false",
            gpu_us_buf,
            gpu_mean_buf,
            static_cast<unsigned long long>(last_queue_age_us),
            static_cast<unsigned long long>(worker_coalesces.load(std::memory_order_relaxed)),
            static_cast<unsigned long long>(selected_age_us),
            static_cast<unsigned long long>(refreshed_frames),
            static_cast<unsigned long long>(refreshed_ns / 1000ULL),
            static_cast<unsigned long long>(last_fence_wait_us),
            static_cast<unsigned long long>(last_build_quads_us),
            static_cast<unsigned long long>(last_acquire_us),
            static_cast<unsigned long long>(last_record_us),
            static_cast<unsigned long long>(last_submit_us),
            static_cast<unsigned long long>(last_present_us),
            static_cast<unsigned long long>(dropped_cosmetic_quads.load(std::memory_order_relaxed)),
            static_cast<unsigned long long>(dropped_critical_quads.load(std::memory_order_relaxed)),
            atlas_gpu_resident ? "true" : "false",
            static_cast<unsigned long long>(lifecycle.quarantinedSemaphores()),
            static_cast<unsigned long long>(lifecycle.quarantinedRetirements()),
            fallback_reason.c_str());
        status_scratch.assign(buf);
        lock.lock();
        if (current != (lifecycle.requestEpoch() == latest_epoch && !paused && !shutdown_requested)) return;
        proven_active.store(proven, std::memory_order_release);
        swapchain_ready.store(ready, std::memory_order_release);
        proven_epoch.store(proven ? lifecycle.requestEpoch() : 0, std::memory_order_release);
        proven_generation.store(proven ? lifecycle.provenGeneration() : 0, std::memory_order_release);
        frames_presented.store(lifecycle.framesPresentedTotal(), std::memory_order_relaxed);

        if (published_times.id!=display_history.id || published_times.invalid!=display_history.invalid ||
            cached_backend_epoch!=lifecycle.requestEpoch()) published_times=display_history;
        published_query_peak=timing_query_peak_us;
        published_time_errors=timing_errors;
        timings_available=past_times!=nullptr;
        cached_ledger=last_ledger;
        cached_costs = {gpu_ts_supported ? gpu_us : -1, last_queue_age_us, last_fence_wait_us,
                        last_build_quads_us, last_acquire_us, last_record_us, last_submit_us,
                        last_present_us};
        cached_backend_epoch = lifecycle.requestEpoch();
        cached_backend_json.swap(status_scratch);
    }

    uint32_t findMemoryType(uint32_t type_filter, VkMemoryPropertyFlags props) const noexcept {
        VkPhysicalDeviceMemoryProperties mem_props{};
        vkGetPhysicalDeviceMemoryProperties(phys_device, &mem_props);
        for (uint32_t i = 0; i < mem_props.memoryTypeCount; ++i) {
            if ((type_filter & (1u << i)) && ((mem_props.memoryTypes[i].propertyFlags & props) == props)) {
                return i;
            }
        }
        return UINT32_MAX;
    }

    int32_t pickFreeAcquireSemaphore() noexcept {
        for (size_t i = 0; i < acquire_semaphores.size(); ++i) {
            if (!acquire_semaphores[i].quarantined && !acquire_semaphores[i].in_flight_wait) {
                return static_cast<int32_t>(i);
            }
        }
        return -1;
    }

    void destroyQuarantinedEntry(QuarantinedGeneration& q) noexcept {
        if (device != VK_NULL_HANDLE) {
            for (VkFramebuffer fb : q.framebuffers) {
                if (fb != VK_NULL_HANDLE) vkDestroyFramebuffer(device, fb, nullptr);
            }
            for (VkImageView v : q.views) {
                if (v != VK_NULL_HANDLE) vkDestroyImageView(device, v, nullptr);
            }
            for (VkSemaphore sem : q.semaphores) {
                if (sem != VK_NULL_HANDLE) vkDestroySemaphore(device, sem, nullptr);
            }
            for (VkFence f : q.fences) {
                if (f != VK_NULL_HANDLE) vkDestroyFence(device, f, nullptr);
            }
            if (q.swapchain != VK_NULL_HANDLE) vkDestroySwapchainKHR(device, q.swapchain, nullptr);
        }
        if (q.surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
            vkDestroySurfaceKHR(instance, q.surface, nullptr);
        }
        if (q.window) {
            ANativeWindow_release(q.window);
        }
        q = QuarantinedGeneration{};
    }

    void reapQuarantinedGenerations() noexcept {
        if (device == VK_NULL_HANDLE || quarantined_generations.empty()) return;
        size_t i = 0;
        while (i < quarantined_generations.size()) {
            auto& q = quarantined_generations[i];
            if (q.has_unprovable_present || q.retirement_fences.empty()) {
                ++i;
                continue;
            }
            bool all_done = true;
            for (VkFence f : q.retirement_fences) {
                if (f != VK_NULL_HANDLE && vkGetFenceStatus(device, f) != VK_SUCCESS) {
                    all_done = false;
                    break;
                }
            }
            if (all_done) {
                destroyQuarantinedEntry(q);
                quarantined_generations.erase(quarantined_generations.begin() + static_cast<ptrdiff_t>(i));
                lifecycle.onQuarantinedGenerationReaped();
            } else {
                ++i;
            }
        }
    }

    void pollPresentationRetirements() noexcept {
        if (!use_present_fence || device == VK_NULL_HANDLE) return;
        for (auto& img : swapchain_images) {
            if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
                if (vkGetFenceStatus(device, img.present_fence) == VK_SUCCESS) {
                    img.present_fence_submitted = false;
                    img.lifecycle.onPresentFenceSignaled();
                }
            }
        }
    }

    void destroySwapchainObjects(
        VkSwapchainKHR sw,
        std::vector<SwapchainImageState>& imgs,
        std::vector<AcquireSemEntry>& acqs) noexcept {
        if (device == VK_NULL_HANDLE) return;
        for (auto& img : imgs) {
            if (img.framebuffer != VK_NULL_HANDLE) vkDestroyFramebuffer(device, img.framebuffer, nullptr);
            if (img.view != VK_NULL_HANDLE) vkDestroyImageView(device, img.view, nullptr);
            if (img.render_finished != VK_NULL_HANDLE) vkDestroySemaphore(device, img.render_finished, nullptr);
            if (img.present_fence != VK_NULL_HANDLE) vkDestroyFence(device, img.present_fence, nullptr);
            img = SwapchainImageState{};
        }
        imgs.clear();
        for (auto& a : acqs) {
            if (a.sem != VK_NULL_HANDLE) vkDestroySemaphore(device, a.sem, nullptr);
            a.sem = VK_NULL_HANDLE;
        }
        acqs.clear();
        if (sw != VK_NULL_HANDLE) vkDestroySwapchainKHR(device, sw, nullptr);
    }

    void destroyPipelineObjects() noexcept {
        if (device == VK_NULL_HANDLE) return;
        if (pipeline != VK_NULL_HANDLE) { vkDestroyPipeline(device, pipeline, nullptr); pipeline = VK_NULL_HANDLE; }
        if (render_pass != VK_NULL_HANDLE) { vkDestroyRenderPass(device, render_pass, nullptr); render_pass = VK_NULL_HANDLE; }
        pipeline_format = VK_FORMAT_UNDEFINED;
    }

    void destroyGpuTexture(GpuTexture& tex) noexcept {
        if (device == VK_NULL_HANDLE) return;
        if (tex.sampler != VK_NULL_HANDLE) { vkDestroySampler(device, tex.sampler, nullptr); tex.sampler = VK_NULL_HANDLE; }
        if (tex.view != VK_NULL_HANDLE) { vkDestroyImageView(device, tex.view, nullptr); tex.view = VK_NULL_HANDLE; }
        if (tex.image != VK_NULL_HANDLE) { vkDestroyImage(device, tex.image, nullptr); tex.image = VK_NULL_HANDLE; }
        if (tex.mem != VK_NULL_HANDLE) { vkFreeMemory(device, tex.mem, nullptr); tex.mem = VK_NULL_HANDLE; }
        tex.w = 0;
        tex.h = 0;
        tex.resident = false;
    }

    void destroyAtlasObjects() noexcept {
        if (device == VK_NULL_HANDLE) return;
        if (atlas_sampler != VK_NULL_HANDLE) { vkDestroySampler(device, atlas_sampler, nullptr); atlas_sampler = VK_NULL_HANDLE; }
        if (atlas_view != VK_NULL_HANDLE) { vkDestroyImageView(device, atlas_view, nullptr); atlas_view = VK_NULL_HANDLE; }
        if (atlas_image != VK_NULL_HANDLE) { vkDestroyImage(device, atlas_image, nullptr); atlas_image = VK_NULL_HANDLE; }
        if (atlas_mem != VK_NULL_HANDLE) { vkFreeMemory(device, atlas_mem, nullptr); atlas_mem = VK_NULL_HANDLE; }
        atlas_gpu_w = 0;
        atlas_gpu_h = 0;
        atlas_gpu_resident = false;
        destroyGpuTexture(surveyor_tex);
        destroyGpuTexture(ui_tex);
        destroyGpuTexture(scene_tex);
        placeholders_bound = false;
    }

    void destroyInstanceStorage(FrameSlot& slot) noexcept {
        if (device == VK_NULL_HANDLE) return;
        if (slot.instance_mapped && slot.instance_mem != VK_NULL_HANDLE) {
            vkUnmapMemory(device, slot.instance_mem);
            slot.instance_mapped = nullptr;
        }
        if (slot.instance_buf != VK_NULL_HANDLE) { vkDestroyBuffer(device, slot.instance_buf, nullptr); slot.instance_buf = VK_NULL_HANDLE; }
        if (slot.instance_mem != VK_NULL_HANDLE) { vkFreeMemory(device, slot.instance_mem, nullptr); slot.instance_mem = VK_NULL_HANDLE; }
        slot.instance_bytes=0;
        slot.vista_capacity=0;
    }
    void destroySlotResources(FrameSlot& slot) noexcept {
        if (device == VK_NULL_HANDLE) return;
        destroyInstanceStorage(slot);
        slot.gpu_ts_written=false;
        if (slot.in_flight != VK_NULL_HANDLE) { vkDestroyFence(device, slot.in_flight, nullptr); slot.in_flight = VK_NULL_HANDLE; }
        slot.submit_in_flight = false;
        slot.submit_failed_after_reset = false;
        slot.acquire_sem_index = -1;
    }

    void destroyDeviceObjects(IdleCore& retiring) noexcept {
        if (device != VK_NULL_HANDLE) {
            // Shutdown runs only on the retiring worker. Android may still be
            // replacing the outgoing layer at surfaceDestroyed. Give the whole
            // set one last bounded wait, then require individual fence proof.
            // Never wait on a reset submit fence or guess a presentation result.
            std::vector<VkFence> pending;
            for (const auto& q : quarantined_generations) {
                if (!q.has_unprovable_present) {
                    pending.insert(pending.end(), q.retirement_fences.begin(), q.retirement_fences.end());
                }
            }
            if (!pending.empty()) {
                (void)vkWaitForFences(device, static_cast<uint32_t>(pending.size()),
                                      pending.data(), VK_TRUE, 1'000'000'000ULL);
            }
            reapQuarantinedGenerations();
            bool any_submit_failed = false;
            for (const auto& slot : slots) {
                if (slot.submit_failed_after_reset) any_submit_failed = true;
            }
            if (!any_submit_failed && lifecycle.permitsFinalDestruction() &&
                quarantined_generations.empty() && vkDeviceWaitIdle(device) == VK_SUCCESS) {
                if (lifecycle.retirementUncertain()) late_reaps.fetch_add(1, std::memory_order_relaxed);
                destroyPipelineObjects();
                destroyAtlasObjects();
                if (pipeline_layout != VK_NULL_HANDLE) { vkDestroyPipelineLayout(device, pipeline_layout, nullptr); pipeline_layout = VK_NULL_HANDLE; }
                if (gpu_ts_pool != VK_NULL_HANDLE) { vkDestroyQueryPool(device, gpu_ts_pool, nullptr); gpu_ts_pool = VK_NULL_HANDLE; gpu_ts_supported = false; }
                if (desc_pool != VK_NULL_HANDLE) { vkDestroyDescriptorPool(device, desc_pool, nullptr); desc_pool = VK_NULL_HANDLE; }
                if (desc_layout != VK_NULL_HANDLE) { vkDestroyDescriptorSetLayout(device, desc_layout, nullptr); desc_layout = VK_NULL_HANDLE; }
                for (auto& slot : slots) destroySlotResources(slot);
                if (cmd_pool != VK_NULL_HANDLE) { vkDestroyCommandPool(device, cmd_pool, nullptr); cmd_pool = VK_NULL_HANDLE; }
                if (transfer_enabled && lifecycle.framesPresentedTotal() > 0 &&
                    !lifecycle.retirementUncertain() && swapchain == VK_NULL_HANDLE &&
                    swapchain_images.empty() && acquire_semaphores.empty()) {
                    if (surface) {
                        vkDestroySurfaceKHR(instance, surface, nullptr);
                        surface = VK_NULL_HANDLE;
                    }
                    retiring = {instance,phys_device,device,queue_family,timestamp_valid_bits,
                                has_surface_caps2,has_surface_maint1,use_present_fence,display_times};
                    instance = VK_NULL_HANDLE;
                    RIVER_AT("device-idle");
                } else {
                    vkDestroyDevice(device, nullptr);
                    RIVER_AT("device-closed");
                    devices_destroyed.fetch_add(1, std::memory_order_relaxed);
                }
                device = VK_NULL_HANDLE;
            } else {
                RIVER_AT(any_submit_failed ? "held-submit" :
                         lifecycle.quarantinedSemaphores() ? "held-acquire" :
                         lifecycle.quarantineOverflow() ? "held-overflow" :
                         !quarantined_generations.empty() ? "held-generation" :
                         !lifecycle.permitsFinalDestruction() ? "held-ambiguous" : "held-idle",
                         quarantined_generations.size());
                devices_held.fetch_add(1, std::memory_order_relaxed);
            }
        }
        if (device != VK_NULL_HANDLE || !lifecycle.permitsFinalDestruction()) return;
        if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
            vkDestroySurfaceKHR(instance, surface, nullptr);
            surface = VK_NULL_HANDLE;
        }
        if (instance != VK_NULL_HANDLE && device == VK_NULL_HANDLE) {
            vkDestroyInstance(instance, nullptr);
            instance = VK_NULL_HANDLE;
        }
        if (window) {
            ANativeWindow_release(window);
            window = nullptr;
        }
    }

    bool acquireDeviceCore() noexcept {
        IdleCore idle{};
        if (transfer_enabled && idleCoreSlot().take(idle)) {
            instance = idle.instance;
            phys_device = idle.physical;
            device = idle.device;
            queue_family = idle.family;
            timestamp_valid_bits = idle.timestamp_bits;
            has_surface_caps2 = idle.caps;
            has_surface_maint1 = idle.maintenance;
            use_present_fence = idle.fences;
            display_times = idle.display_times;
            VkPhysicalDeviceProperties properties{};
            vkGetPhysicalDeviceProperties(phys_device, &properties);
            device_name = properties.deviceName;
            api_version = properties.apiVersion;
            timestamp_period_ns = properties.limits.timestampPeriod;
            RIVER_AT("device-received");
            return true;
        }

        if (!hasInstanceExt(VK_KHR_SURFACE_EXTENSION_NAME) ||
            !hasInstanceExt(VK_KHR_ANDROID_SURFACE_EXTENSION_NAME)) {
            fallback_reason = "missing_required_surface_extensions";
            return false;
        }

        has_surface_caps2 = hasInstanceExt(VK_KHR_GET_SURFACE_CAPABILITIES_2_EXTENSION_NAME);
        has_surface_maint1 = has_surface_caps2 && hasInstanceExt(VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME);

        std::vector<const char*> inst_exts = {
            VK_KHR_SURFACE_EXTENSION_NAME,
            VK_KHR_ANDROID_SURFACE_EXTENSION_NAME,
        };
        if (has_surface_maint1) {
            inst_exts.push_back(VK_KHR_GET_SURFACE_CAPABILITIES_2_EXTENSION_NAME);
            inst_exts.push_back(VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME);
        }

        VkApplicationInfo app_info{};
        app_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        app_info.pApplicationName = "Vesperwake-EIDOLITH";
        app_info.applicationVersion = VK_MAKE_VERSION(0, 0, 3);
        app_info.pEngineName = "EIDOLITH-LUMEN";
        app_info.engineVersion = VK_MAKE_VERSION(2, 3, 0);
        app_info.apiVersion = VK_API_VERSION_1_1;

        VkInstanceCreateInfo inst_ci{};
        inst_ci.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        inst_ci.pApplicationInfo = &app_info;
        inst_ci.enabledExtensionCount = static_cast<uint32_t>(inst_exts.size());
        inst_ci.ppEnabledExtensionNames = inst_exts.data();
        RIVER_AT("before-instance");
        if (vkCreateInstance(&inst_ci, nullptr, &instance) != VK_SUCCESS) {
            fallback_reason = "vkCreateInstance_failed";
            return false;
        }

        uint32_t dev_count = 0;
        if (vkEnumeratePhysicalDevices(instance, &dev_count, nullptr) != VK_SUCCESS || dev_count == 0) {
            fallback_reason = "no_vulkan_physical_device";
            return false;
        }
        std::vector<VkPhysicalDevice> devices(dev_count);
        vkEnumeratePhysicalDevices(instance, &dev_count, devices.data());
        phys_device = devices[0];

        VkPhysicalDeviceProperties props{};
        vkGetPhysicalDeviceProperties(phys_device, &props);
        device_name = props.deviceName;
        api_version = props.apiVersion;
        timestamp_period_ns = props.limits.timestampPeriod;

        if (!hasDeviceExt(phys_device, VK_KHR_SWAPCHAIN_EXTENSION_NAME)) {
            fallback_reason = "missing_vk_khr_swapchain";
            return false;
        }

        uint32_t qf_count = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(phys_device, &qf_count, nullptr);
        std::vector<VkQueueFamilyProperties> qfs(qf_count);
        vkGetPhysicalDeviceQueueFamilyProperties(phys_device, &qf_count, qfs.data());
        bool found = false;
        for (uint32_t i = 0; i < qf_count; ++i) {
            if ((qfs[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) &&
                (qfs[i].queueFlags & VK_QUEUE_TRANSFER_BIT)) {
                queue_family = i;
                timestamp_valid_bits = qfs[i].timestampValidBits;
                found = true;
                break;
            }
        }
        if (!found) {
            fallback_reason = "no_graphics_transfer_queue";
            return false;
        }

        bool enable_swap_maint1 = false;
        VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT sm1_features{};
        sm1_features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SWAPCHAIN_MAINTENANCE_1_FEATURES_EXT;
        if (has_surface_maint1 && hasDeviceExt(phys_device, VK_EXT_SWAPCHAIN_MAINTENANCE_1_EXTENSION_NAME)) {
            auto get_features2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
                vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceFeatures2"));
            if (!get_features2) {
                get_features2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
                    vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceFeatures2KHR"));
            }
            if (get_features2) {
                VkPhysicalDeviceFeatures2 f2{};
                f2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
                f2.pNext = &sm1_features;
                get_features2(phys_device, &f2);
                if (sm1_features.swapchainMaintenance1 == VK_TRUE) enable_swap_maint1 = true;
            }
        }

        std::vector<const char*> dev_exts = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
        display_times = hasDeviceExt(phys_device, VK_GOOGLE_DISPLAY_TIMING_EXTENSION_NAME);
        if (display_times) dev_exts.push_back(VK_GOOGLE_DISPLAY_TIMING_EXTENSION_NAME);
        if (enable_swap_maint1) dev_exts.push_back(VK_EXT_SWAPCHAIN_MAINTENANCE_1_EXTENSION_NAME);

        const float prio = 1.0f;
        VkDeviceQueueCreateInfo qci{};
        qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        qci.queueFamilyIndex = queue_family;
        qci.queueCount = 1;
        qci.pQueuePriorities = &prio;

        VkDeviceCreateInfo dci{};
        dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        dci.pNext = enable_swap_maint1 ? &sm1_features : nullptr;
        dci.queueCreateInfoCount = 1;
        dci.pQueueCreateInfos = &qci;
        dci.enabledExtensionCount = static_cast<uint32_t>(dev_exts.size());
        dci.ppEnabledExtensionNames = dev_exts.data();
        if (vkCreateDevice(phys_device, &dci, nullptr, &device) != VK_SUCCESS) {
            fallback_reason = "vkCreateDevice_failed";
            return false;
        }
        RIVER_AT("device-created");
        devices_opened.fetch_add(1, std::memory_order_relaxed);
        use_present_fence = enable_swap_maint1;
        return true;
    }

    bool device_ready{false};

    bool ensureDevice() noexcept {
        if (device != VK_NULL_HANDLE) return device_ready;
        if (instance || !acquireDeviceCore()) return false;
        vkGetDeviceQueue(device, queue_family, 0, &queue);
        if (display_times) past_times = reinterpret_cast<PFN_vkGetPastPresentationTimingGOOGLE>(
            vkGetDeviceProcAddr(device, "vkGetPastPresentationTimingGOOGLE"));

        VkCommandPoolCreateInfo pci{};
        pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        pci.queueFamilyIndex = queue_family;
        if (vkCreateCommandPool(device, &pci, nullptr, &cmd_pool) != VK_SUCCESS) {
            fallback_reason = "vkCreateCommandPool_failed";
            return false;
        }

        // Optional GPU timestamp query pool (2 queries per staging slot: begin/end render pass).
        if (timestamp_valid_bits > 0 && timestamp_period_ns > 0.0f) {
            VkQueryPoolCreateInfo qpci{};
            qpci.sType = VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO;
            qpci.queryType = VK_QUERY_TYPE_TIMESTAMP;
            qpci.queryCount = static_cast<uint32_t>(kStagingSlotCount * 2);
            if (vkCreateQueryPool(device, &qpci, nullptr, &gpu_ts_pool) == VK_SUCCESS) {
                gpu_ts_supported = true;
            }
        }

        // Create descriptor set layout, pool, and pipeline layout once (4 textures: terrain, surveyor, UI, scene).
        VkDescriptorSetLayoutBinding bindings[4]{};
        for (uint32_t b = 0; b < 4; ++b) {
            bindings[b].binding = b;
            bindings[b].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            bindings[b].descriptorCount = 1;
            bindings[b].stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
        }
        VkDescriptorSetLayoutCreateInfo dslci{};
        dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        dslci.bindingCount = 4;
        dslci.pBindings = bindings;
        if (vkCreateDescriptorSetLayout(device, &dslci, nullptr, &desc_layout) != VK_SUCCESS) {
            fallback_reason = "vkCreateDescriptorSetLayout_failed";
            return false;
        }

        VkDescriptorPoolSize pool_size{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 4};
        VkDescriptorPoolCreateInfo dpci{};
        dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        dpci.maxSets = 1;
        dpci.poolSizeCount = 1;
        dpci.pPoolSizes = &pool_size;
        if (vkCreateDescriptorPool(device, &dpci, nullptr, &desc_pool) != VK_SUCCESS) {
            fallback_reason = "vkCreateDescriptorPool_failed";
            return false;
        }

        VkDescriptorSetAllocateInfo dsai{};
        dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        dsai.descriptorPool = desc_pool;
        dsai.descriptorSetCount = 1;
        dsai.pSetLayouts = &desc_layout;
        if (vkAllocateDescriptorSets(device, &dsai, &desc_set) != VK_SUCCESS) {
            fallback_reason = "vkAllocateDescriptorSets_failed";
            return false;
        }

        VkPushConstantRange pcr{};
        pcr.stageFlags = VK_SHADER_STAGE_VERTEX_BIT;
        pcr.offset = 0;
        pcr.size = sizeof(PushConstants);
        VkPipelineLayoutCreateInfo plci{};
        plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        plci.setLayoutCount = 1;
        plci.pSetLayouts = &desc_layout;
        plci.pushConstantRangeCount = 1;
        plci.pPushConstantRanges = &pcr;
        if (vkCreatePipelineLayout(device, &plci, nullptr, &pipeline_layout) != VK_SUCCESS) {
            fallback_reason = "vkCreatePipelineLayout_failed";
            return false;
        }

        // Create per-slot command buffers, fences, and persistent host-visible instance buffers.
        for (auto& slot : slots) {
            VkCommandBufferAllocateInfo cbai{};
            cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
            cbai.commandPool = cmd_pool;
            cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
            cbai.commandBufferCount = 1;
            if (vkAllocateCommandBuffers(device, &cbai, &slot.cmd) != VK_SUCCESS) {
                fallback_reason = "vkAllocateCommandBuffers_failed";
                return false;
            }
            VkFenceCreateInfo fci{};
            fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
            fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
            if (vkCreateFence(device, &fci, nullptr, &slot.in_flight) != VK_SUCCESS) {
                fallback_reason = "vkCreateSync_failed";
                return false;
            }
        }
        auto allocate=[&](FrameSlot& slot,unsigned vista) noexcept -> VkResult {
                const VkDeviceSize bytes=VkDeviceSize(instancesFor(vista))*sizeof(QuadInstance);
                VkBufferCreateInfo bci{};
                bci.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
                bci.size=bytes;
                bci.usage=VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;
                bci.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
                VkBuffer buffer=VK_NULL_HANDLE;
                auto status=vkCreateBuffer(device,&bci,nullptr,&buffer);
                if(status!=VK_SUCCESS)return status;
                VkMemoryRequirements req{};
                vkGetBufferMemoryRequirements(device,buffer,&req);
                const auto mt=findMemoryType(req.memoryTypeBits,
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
                if(mt==UINT32_MAX || req.size<bytes){
                    vkDestroyBuffer(device,buffer,nullptr);
                    return VK_ERROR_FEATURE_NOT_PRESENT;
                }
                VkMemoryAllocateInfo ai{};
                ai.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                ai.allocationSize=req.size;
                ai.memoryTypeIndex=mt;
                VkDeviceMemory memory=VK_NULL_HANDLE;
                status=vkAllocateMemory(device,&ai,nullptr,&memory);
                if(status!=VK_SUCCESS){
                    vkDestroyBuffer(device,buffer,nullptr);
                    return status;
                }
                status=vkBindBufferMemory(device,buffer,memory,0);
                void* mapped=nullptr;
                if(status==VK_SUCCESS)status=vkMapMemory(device,memory,0,bytes,0,&mapped);
                if(status!=VK_SUCCESS){
                    vkDestroyBuffer(device,buffer,nullptr);
                    vkFreeMemory(device,memory,nullptr);
                    return status;
                }
                slot.instance_buf=buffer;
                slot.instance_mem=memory;
                slot.instance_mapped=mapped;
                slot.instance_bytes=req.size;
                slot.vista_capacity=vista;
                return VK_SUCCESS;
            };
        device_vista=bookVistaSlots(slots,kVistaMaximum,kVistaBudget,
            [&](FrameSlot& slot,unsigned limit){
                const auto r=allocate(slot,limit);
                if(r==VK_SUCCESS)return SlotResult::Ready;
                if(r==VK_ERROR_OUT_OF_DEVICE_MEMORY || r==VK_ERROR_OUT_OF_HOST_MEMORY ||
                   r==VK_ERROR_MEMORY_MAP_FAILED)return SlotResult::Pressure;
                return SlotResult::Failure;
            },[&](FrameSlot& slot){destroyInstanceStorage(slot);});
        if(!device_vista){
            fallback_reason="vkAllocMapInstanceBuffer_failed";
            return false;
        }

        device_ready = true;
        __android_log_print(ANDROID_LOG_INFO, LUMEN_LOG_TAG,
                            "LUMEN GPU pipeline device ready: %s (API %u.%u.%u, present_fence=%s)",
                            device_name.c_str(),
                            VK_VERSION_MAJOR(api_version),
                            VK_VERSION_MINOR(api_version),
                            VK_VERSION_PATCH(api_version),
                            use_present_fence ? "enabled" : "reacquire_fallback");
        return true;
    }

    bool uploadGpuTexture(GpuTexture& tex, const AtlasData& src, uint32_t binding, VkFilter filter) noexcept {
        if (!src.valid() || device == VK_NULL_HANDLE) return false;
        destroyGpuTexture(tex);

        // The resident body sheet shares binding 3 and the existing upload
        // fence. Inflate directly into the temporary staging allocation.
        const bool combined=binding==3 && src.width==512 && src.height==512;
        const int32_t w=combined ? int32_t(foundry::width) : src.width;
        const int32_t h=combined ? int32_t(foundry::height) : src.height;
        const VkDeviceSize size_bytes=VkDeviceSize(w)*VkDeviceSize(h)*4;
        VkBuffer staging_buf = VK_NULL_HANDLE;
        VkDeviceMemory staging_mem = VK_NULL_HANDLE;
        void* mapped = nullptr;

        VkBufferCreateInfo bci{};
        bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        bci.size = size_bytes;
        bci.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (vkCreateBuffer(device, &bci, nullptr, &staging_buf) != VK_SUCCESS) return false;

        VkMemoryRequirements breq{};
        vkGetBufferMemoryRequirements(device, staging_buf, &breq);
        const uint32_t bmt = findMemoryType(
            breq.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        if (bmt == UINT32_MAX) { vkDestroyBuffer(device, staging_buf, nullptr); return false; }

        VkMemoryAllocateInfo bmai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, breq.size, bmt};
        if (vkAllocateMemory(device, &bmai, nullptr, &staging_mem) != VK_SUCCESS) {
            vkDestroyBuffer(device, staging_buf, nullptr);
            return false;
        }
        // Explicit cleanup only before submit or after its fence proves completion.
        const auto releaseStaging = [&]() noexcept {
            vkDestroyBuffer(device, staging_buf, nullptr);
            vkFreeMemory(device, staging_mem, nullptr);
        };
        if (vkBindBufferMemory(device, staging_buf, staging_mem, 0) != VK_SUCCESS ||
            vkMapMemory(device, staging_mem, 0, size_bytes, 0, &mapped) != VK_SUCCESS) {
            releaseStaging();
            return false;
        }
        if (combined) {
            auto* dest=static_cast<uint8_t*>(mapped);
            constexpr size_t header=512u*foundry::width*4;
            std::memset(dest,0,header);
            for (size_t row=0;row<512;++row)
                std::memcpy(dest+row*foundry::width*4,src.rgba.data()+row*512*4,512*4);
            arsenal::upload<foundry::width,foundry::height>(dest);
            velvetdeep::upload<foundry::width,foundry::height>(dest);
            bridle::upload<foundry::width,foundry::height>(dest);
            echohover::upload<foundry::width,foundry::height>(dest);
            chorusglass::upload<foundry::width,foundry::height>(dest);
            uLongf decoded=size_bytes-header;
            if (uintptr_t(vesper_body_end)-uintptr_t(vesper_body_page)!=foundry::bytes ||
                uncompress(dest+header,&decoded,vesper_body_page,foundry::bytes)!=Z_OK ||
                decoded!=size_bytes-header) {
                vkUnmapMemory(device,staging_mem);
                releaseStaging();
                return false;
            }
        } else std::memcpy(mapped, src.rgba.data(), src.rgba.size());
        vkUnmapMemory(device, staging_mem);

        VkImageCreateInfo ici{};
        ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        ici.imageType = VK_IMAGE_TYPE_2D;
        ici.format = VK_FORMAT_R8G8B8A8_UNORM;
        ici.extent = {static_cast<uint32_t>(w), static_cast<uint32_t>(h), 1};
        ici.mipLevels = 1;
        ici.arrayLayers = 1;
        ici.samples = VK_SAMPLE_COUNT_1_BIT;
        ici.tiling = VK_IMAGE_TILING_OPTIMAL;
        ici.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vkCreateImage(device, &ici, nullptr, &tex.image) != VK_SUCCESS) {
            tex.image = VK_NULL_HANDLE;
            releaseStaging();
            return false;
        }

        VkMemoryRequirements ireq{};
        vkGetImageMemoryRequirements(device, tex.image, &ireq);
        const uint32_t imt = findMemoryType(ireq.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (imt == UINT32_MAX) {
            destroyGpuTexture(tex);
            releaseStaging();
            return false;
        }
        VkMemoryAllocateInfo imai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, nullptr, ireq.size, imt};
        if (vkAllocateMemory(device, &imai, nullptr, &tex.mem) != VK_SUCCESS) {
            tex.mem = VK_NULL_HANDLE;
            destroyGpuTexture(tex);
            releaseStaging();
            return false;
        }
        if (vkBindImageMemory(device, tex.image, tex.mem, 0) != VK_SUCCESS) {
            destroyGpuTexture(tex);
            releaseStaging();
            return false;
        }

        VkCommandBuffer cmd = VK_NULL_HANDLE;
        VkCommandBufferAllocateInfo cbai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, nullptr, cmd_pool, VK_COMMAND_BUFFER_LEVEL_PRIMARY, 1};
        VkFence fence = VK_NULL_HANDLE;
        VkFenceCreateInfo fci{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, nullptr, 0};
        if (vkAllocateCommandBuffers(device, &cbai, &cmd) != VK_SUCCESS) {
            destroyGpuTexture(tex);
            releaseStaging();
            return false;
        }
        if (vkCreateFence(device, &fci, nullptr, &fence) != VK_SUCCESS) {
            vkFreeCommandBuffers(device, cmd_pool, 1, &cmd);
            destroyGpuTexture(tex);
            releaseStaging();
            return false;
        }
        const auto releaseTransfer = [&]() noexcept {
            vkDestroyFence(device, fence, nullptr);
            vkFreeCommandBuffers(device, cmd_pool, 1, &cmd);
            releaseStaging();
        };

        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO, nullptr, VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT, nullptr};
        if (vkBeginCommandBuffer(cmd, &bi) != VK_SUCCESS) {
            releaseTransfer();
            destroyGpuTexture(tex);
            return false;
        }
        transitionImage(cmd, tex.image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                        0, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkBufferImageCopy region{};
        region.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        region.imageExtent = {static_cast<uint32_t>(w), static_cast<uint32_t>(h), 1};
        vkCmdCopyBufferToImage(cmd, staging_buf, tex.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
        transitionImage(cmd, tex.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        if (vkEndCommandBuffer(cmd) != VK_SUCCESS) {
            releaseTransfer();
            destroyGpuTexture(tex);
            return false;
        }

        VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO, nullptr, 0, nullptr, nullptr, 1, &cmd, 0, nullptr};
        const bool ok_submit = vkQueueSubmit(queue, 1, &si, fence) == VK_SUCCESS;
        // Slow initial uploads get one bounded extension on this worker.
        // Do not resubmit or treat a device error as a timeout.
        VkResult uploaded = ok_submit ? vkWaitForFences(device, 1, &fence, VK_TRUE, kTeardownWaitTimeoutNs)
                                      : VK_ERROR_DEVICE_LOST;
        if (uploaded == VK_TIMEOUT) {
            RIVER_AT("upload-wait-extended");
            uploaded = vkWaitForFences(device, 1, &fence, VK_TRUE, 750'000'000ULL);
        }
        const bool ok_wait = uploaded == VK_SUCCESS;
        if (ok_wait) {
            releaseTransfer();
        } else {
            // A submitted upload may still be using every local Vulkan handle.
            // Latch fail-closed; neither retry this image nor free the device on
            // an unproven upload. Process teardown owns this exceptional leak.
            lifecycle.invalidateGeneration(true);
            RIVER_AT(ok_submit ? "upload-wait-unknown" : "upload-submit-unknown");
            fallback_reason = "texture_upload_unproven_fail_closed";
            return false;
        }

        VkImageViewCreateInfo vci{};
        vci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        vci.image = tex.image;
        vci.viewType = VK_IMAGE_VIEW_TYPE_2D;
        vci.format = VK_FORMAT_R8G8B8A8_UNORM;
        vci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (vkCreateImageView(device, &vci, nullptr, &tex.view) != VK_SUCCESS) {
            tex.view = VK_NULL_HANDLE;
            destroyGpuTexture(tex);
            return false;
        }

        VkSamplerCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
        sci.magFilter = filter;
        sci.minFilter = filter;
        sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
        sci.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        if (vkCreateSampler(device, &sci, nullptr, &tex.sampler) != VK_SUCCESS) {
            tex.sampler = VK_NULL_HANDLE;
            destroyGpuTexture(tex);
            return false;
        }

        VkDescriptorImageInfo dii{tex.sampler, tex.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
        VkWriteDescriptorSet wds{};
        wds.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        wds.dstSet = desc_set;
        wds.dstBinding = binding;
        wds.descriptorCount = 1;
        wds.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        wds.pImageInfo = &dii;
        vkUpdateDescriptorSets(device, 1, &wds, 0, nullptr);

        tex.w = w;
        tex.h = h;
        tex.resident = true;
        return true;
    }

    bool ensureGpuAtlasUploaded() noexcept {
        if (!atlas_cpu.valid() || device == VK_NULL_HANDLE) return false;
        bool terrain_ok = atlas_gpu_resident && !atlas_dirty &&
                          atlas_gpu_w == atlas_cpu.width && atlas_gpu_h == atlas_cpu.height;
        const bool texture_change = !terrain_ok || !surveyor_tex.resident || !ui_tex.resident ||
                                    surveyor_dirty || ui_dirty || scene_dirty || !scene_tex.resident;
        if (texture_change) {
            // The shared descriptor set and resident images must outlive
            // every graphics submission that can still read from them.
            for (const auto& slot : slots) {
                if (slot.submit_in_flight &&
                    vkGetFenceStatus(device, slot.in_flight) != VK_SUCCESS) return false;
            }
        }
        if (!terrain_ok) {
            if (atlas_sampler != VK_NULL_HANDLE) { vkDestroySampler(device, atlas_sampler, nullptr); atlas_sampler = VK_NULL_HANDLE; }
            if (atlas_view != VK_NULL_HANDLE) { vkDestroyImageView(device, atlas_view, nullptr); atlas_view = VK_NULL_HANDLE; }
            if (atlas_image != VK_NULL_HANDLE) { vkDestroyImage(device, atlas_image, nullptr); atlas_image = VK_NULL_HANDLE; }
            if (atlas_mem != VK_NULL_HANDLE) { vkFreeMemory(device, atlas_mem, nullptr); atlas_mem = VK_NULL_HANDLE; }
            atlas_gpu_w = 0; atlas_gpu_h = 0; atlas_gpu_resident = false;
            GpuTexture tmp{};
            // Build once on the worker, outside the mailbox lock. A retained
            // page already contains the extension after a surface recreation.
            strata::append(atlas_cpu.rgba,atlas_cpu.width,atlas_cpu.height);
            if (!uploadGpuTexture(tmp, atlas_cpu, 0u, VK_FILTER_NEAREST)) return false;
            atlas_image = tmp.image;
            atlas_mem = tmp.mem;
            atlas_view = tmp.view;
            atlas_sampler = tmp.sampler;
            atlas_gpu_w = tmp.w;
            atlas_gpu_h = tmp.h;
            atlas_gpu_resident = true;
            atlas_dirty = false;
        }
        // Upload real surveyor/UI atlases when available, otherwise ensure 1x1 white placeholders are bound.
        if (surveyor_cpu.valid() && (surveyor_dirty || !surveyor_tex.resident)) {
            if (uploadGpuTexture(surveyor_tex, surveyor_cpu, 1u, VK_FILTER_NEAREST)) {
                surveyor_dirty = false;
            }
        } else if (!surveyor_tex.resident) {
            AtlasData white{1, 1, {255, 255, 255, 255}};
            uploadGpuTexture(surveyor_tex, white, 1u, VK_FILTER_NEAREST);
        }
        if (lifecycle.retirementUncertain()) return false;
        if (ui_cpu.valid() && (ui_dirty || !ui_tex.resident)) {
            if (uploadGpuTexture(ui_tex, ui_cpu, 2u, VK_FILTER_LINEAR)) {
                ui_dirty = false;
            }
        } else if (!ui_tex.resident) {
            AtlasData white{1, 1, {255, 255, 255, 255}};
            uploadGpuTexture(ui_tex, white, 2u, VK_FILTER_LINEAR);
        }
        if (lifecycle.retirementUncertain()) return false;
        // Binding 3 stays transparent until a scene page arrives. Never sample the font as art.
        if (scene_cpu.valid() && (scene_dirty || !scene_tex.resident)) {
            if (!uploadGpuTexture(scene_tex, scene_cpu, 3u, VK_FILTER_NEAREST)) return false;
            RIVER_AT("atlases",atlas_cpu.rgba.capacity()+surveyor_cpu.rgba.capacity()+
                     ui_cpu.rgba.capacity()+scene_cpu.rgba.capacity());
            scene_dirty = false;
        } else if (!scene_tex.resident) {
            AtlasData empty{1, 1, {0, 0, 0, 0}};
            if (!uploadGpuTexture(scene_tex, empty, 3u, VK_FILTER_NEAREST)) return false;
        }
        placeholders_bound = surveyor_tex.resident && ui_tex.resident && scene_tex.resident;
        return atlas_gpu_resident && placeholders_bound;
    }

    bool ensurePipeline(VkFormat fmt) noexcept {
        if (pipeline != VK_NULL_HANDLE && pipeline_format == fmt) return true;
        destroyPipelineObjects();

        VkAttachmentDescription color_att{};
        color_att.format = fmt;
        color_att.samples = VK_SAMPLE_COUNT_1_BIT;
        color_att.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        color_att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        color_att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        color_att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        color_att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        color_att.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;

        VkAttachmentReference color_ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription subpass{};
        subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        subpass.colorAttachmentCount = 1;
        subpass.pColorAttachments = &color_ref;

        VkSubpassDependency dep{};
        dep.srcSubpass = VK_SUBPASS_EXTERNAL;
        dep.dstSubpass = 0;
        dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.srcAccessMask = 0;
        dep.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;

        VkRenderPassCreateInfo rpci{};
        rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        rpci.attachmentCount = 1;
        rpci.pAttachments = &color_att;
        rpci.subpassCount = 1;
        rpci.pSubpasses = &subpass;
        rpci.dependencyCount = 1;
        rpci.pDependencies = &dep;
        if (vkCreateRenderPass(device, &rpci, nullptr, &render_pass) != VK_SUCCESS) {
            fallback_reason = "vkCreateRenderPass_failed";
            return false;
        }

        VkShaderModuleCreateInfo vsmci{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, nullptr, 0, kLumenQuadVertSpvSizeBytes, kLumenQuadVertSpv};
        VkShaderModuleCreateInfo fsmci{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, nullptr, 0, kLumenQuadFragSpvSizeBytes, kLumenQuadFragSpv};
        VkShaderModule vert_mod = VK_NULL_HANDLE, frag_mod = VK_NULL_HANDLE;
        if (vkCreateShaderModule(device, &vsmci, nullptr, &vert_mod) != VK_SUCCESS ||
            vkCreateShaderModule(device, &fsmci, nullptr, &frag_mod) != VK_SUCCESS) {
            if (vert_mod) vkDestroyShaderModule(device, vert_mod, nullptr);
            if (frag_mod) vkDestroyShaderModule(device, frag_mod, nullptr);
            fallback_reason = "vkCreateShaderModule_failed";
            return false;
        }

        VkPipelineShaderStageCreateInfo stages[2]{};
        stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
        stages[0].module = vert_mod;
        stages[0].pName = "main";
        stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
        stages[1].module = frag_mod;
        stages[1].pName = "main";

        VkVertexInputBindingDescription bind_desc{0, sizeof(QuadInstance), VK_VERTEX_INPUT_RATE_INSTANCE};
        VkVertexInputAttributeDescription attrs[5]{
            {0, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, x0)},
            {1, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, u0)},
            {2, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, tr)},
            {3, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(QuadInstance, br)},
            {4, 0, VK_FORMAT_R32_UINT, offsetof(QuadInstance, flags)},
        };
        VkPipelineVertexInputStateCreateInfo vi{};
        vi.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
        vi.vertexBindingDescriptionCount = 1;
        vi.pVertexBindingDescriptions = &bind_desc;
        vi.vertexAttributeDescriptionCount = 5;
        vi.pVertexAttributeDescriptions = attrs;

        VkPipelineInputAssemblyStateCreateInfo ia{};
        ia.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
        ia.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;

        VkPipelineViewportStateCreateInfo vp{};
        vp.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
        vp.viewportCount = 1;
        vp.scissorCount = 1;

        VkPipelineRasterizationStateCreateInfo rs{};
        rs.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
        rs.polygonMode = VK_POLYGON_MODE_FILL;
        rs.cullMode = VK_CULL_MODE_NONE;
        rs.frontFace = VK_FRONT_FACE_CLOCKWISE;
        rs.lineWidth = 1.0f;

        VkPipelineMultisampleStateCreateInfo ms{};
        ms.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
        ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;

        VkPipelineColorBlendAttachmentState cba{};
        cba.blendEnable = VK_TRUE;
        cba.srcColorBlendFactor = VK_BLEND_FACTOR_SRC_ALPHA;
        cba.dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
        cba.colorBlendOp = VK_BLEND_OP_ADD;
        cba.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
        cba.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
        cba.alphaBlendOp = VK_BLEND_OP_ADD;
        cba.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                             VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
        VkPipelineColorBlendStateCreateInfo cb{};
        cb.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
        cb.attachmentCount = 1;
        cb.pAttachments = &cba;

        VkDynamicState dyn_states[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
        VkPipelineDynamicStateCreateInfo ds{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO, nullptr, 0, 2, dyn_states};

        VkGraphicsPipelineCreateInfo gpci{};
        gpci.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
        gpci.stageCount = 2;
        gpci.pStages = stages;
        gpci.pVertexInputState = &vi;
        gpci.pInputAssemblyState = &ia;
        gpci.pViewportState = &vp;
        gpci.pRasterizationState = &rs;
        gpci.pMultisampleState = &ms;
        gpci.pColorBlendState = &cb;
        gpci.pDynamicState = &ds;
        gpci.layout = pipeline_layout;
        gpci.renderPass = render_pass;
        gpci.subpass = 0;

        const VkResult res = vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &gpci, nullptr, &pipeline);
        vkDestroyShaderModule(device, vert_mod, nullptr);
        vkDestroyShaderModule(device, frag_mod, nullptr);
        if (res != VK_SUCCESS) {
            fallback_reason = "vkCreateGraphicsPipelines_failed";
            return false;
        }
        pipeline_format = fmt;
        return true;
    }

    bool createSwapchain(int32_t width, int32_t height, uint64_t generation, VkSwapchainKHR old_swapchain) noexcept {
        VkSurfaceCapabilitiesKHR caps{};
        if (vkGetPhysicalDeviceSurfaceCapabilitiesKHR(phys_device, surface, &caps) != VK_SUCCESS) {
            fallback_reason = "surface_caps_failed";
            return false;
        }
        VkExtent2D extent{};
        if (caps.currentExtent.width != UINT32_MAX && caps.currentExtent.height != UINT32_MAX) {
            extent = caps.currentExtent;
        } else {
            extent.width = std::clamp(static_cast<uint32_t>(std::max(1, width)), caps.minImageExtent.width, caps.maxImageExtent.width);
            extent.height = std::clamp(static_cast<uint32_t>(std::max(1, height)), caps.minImageExtent.height, caps.maxImageExtent.height);
        }

        const SurfaceTransform st = toSurfaceTransform(caps.currentTransform);
        if (!preRotationFor(st).valid) {
            fallback_reason = "unsupported_surface_transform";
            return false;
        }

        uint32_t fmt_count = 0;
        vkGetPhysicalDeviceSurfaceFormatsKHR(phys_device, surface, &fmt_count, nullptr);
        if (fmt_count == 0) {
            fallback_reason = "no_surface_formats";
            return false;
        }
        std::vector<VkSurfaceFormatKHR> formats(fmt_count);
        vkGetPhysicalDeviceSurfaceFormatsKHR(phys_device, surface, &fmt_count, formats.data());
        VkSurfaceFormatKHR chosen = formats[0];
        for (const auto& f : formats) {
            if (f.format == VK_FORMAT_R8G8B8A8_UNORM && f.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
                chosen = f;
                break;
            }
        }

        if (!ensurePipeline(chosen.format)) {
            return false;
        }

        uint32_t img_count = caps.minImageCount + 1;
        if (caps.maxImageCount > 0 && img_count > caps.maxImageCount) img_count = caps.maxImageCount;

        VkSwapchainCreateInfoKHR swci{};
        swci.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
        swci.surface = surface;
        swci.minImageCount = img_count;
        swci.imageFormat = chosen.format;
        swci.imageColorSpace = chosen.colorSpace;
        swci.imageExtent = extent;
        swci.imageArrayLayers = 1;
        swci.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        swci.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
        swci.preTransform = caps.currentTransform;
        swci.compositeAlpha = (caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR)
            ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR
            : VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
        swci.presentMode = VK_PRESENT_MODE_FIFO_KHR;
        swci.clipped = VK_TRUE;
        swci.oldSwapchain = old_swapchain;

        VkSwapchainKHR new_sw = VK_NULL_HANDLE;
        if (vkCreateSwapchainKHR(device, &swci, nullptr, &new_sw) != VK_SUCCESS) {
            fallback_reason = "vkCreateSwapchainKHR_failed";
            return false;
        }

        uint32_t sc_count = 0;
        vkGetSwapchainImagesKHR(device, new_sw, &sc_count, nullptr);
        std::vector<VkImage> raw_imgs(sc_count);
        vkGetSwapchainImagesKHR(device, new_sw, &sc_count, raw_imgs.data());

        std::vector<SwapchainImageState> img_states(sc_count);
        VkSemaphoreCreateInfo sci{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
        VkFenceCreateInfo fci{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, nullptr, VK_FENCE_CREATE_SIGNALED_BIT};

        for (uint32_t i = 0; i < sc_count; ++i) {
            img_states[i].image = raw_imgs[i];
            img_states[i].lifecycle.resetForGeneration(generation);

            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = raw_imgs[i];
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = chosen.format;
            ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            if (vkCreateImageView(device, &ivci, nullptr, &img_states[i].view) != VK_SUCCESS) {
                fallback_reason = "vkCreateImageView_failed";
                std::vector<AcquireSemEntry> empty_acq;
                destroySwapchainObjects(new_sw, img_states, empty_acq);
                return false;
            }

            VkFramebufferCreateInfo fbci{};
            fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
            fbci.renderPass = render_pass;
            fbci.attachmentCount = 1;
            fbci.pAttachments = &img_states[i].view;
            fbci.width = extent.width;
            fbci.height = extent.height;
            fbci.layers = 1;
            if (vkCreateFramebuffer(device, &fbci, nullptr, &img_states[i].framebuffer) != VK_SUCCESS) {
                fallback_reason = "vkCreateFramebuffer_failed";
                std::vector<AcquireSemEntry> empty_acq;
                destroySwapchainObjects(new_sw, img_states, empty_acq);
                return false;
            }

            if (vkCreateSemaphore(device, &sci, nullptr, &img_states[i].render_finished) != VK_SUCCESS) {
                fallback_reason = "vkCreatePresentSemaphore_failed";
                std::vector<AcquireSemEntry> empty_acq;
                destroySwapchainObjects(new_sw, img_states, empty_acq);
                return false;
            }
            if (use_present_fence &&
                vkCreateFence(device, &fci, nullptr, &img_states[i].present_fence) != VK_SUCCESS) {
                fallback_reason = "vkCreatePresentFence_failed";
                std::vector<AcquireSemEntry> empty_acq;
                destroySwapchainObjects(new_sw, img_states, empty_acq);
                return false;
            }
        }

        const uint32_t acq_count = sc_count + 2;
        std::vector<AcquireSemEntry> acq_sems(acq_count);
        for (uint32_t i = 0; i < acq_count; ++i) {
            if (vkCreateSemaphore(device, &sci, nullptr, &acq_sems[i].sem) != VK_SUCCESS) {
                fallback_reason = "vkCreateAcquireSemaphore_failed";
                destroySwapchainObjects(new_sw, img_states, acq_sems);
                return false;
            }
        }

        swapchain = new_sw;
        timing_id=0;
        display_history={};
        swapchain_format = chosen.format;
        swapchain_extent = extent;
        current_transform = caps.currentTransform;
        swapchain_images = std::move(img_states);
        acquire_semaphores = std::move(acq_sems);
        RIVER_AT("swapchain",swapchain_images.size());
        swapchain_recreations.fetch_add(1, std::memory_order_relaxed);
        return true;
    }

    bool retireCurrentSwapchain(bool is_detach, bool keep_old_for_recreate, VkSwapchainKHR* out_old) noexcept {
        if (out_old) *out_old = VK_NULL_HANDLE;
        if (swapchain == VK_NULL_HANDLE || device == VK_NULL_HANDLE) return true;

        staging_ring.invalidateGeneration(is_detach ? InvalidationReason::SurfaceLost : InvalidationReason::LifecycleReset);

        bool all_submit_safe = true;
        for (auto& slot : slots) {
            if (slot.submit_failed_after_reset) { all_submit_safe = false; continue; }
            if (slot.submit_in_flight && slot.in_flight != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &slot.in_flight, VK_TRUE, kTeardownWaitTimeoutNs) != VK_SUCCESS) {
                    all_submit_safe = false;
                } else {
                    slot.submit_in_flight = false;
                    if (slot.acquire_sem_index >= 0 &&
                        static_cast<size_t>(slot.acquire_sem_index) < acquire_semaphores.size()) {
                        acquire_semaphores[slot.acquire_sem_index].in_flight_wait = false;
                    }
                    slot.acquire_sem_index = -1;
                }
            }
        }

        bool all_present_retired = true;
        bool has_unprovable = false;
        std::vector<VkFence> pending_retire_fences;
        for (auto& img : swapchain_images) {
            if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &img.present_fence, VK_TRUE, kTeardownWaitTimeoutNs) != VK_SUCCESS) {
                    all_present_retired = false;
                    pending_retire_fences.push_back(img.present_fence);
                } else {
                    img.present_fence_submitted = false;
                    img.lifecycle.onPresentFenceSignaled();
                }
            } else if (img.lifecycle.present_pending) {
                all_present_retired = false;
                has_unprovable = true;
            }
        }

        // An aborted acquire is not covered by a graphics submit fence.
        const bool acquire_safe = std::none_of(acquire_semaphores.begin(), acquire_semaphores.end(),
            [](const AcquireSemEntry& a) { return a.quarantined || a.in_flight_wait; });
        if (all_submit_safe && all_present_retired && acquire_safe) {
            for (auto& slot : slots) {
                if (slot.has_submitted) {
                    staging_ring.releaseQuarantinedSlot(QuarantineWitness::fromLease(slot.active_lease));
                    slot.has_submitted = false;
                }
            }
            destroySwapchainObjects(swapchain, swapchain_images, acquire_semaphores);
            swapchain = VK_NULL_HANDLE;
            return true;
        }

        QuarantinedGeneration q{};
        q.swapchain = swapchain;
        swapchain = VK_NULL_HANDLE;
        q.has_unprovable_present = has_unprovable || !all_submit_safe || !acquire_safe;
        RIVER_AT(!all_submit_safe ? "wait-submit" : !acquire_safe ? "wait-acquire" :
                 has_unprovable ? "no-present-proof" : "wait-present", pending_retire_fences.size());
        q.retirement_fences = std::move(pending_retire_fences);
        // An uncertain generation blocks recreation. Transfer the complete
        // bundle even on resize so later detach cannot destroy its surface.
        q.surface = surface;
        surface = VK_NULL_HANDLE;
        q.window = window;
        window = nullptr;
        for (auto& img : swapchain_images) {
            if (img.framebuffer != VK_NULL_HANDLE) q.framebuffers.push_back(img.framebuffer);
            if (img.view != VK_NULL_HANDLE) q.views.push_back(img.view);
            if (img.render_finished != VK_NULL_HANDLE) q.semaphores.push_back(img.render_finished);
            if (img.present_fence != VK_NULL_HANDLE) q.fences.push_back(img.present_fence);
        }
        for (auto& a : acquire_semaphores) {
            if (a.sem != VK_NULL_HANDLE) q.semaphores.push_back(a.sem);
        }
        swapchain_images.clear();
        acquire_semaphores.clear();

        // Never return an unretired swapchain for reuse.
        quarantined_generations.push_back(std::move(q));
        if (!lifecycle.recordQuarantinedRetirement()) {
            fallback_reason = "quarantine_cap_exceeded_fail_closed";
            return false;
        }
        fallback_reason = (all_submit_safe && keep_old_for_recreate && !use_present_fence && out_old)
            ? "retirement_uncertain_no_present_fence"
            : "retirement_uncertain_fail_closed";
        return false;
    }

    // Build GPU quad instances directly from live tile IDs + light field (ZERO CPU bitmap blit!).
    uint32_t buildQuadInstances(QuadInstance* out, const PendingFrame& frame,
            unsigned allocated=kVistaMaximum, VistaLedger* report=nullptr) const noexcept {
        if(!out || allocated<kVistaBudget || allocated>kVistaMaximum ||
           frame.cols<1 || frame.rows<1 || frame.cols>kMaxColsRows || frame.rows>kMaxColsRows ||
           frame.bg_quads.size()>kMaxOverlayQuads || frame.fg_quads.size()>kTotalOverlayQuadBudget)return 0;
        const uint32_t capacity=instancesFor(allocated);
        VistaLedger ledger{};
        ledger.allocated=allocated;
        ledger.capacity=capacity;
        ledger.allowance=kVistaBudget;
        uint32_t n = 0;
        const float day = std::clamp(frame.daylight, 0.0f, 1.0f);
        const float tint_a = (25.0f + 96.0f * (1.0f - day)) / 255.0f;

        const float tr = (static_cast<float>((frame.sky_top_argb >> 16) & 0xFF) * (1.0f - tint_a) + 10.0f * tint_a) / 255.0f;
        const float tg = (static_cast<float>((frame.sky_top_argb >> 8) & 0xFF) * (1.0f - tint_a) + 7.0f * tint_a) / 255.0f;
        const float tb = (static_cast<float>(frame.sky_top_argb & 0xFF) * (1.0f - tint_a) + 29.0f * tint_a) / 255.0f;
        const float hr = (static_cast<float>((frame.sky_horizon_argb >> 16) & 0xFF) * (1.0f - tint_a) + 10.0f * tint_a) / 255.0f;
        const float hg = (static_cast<float>((frame.sky_horizon_argb >> 8) & 0xFF) * (1.0f - tint_a) + 7.0f * tint_a) / 255.0f;
        const float hb = (static_cast<float>(frame.sky_horizon_argb & 0xFF) * (1.0f - tint_a) + 29.0f * tint_a) / 255.0f;

        // 1. Sky gradient quad covering full logical viewport.
        out[n++] = QuadInstance{0.0f, 0.0f, static_cast<float>(frame.view_w), static_cast<float>(frame.view_h),
                                0.0f, 0.0f, 0.0f, 0.0f,
                                tr, tg, tb, 1.0f, hr, hg, hb, 1.0f, 0u};

        // 1b. Background painter-ordered quads (stars, moon, skyline, parallax strata, back rain).
        bool trailDrawn=false;
        // Two adjacent skies can meet, independent of the single live landmark.
        // Both slots use the same frame-local budget, independently reserved.
        unsigned skySlots=2;
        unsigned treesLeft=kMaxTrees*kTreeBudget;
        wingLight.count=0;
        bool checkedLight=false,lateLight=false;
        unsigned visitorsLeft=kMaxVisitors;
        const bool combined=scene_tex.resident && scene_tex.w==int32_t(foundry::width) &&
                            scene_tex.h==int32_t(foundry::height);
        foundry_clock.begin();
        strata::Clock strataClock{};
        waterlight::Sky sky(day);
        for (const auto& q : frame.bg_quads) {
            if (q.flags==strata::kCommand) {
                strataClock.accept(q);
                // Word 3 of the non-drawing strata clock was reserved zero.
                // Zero and unknown encodings retain the legacy 800-record sky.
                if(skySlots==2)ledger.allowance=vistaAllowance(q.y1,allocated);
                continue;
            }
            if (!q.flags) sky.wash(q,float(frame.view_w));
            if(q.flags==kVistaCommand) {
                if(skySlots) {
                    --skySlots;
                    VistaStats sky_stats{};
                    n+=drawVitrial(q,out+n,ledger.allowance,frame.view_w,frame.view_h,
                        {frame.light_levels.data(),frame.light_levels.size(),frame.cols,frame.rows,
                         frame.origin_x,frame.origin_y},&sky_stats);
                    ledger.add(sky_stats);
                }
                continue;
            }
            if(q.flags==kTreeCommand){
                // Only a linked tree can need the late pass. If its marker
                // was culled, keep the original background silhouette.
                if(!checkedLight && q.tr>=float(sporelight::relay<<16)) {
                    checkedLight=true;
                    lateLight=std::any_of(frame.fg_quads.begin(),frame.fg_quads.end(),
                        [](const auto& v){return v.flags==kTreeCommand;});
                }
                const unsigned before=wingLight.count;
                const auto emitted=drawTree(q,out+n,treesLeft,frame.view_w,frame.view_h,combined,
                                            lateLight?&wingLight:nullptr);
                treesLeft-=emitted+(wingLight.count-before);
                ledger.trees+=emitted;
                n+=emitted;
                continue;
            }
            if(q.flags==kWildCommand){
                if(visitorsLeft){
                    --visitorsLeft;
                    const auto count=drawWild(q,out+n,kReedBudget,frame.view_w,frame.view_h,
                                              combined ? &foundry_clock : nullptr);
#ifdef VESPER_RIVER_OWNERS
                    if (count && out[n].flags==4u) {
                        const uint64_t bit=uint64_t{1}<<unsigned(q.u0);
                        if (!(foundry_seen&bit)) RIVER_AT("foundry-body",size_t(q.u0));
                        foundry_seen|=bit;
                    }
#endif
                    ledger.creatures+=count;
                    n+=count;
                }
                continue;
            }
            if(q.flags==kTrailCommand){
                if(q.u0>=4.f) {
                    if(skySlots) {
                        --skySlots;
                        n+=drawRuin(q,out+n,kDeepAllowance,frame.view_w,frame.view_h);
                    }
                    continue;
                }
                if(!trailDrawn)n+=drawRuin(q,out+n,400u,frame.view_w,frame.view_h);
                trailDrawn=true;
                continue;
            }
            if (n >= capacity) break;
            out[n++] = combined ? foundry::scene(q) : q;
        }

        const unsigned terrain_start=n;
        ledger.back=n-ledger.trees-ledger.creatures-ledger.vista;
        const bool extended = atlas_gpu_w==strata::width && atlas_gpu_h==strata::height;
        const float inv_w = 1.0f / static_cast<float>(atlas_gpu_w);
        const float inv_h = 1.0f / static_cast<float>(atlas_gpu_h);
        const int32_t cols = frame.cols;
        const int32_t rows = frame.rows;
        const float u = frame.tile_pitch_px;
#ifdef VESPER_RIVER_OWNERS
        unsigned contacts = 0;
#endif

        // Every row shares the same snapped column edges. Project each
        // edge once from its absolute index to avoid fractional drift.
        float cuts[kMaxColsRows + 1];
        for (int32_t c = 0; c <= cols; ++c)
            cuts[c] = std::floor(frame.origin_x + static_cast<float>(c) * u);
        int32_t first = 0, end = cols;
        while (first < end && cuts[first + 1] <= 0.0f) ++first;
        while (first < end && cuts[end - 1] >= static_cast<float>(frame.view_w)) --end;

        for (int32_t r = 0; r < rows; ++r) {
            const float y0 = std::floor(frame.origin_y + static_cast<float>(r) * u);
            const float y1 = std::floor(frame.origin_y + static_cast<float>(r + 1) * u);
            if (y1 <= 0.0f || y0 >= static_cast<float>(frame.view_h)) continue;

            for (int32_t c = first; c < end; ++c) {
                const float x0 = cuts[c], x1 = cuts[c + 1];

                const size_t idx = static_cast<size_t>(r) * static_cast<size_t>(cols) + static_cast<size_t>(c);
                const auto bed = beds::unpack(idx < frame.terrain_ids.size() ? frame.terrain_ids[idx] : -1);
                const int tid = bed.tile;
#ifdef VESPER_RIVER_OWNERS
                contacts += bed.contact;
#endif
                const uint8_t lbyte = (idx < frame.light_levels.size()) ? frame.light_levels[idx] : 0;
                const bool deep_air = (lbyte & 0x80u) != 0;
                const uint8_t lvl = lbyte & 0x0Fu;
                const unsigned bounce = (lbyte >> 4) & 7u;

                // Only classify natural C4 beds. Journal edits, active Lumen
                // and every untagged world keep their original Prisma IDs.
                if (extended && strata::natural(bed) && n<capacity) {
                    const auto face=strata::neighbors(frame.terrain_ids,c,r,cols,rows,bed.material,bed.fill);
                    const float t=beds::shade(deep_air,lvl,day,face.mask!=15);
                    QuadInstance q{};
                    q.x0=x0; q.y0=y0; q.x1=x1; q.y1=y1;
                    strata::paint(q,strataClock,c,r,bed,face,t,bounce);
                    if (bed.material==1 || bed.material==24 || bed.material==25) {
                        const bool glass=waterlight::illuminate(q,n+1<capacity ? out+n+1 : nullptr,
                            sky,strataClock,c,r,bed,face,deep_air,lvl,bounce);
                        if (glass) {
                            out[n]=q;
                            n+=2;
                            continue;
                        }
                    }
                    out[n++]=q;
                    // A wet edge and a moss lip are mutually exclusive.
                    // Spend at most the two existing terrain instances.
                    if (face.contact && n<capacity) {
                        strata::glint(out[n++],q,strataClock,c,r,face,bed.fill,t);
                        continue;
                    }
                    // Exposed moss inherits the original irregular green lip.
                    // Crop its source and destination equally to show the bed.
                    if (face.open && tid>=0 && tid<48 && n<capacity) {
                        const float sx=float((tid%kAtlasCols)*kAtlasStride+kAtlasPadding);
                        const float sy=float((tid/kAtlasCols)*kAtlasStride+kAtlasPadding);
                        out[n++]=QuadInstance{x0,y0,x1,y0+(y1-y0)*.25f,
                            sx*inv_w,sy*inv_h,(sx+kTilePx)*inv_w,(sy+6)*inv_h,
                            t,t,t,1.f,t,t,t,.38f,1u};
                    }
                    continue;
                }
                if (tid < 0 || tid >= kTerrainCount) {
                    if (bed.material != 0) {
                        QuadInstance area{x0,y0,x1,y1,0,0,0,0,0,0,0,0,0,0,0,0,0u};
                        const float glow = beds::shade(deep_air,lvl,day);
                        const auto count = beds::illuminate(bed,area,out+n,capacity-n,glow);
                        if (count != 0) beds::reflect(out[n],bounce);
                        n += count;
                        if (count != 0) continue;
                    }
                    if (deep_air && n < capacity) {
                        out[n++] = QuadInstance{x0, y0, x1, y1, 0.0f, 0.0f, 0.0f, 0.0f,
                                                .095f, .086f, .19f, .48f,
                                                .096f, .108f, .21f, .48f, 0u};
                        beds::reflect(out[n-1],bounce);
                    }
                    if (lvl > 0 && n < capacity) {
                        const float ga = (static_cast<float>(lvl) / 15.0f) * 0.24f;
                        out[n++] = QuadInstance{x0, y0, x1, y1, 0.0f, 0.0f, 0.0f, 0.0f,
                                                1.0f, 0.855f, 0.588f, ga,
                                                1.0f, 0.855f, 0.588f, ga, 0u};
                    }
                    continue;
                }

                if (n >= capacity) break;
                const int32_t sx = (tid % kAtlasCols) * kAtlasStride + kAtlasPadding;
                const int32_t sy = (tid / kAtlasCols) * kAtlasStride + kAtlasPadding;
                const float u0 = static_cast<float>(sx) * inv_w;
                const float v0 = static_cast<float>(sy) * inv_h;
                const float u1 = static_cast<float>(sx + kTilePx) * inv_w;
                const float v1 = static_cast<float>(sy + kTilePx) * inv_h;

                // Fixed daylight vs cave lighting curve: surface stays lush & legible in daytime,
                // underground caves remain atmospheric and reward lamps.
                const bool is_lumen = (tid >= 3 * 48 && tid < 4 * 48);
                const bool lip = bed.contact || ((tid / 3) & 15) != 15;
                const float shade = is_lumen ? 1.f : beds::shade(deep_air,lvl,day,lip);
                out[n++] = QuadInstance{x0, y0, x1, y1, u0, v0, u1, v1,
                                        shade, shade, shade, 1.0f,
                                        shade, shade, shade, 1.0f, 1u};
                if (!is_lumen && bed.material) {
                    beds::reflect(out[n-1],bounce);
                    n += beds::illuminate(bed,out[n-1],out+n,capacity-n,shade);
                }
            }
        }
#ifdef VESPER_RIVER_OWNERS
        if (contacts && frames_presented.load(std::memory_order_relaxed) < 2)
            RIVER_AT("strata-contacts",contacts);
#endif
        // 3. Foreground painter-ordered quads (flora, lamps, crystals, critters, Surveyor, darkness, rain, reticle, UI/HUD).
        // Admit up to three complete hearths. Reserve all unconsumed
        // foreground slots before expanding a descriptor, including HUD.
        ledger.terrain=n-terrain_start;
        const unsigned fg_start=n;
        const auto used = static_cast<size_t>(n) + frame.fg_quads.size() + wingLight.count;
        const unsigned spare=used<capacity ? unsigned(capacity-used) : 0u;
        unsigned trim=std::min(3u*kHearthBudget,spare);
        unsigned flowers=extended && surveyor_tex.resident ?
            std::min(waterlight::maxFlowers,spare-trim) : 0u;
        // A paid pendant must outshine the deep fog. Reserve every later
        // command (including the Hero, tools and HUD) before expanding it.
        // One attachment of each kind may draw, and neither can borrow
        // another slot twice, even for a malformed stream.
        unsigned wildlifeRoom=spare-trim-flowers;
        bool chainUsed=false,pendantUsed=false;
        for (const auto& q : frame.fg_quads) {
            if (n >= capacity) break;
            if (q.flags==kTreeCommand) {
                n+=wingLight.emit(out+n,capacity-n);
                continue;
            }
            if (q.flags==kWildCommand && (q.ba==8.f || q.ba==9.f || q.ba==11.f || q.ba==13.f || q.ba==15.f)) {
                const bool chain=q.ba==8.f;
                const unsigned budget=chain ? brineglass::kBudget :
                    q.ba==15.f ? siltbell::kGlow :
                    q.ba==13.f ? whalefall::kGlow :
                    q.ba==11.f ? hollow_sun::kGlow : chandelier::kBudget;
                auto& consumed=chain ? chainUsed : pendantUsed;
                if (!consumed && wildlifeRoom>=budget && capacity-n>=budget) {
                    consumed=true;
                    wildlifeRoom-=budget;
                    n+=drawWild(q,out+n,budget,frame.view_w,frame.view_h);
                }
                continue;
            }
            if (q.flags==2u && flowers && n+1<capacity &&
                waterlight::backlight(out[n],q,strataClock,surveyor_tex.w,surveyor_tex.h)) {
                ++n;
                --flowers;
            }
            if (q.flags==15u) {
                auto keeper=q;
                if (combined && foundry_clock.keeper(keeper)) {
                    out[n++]=keeper;
#ifdef VESPER_RIVER_OWNERS
                    const unsigned role=unsigned(q.u0);
                    const uint64_t bit=uint64_t{1}<<(55u+role);
                    if (!(foundry_seen&bit)) RIVER_AT("foundry-keeper",size_t(role));
                    foundry_seen|=bit;
#endif
                }
                continue;
            }
            if (q.flags==14u) {
                auto portrait=q;
                if (combined && foundry_clock.duel(portrait)) {
                    out[n++]=portrait;
#ifdef VESPER_RIVER_OWNERS
                    const uint64_t bit=uint64_t{1}<<(unsigned(q.br)+44u);
                    if (!(foundry_seen&bit)) RIVER_AT("foundry-boss",size_t(q.br));
                    foundry_seen|=bit;
#endif
                } else {
                    portrait.br=q.tr; portrait.bg=q.tg; portrait.bb=q.tb; portrait.ba=q.ta;
                    portrait.flags=4u;
                    out[n++]=combined ? foundry::scene(portrait) : portrait;
                }
                continue;
            }
            if (q.flags == kHearthCommand) {
                const auto emitted = drawHearth(q, out+n, trim, frame.view_w, frame.view_h);
                if (emitted) trim -= kHearthBudget;
                n += emitted;
                continue;
            }
            out[n++] = combined ? foundry::scene(q) : q;
        }
        ledger.foreground=n-fg_start;
        ledger.instances=n;
        if(report)*report=ledger;
        return n;
    }

    void workerRenderFrame(PendingFrame& frame) noexcept {
        if (frame.epoch != lifecycle.requestEpoch()) return;
        const auto now_ns = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::nanoseconds>(
                std::chrono::steady_clock::now().time_since_epoch()).count());
        last_queue_age_us = (frame.enqueue_ns > 0 && now_ns >= frame.enqueue_ns)
            ? (now_ns - frame.enqueue_ns) / 1000ULL : 0ULL;
        if (!lifecycle.swapchainReady() || lifecycle.retirementUncertain() ||
            lifecycle.quarantineOverflow() || swapchain == VK_NULL_HANDLE ||
            pipeline == VK_NULL_HANDLE || frame.cols <= 0 || frame.rows <= 0 ||
            frame.tile_pitch_px <= 0.0f) {
            return;
        }
        if (!ensureGpuAtlasUploaded()) {
            if (fallback_reason == "none") fallback_reason = "awaiting_terrain_atlas";
            return;
        }

        pollPresentationRetirements();
        reapQuarantinedGenerations();

        const uint32_t slot_idx = static_cast<uint32_t>(frame_cursor);
        auto& slot = slots[slot_idx];
        if (slot.submit_failed_after_reset) {
            lifecycle.invalidateGeneration(true);
            fallback_reason = "submit_failed_after_reset_fail_closed";
            return;
        }

        int64_t completed_gpu_us=-1;
        if (slot.submit_in_flight) {
            const auto t_fw0 = std::chrono::steady_clock::now();
            VkResult wait_res = vkWaitForFences(device, 1, &slot.in_flight, VK_TRUE, kFrameWaitTimeoutNs);
            last_fence_wait_us = static_cast<uint64_t>(
                std::chrono::duration_cast<std::chrono::microseconds>(
                    std::chrono::steady_clock::now() - t_fw0).count());
            if (wait_res == VK_TIMEOUT) return;
            if (wait_res != VK_SUCCESS) {
                lifecycle.onAcquireOrSubmitFailed();
                fallback_reason = "vkWaitForFences_failed";
                return;
            }
            // Read back completed GPU timestamp queries asynchronously AFTER fence signaled.
            if (gpu_ts_supported && gpu_ts_pool != VK_NULL_HANDLE && slot.gpu_ts_written) {
                uint64_t ts[2]{0, 0};
                if (vkGetQueryPoolResults(
                        device, gpu_ts_pool, slot_idx * 2u, 2u,
                        sizeof(ts), ts, sizeof(uint64_t),
                        VK_QUERY_RESULT_64_BIT) == VK_SUCCESS) {
                    const auto gpu_us=elapsedGpuUs(ts[0],ts[1],timestamp_valid_bits,timestamp_period_ns);
                    if (gpu_us >= 0) {
                        completed_gpu_us=gpu_us;
                        ++gpu_ts_sample_count;
                        const double alpha = (gpu_ts_sample_count < 32)
                            ? (1.0 / static_cast<double>(gpu_ts_sample_count)) : 0.05;
                        gpu_ts_mean_us = gpu_ts_mean_us * (1.0 - alpha) + static_cast<double>(gpu_us) * alpha;
                    }
                }
                slot.gpu_ts_written = false;
            }
            completeSlotSubmit(swapchain_images, slot.in_flight);
            slot.submit_in_flight = false;
            if (slot.acquire_sem_index >= 0 &&
                static_cast<size_t>(slot.acquire_sem_index) < acquire_semaphores.size()) {
                acquire_semaphores[slot.acquire_sem_index].in_flight_wait = false;
            }
            slot.acquire_sem_index = -1;
            if (slot.has_submitted) {
                staging_ring.markGpuFenceSignaled(slot.active_lease);
                staging_ring.markPresentationReleased(slot.active_lease);
                slot.has_submitted = false;
            }
        }

        const int32_t acq_idx = pickFreeAcquireSemaphore();
        if (acq_idx < 0) {
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "no_free_acquire_semaphore";
            return;
        }
        VkSemaphore acq_sem = acquire_semaphores[acq_idx].sem;

        BufferLease lease{};
        if (staging_ring.tryAcquire(++snapshot_rev, reinterpret_cast<uint64_t>(&slot), 1, lease) != AcquireResult::Acquired) {
            return;
        }

        uint32_t img_idx = 0;
        // Atlas creation and fence waits can span a detach. Until
        // acquire there is no semaphore to consume or presentation to retire.
        {
            std::lock_guard<std::mutex> lock(mu);
            if (frame.epoch != latest_epoch || paused || shutdown_requested) {
                staging_ring.markGpuFenceSignaled(lease);
                staging_ring.markPresentationReleased(lease);
                return;
            }
        }
        const auto t_acq0 = std::chrono::steady_clock::now();
        VkResult acq = vkAcquireNextImageKHR(device, swapchain, kFrameWaitTimeoutNs, acq_sem, VK_NULL_HANDLE, &img_idx);
        last_acquire_us = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - t_acq0).count());
        if (acq == VK_TIMEOUT || acq == VK_NOT_READY) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            return;
        }
        if (acq == VK_ERROR_OUT_OF_DATE_KHR) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            const uint64_t gen = lifecycle.beginGeneration();
            VkSwapchainKHR old_sw = VK_NULL_HANDLE;
            if (retireCurrentSwapchain(false, true, &old_sw) &&
                !lifecycle.retirementUncertain() &&
                createSwapchain(static_cast<int32_t>(swapchain_extent.width),
                                static_cast<int32_t>(swapchain_extent.height),
                                gen, old_sw)) {
                lifecycle.markSwapchainReady();
                fallback_reason = "awaiting_fresh_present_proof_after_out_of_date";
            }
            return;
        }
        if (acq != VK_SUCCESS && acq != VK_SUBOPTIMAL_KHR) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkAcquireNextImageKHR_failed";
            return;
        }

        if (img_idx >= swapchain_images.size()) {
            acquire_semaphores[acq_idx].quarantined = true;
            lifecycle.recordQuarantinedSemaphore();
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.invalidateGeneration(true);
            fallback_reason = "swapchain_image_index_oob_fail_closed";
            return;
        }

        auto& img = swapchain_images[img_idx];
        img.lifecycle.onAcquired(lifecycle.surfaceGeneration());

        // Reacquisition can retire the presentation semaphore, but a
        // separate submitted present fence still needs its own signal
        // before reset. Never let a completed slot obscure that check.
        if (img.present_fence_submitted || !img.lifecycle.canReusePresentSemaphore()) {
            if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &img.present_fence, VK_TRUE, kFrameWaitTimeoutNs) != VK_SUCCESS) {
                    acquire_semaphores[acq_idx].quarantined = true;
                    lifecycle.recordQuarantinedSemaphore();
                    staging_ring.markGpuFenceSignaled(lease);
                    staging_ring.markPresentationReleased(lease);
                    lifecycle.invalidateGeneration(true);
                    fallback_reason = "present_fence_timeout_fail_closed";
                    return;
                }
                img.present_fence_submitted = false;
                img.lifecycle.onPresentFenceSignaled();
            }
            if (img.lifecycle.shouldWaitOnSubmitFence() && img.last_submit_fence != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &img.last_submit_fence, VK_TRUE, kFrameWaitTimeoutNs) != VK_SUCCESS) {
                    acquire_semaphores[acq_idx].quarantined = true;
                    lifecycle.recordQuarantinedSemaphore();
                    staging_ring.markGpuFenceSignaled(lease);
                    staging_ring.markPresentationReleased(lease);
                    lifecycle.invalidateGeneration(true);
                    fallback_reason = "image_submit_fence_timeout_fail_closed";
                    return;
                }
                img.lifecycle.onSubmitFenceSignaled();
                img.last_submit_fence = VK_NULL_HANDLE;
            }
            if (!img.lifecycle.canReusePresentSemaphore()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
                staging_ring.markGpuFenceSignaled(lease);
                staging_ring.markPresentationReleased(lease);
                fallback_reason = "present_semaphore_not_retired";
                return;
            }
        }

        // No mapped writes until both fences and the image are ready.
        // Refresh only when immediately available. Never abandon an
        // acquired image or replace an atlas/epoch across a lifecycle gate.
        {
            std::unique_lock<std::mutex> lock(mu, std::try_to_lock);
            if (lock.owns_lock()) {
                const bool changing = paused || shutdown_requested ||
                    detach_requested_seq > detach_completed_seq ||
                    has_pending_attach || has_pending_resize || has_pending_resume ||
                    has_pending_atlas || has_pending_ui_atlas ||
                    has_pending_scene_atlas || has_pending_surveyor_atlas;
                const auto delta = takeNewerFrame(frame, pending_frame, latest_epoch, changing);
                if (delta > 0) {
                    ++refreshed_frames;
                    refreshed_ns += delta;
                }
            }
        }
        const auto selected_ns = static_cast<uint64_t>(std::chrono::duration_cast<
            std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count());
        selected_age_us = selected_ns >= frame.enqueue_ns ?
            (selected_ns - frame.enqueue_ns) / 1000ULL : 0ULL;
        const auto t_bq0 = std::chrono::steady_clock::now();
        VistaLedger scene{};
        const uint32_t quad_count = buildQuadInstances(static_cast<QuadInstance*>(slot.instance_mapped),frame,
            std::min(slot.vista_capacity,device_vista),&scene);
        last_build_quads_us = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - t_bq0).count());
        last_quad_count = quad_count;
        last_bg_quads = static_cast<uint32_t>(frame.bg_quads.size());
        last_fg_quads = static_cast<uint32_t>(frame.fg_quads.size());

        if (vkResetFences(device, 1, &slot.in_flight) != VK_SUCCESS ||
            vkResetCommandBuffer(slot.cmd, 0) != VK_SUCCESS) {
            if (img.lifecycle.onAbortedBeforeSubmit()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkReset_failed";
            return;
        }
        img.lifecycle.onFenceReset();

        const auto t_rec0 = std::chrono::steady_clock::now();
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO, nullptr, VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT, nullptr};
        if (vkBeginCommandBuffer(slot.cmd, &bi) != VK_SUCCESS) {
            if (img.lifecycle.onAbortedBeforeSubmit()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkBeginCommandBuffer_failed";
            return;
        }

        if (gpu_ts_supported && gpu_ts_pool != VK_NULL_HANDLE) {
            vkCmdResetQueryPool(slot.cmd, gpu_ts_pool, slot_idx * 2u, 2u);
            vkCmdWriteTimestamp(slot.cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, gpu_ts_pool, slot_idx * 2u);
        }

        VkClearValue clear_val{};
        clear_val.color = {{0.06f, 0.04f, 0.12f, 1.0f}};
        VkRenderPassBeginInfo rpbi{};
        rpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
        rpbi.renderPass = render_pass;
        rpbi.framebuffer = img.framebuffer;
        rpbi.renderArea = {{0, 0}, swapchain_extent};
        rpbi.clearValueCount = 1;
        rpbi.pClearValues = &clear_val;
        vkCmdBeginRenderPass(slot.cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);

        vkCmdBindPipeline(slot.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
        vkCmdBindDescriptorSets(slot.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline_layout, 0, 1, &desc_set, 0, nullptr);

        VkViewport vp{0.0f, 0.0f, static_cast<float>(swapchain_extent.width), static_cast<float>(swapchain_extent.height), 0.0f, 1.0f};
        VkRect2D sc{{0, 0}, swapchain_extent};
        vkCmdSetViewport(slot.cmd, 0, 1, &vp);
        vkCmdSetScissor(slot.cmd, 0, 1, &sc);

        // Apply exact pre-rotation matrix matching caps.currentTransform!
        const PreRotationMatrix pm = preRotationFor(toSurfaceTransform(current_transform));
        const float time_secs = static_cast<float>((frame.enqueue_ns % 3600000000000ULL) * 1e-9);
        PushConstants pc{static_cast<float>(frame.view_w), static_cast<float>(frame.view_h), time_secs, 2.0f,
                         pm.m00, pm.m01, pm.m10, pm.m11};
        vkCmdPushConstants(slot.cmd, pipeline_layout, VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(pc), &pc);

        VkDeviceSize vb_offset = 0;
        vkCmdBindVertexBuffers(slot.cmd, 0, 1, &slot.instance_buf, &vb_offset);
        vkCmdDraw(slot.cmd, 6, quad_count, 0, 0);

        vkCmdEndRenderPass(slot.cmd);

        if (gpu_ts_supported && gpu_ts_pool != VK_NULL_HANDLE) {
            vkCmdWriteTimestamp(slot.cmd, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, gpu_ts_pool, slot_idx * 2u + 1u);
        }

        if (vkEndCommandBuffer(slot.cmd) != VK_SUCCESS) {
            if (img.lifecycle.onAbortedBeforeSubmit()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkEndCommandBuffer_failed";
            return;
        }
        last_record_us = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - t_rec0).count());

        const VkPipelineStageFlags wait_stage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        si.waitSemaphoreCount = 1;
        si.pWaitSemaphores = &acq_sem;
        si.pWaitDstStageMask = &wait_stage;
        si.commandBufferCount = 1;
        si.pCommandBuffers = &slot.cmd;
        si.signalSemaphoreCount = 1;
        si.pSignalSemaphores = &img.render_finished;

        const auto t_sub0 = std::chrono::steady_clock::now();
        if (vkQueueSubmit(queue, 1, &si, slot.in_flight) != VK_SUCCESS) {
            slot.submit_in_flight = false;
            slot.submit_failed_after_reset = true;
            if (img.lifecycle.onSubmitFailedAfterReset()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.invalidateGeneration(InvalidationReason::AmbiguousTimeout);
            lifecycle.invalidateGeneration(true);
            fallback_reason = "vkQueueSubmit_failed_fail_closed";
            return;
        }
        last_submit_us = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - t_sub0).count());
        slot.gpu_ts_written = (gpu_ts_supported && gpu_ts_pool != VK_NULL_HANDLE);

        img.lifecycle.onSubmitSucceeded();
        img.last_submit_fence = slot.in_flight;
        acquire_semaphores[acq_idx].in_flight_wait = true;
        slot.submit_in_flight = true;
        slot.submit_failed_after_reset = false;
        slot.acquire_sem_index = acq_idx;
        slot.active_lease = lease;
        slot.has_submitted = true;
        frame_cursor = (frame_cursor + 1) % kStagingSlotCount;

        VkSwapchainPresentFenceInfoEXT present_fence_info{};
        void* present_pnext = nullptr;
        if (use_present_fence && img.present_fence != VK_NULL_HANDLE) {
            if (vkResetFences(device, 1, &img.present_fence) == VK_SUCCESS) {
                present_fence_info.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_PRESENT_FENCE_INFO_EXT;
                present_fence_info.swapchainCount = 1;
                present_fence_info.pFences = &img.present_fence;
                present_pnext = &present_fence_info;
                img.present_fence_submitted = true;
            }
        }

        VkPresentInfoKHR pi{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
        VkPresentTimeGOOGLE time{};
        VkPresentTimesInfoGOOGLE times{};
        pi.pNext = present_pnext;
        if (past_times && timing_id!=UINT32_MAX) {
            time.presentID=++timing_id;
            // Zero desiredPresentTime preserves the application's existing pacing.
            times.sType=VK_STRUCTURE_TYPE_PRESENT_TIMES_INFO_GOOGLE;
            times.pNext=present_pnext;
            times.swapchainCount=1;
            times.pTimes=&time;
            pi.pNext=&times;
        }
        pi.waitSemaphoreCount = 1;
        pi.pWaitSemaphores = &img.render_finished;
        pi.swapchainCount = 1;
        pi.pSwapchains = &swapchain;
        pi.pImageIndices = &img_idx;

        const auto t_pres0 = std::chrono::steady_clock::now();
        VkResult pres = vkQueuePresentKHR(queue, &pi);
        last_present_us = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - t_pres0).count());
        img.lifecycle.onPresentSubmitted();
        if (pres == VK_SUCCESS) {
            // A duration belongs to the previously fenced slot. Never
            // attribute an older sample to a second successful present.
            last_gpu_pass_us.store(completed_gpu_us,std::memory_order_relaxed);
            scene.peak(last_ledger);
            scene.cpu=last_build_quads_us;
            scene.draws=1;
            for(const auto& active_slot:slots)scene.bytes+=active_slot.instance_bytes;
            last_ledger=scene;
            collectTimes();
            lifecycle.onPresentResult(PresentOutcome::Success, frame.epoch);
            if (lifecycle.hasFreshVulkanProof()) fallback_reason = "none";
        } else if (pres == VK_SUBOPTIMAL_KHR || pres == VK_ERROR_OUT_OF_DATE_KHR) {
            lifecycle.onPresentResult(
                pres == VK_SUBOPTIMAL_KHR ? PresentOutcome::Suboptimal : PresentOutcome::OutOfDate,
                frame.epoch);
            fallback_reason = pres == VK_SUBOPTIMAL_KHR
                ? "present_suboptimal_recreating"
                : "present_out_of_date_recreating";
            const uint64_t gen = lifecycle.beginGeneration();
            VkSwapchainKHR old_sw = VK_NULL_HANDLE;
            if (retireCurrentSwapchain(false, true, &old_sw) &&
                !lifecycle.retirementUncertain() &&
                createSwapchain(static_cast<int32_t>(swapchain_extent.width),
                                static_cast<int32_t>(swapchain_extent.height),
                                gen, old_sw)) {
                lifecycle.markSwapchainReady();
            }
        } else {
            lifecycle.onPresentResult(PresentOutcome::Error, frame.epoch);
            // Android can withdraw a layer during present. A lost surface is
            // never proof of completion. Only the specific presentation fence
            // supplied on this call can resolve this error. Retire the whole
            // generation now. Timeouts retain the existing quarantine path.
            if (pres == VK_ERROR_SURFACE_LOST_KHR && present_pnext && img.present_fence_submitted) {
                lifecycle.invalidateGeneration(false);
                if (retireCurrentSwapchain(true, false, nullptr)) {
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                    if (window) { ANativeWindow_release(window); window = nullptr; }
                    RIVER_AT("lost-surface-retired");
                    fallback_reason = "lost_surface_awaiting_attach";
                }
                return;
            }
            lifecycle.invalidateGeneration(true);
            RIVER_AT(pres == VK_ERROR_SURFACE_LOST_KHR ? "lost-surface" :
                     pres == VK_ERROR_DEVICE_LOST ? "lost-device" : "unknown-present",
                     static_cast<uint32_t>(pres));
            fallback_reason = "vkQueuePresentKHR_failed_fail_closed";
        }
    }

    void workerLoop(IdleCore& retiring) noexcept {
        // Release the outgoing device before opening the next one whenever
        // the platform permits. A cancelled worker must still drain its
        // shutdown message and release any pending ANativeWindow.
        const auto handoff = retirements().beforeStart(retirement, std::chrono::milliseconds(250));
        if (handoff == RendererRetirement::Result::deadline) {
            __android_log_print(ANDROID_LOG_WARN, "LUMEN", "Previous renderer still retiring after 250 ms");
        }
        PendingFrame local_frame{};
        for (;;) {
            bool do_shutdown = false;
            bool do_detach = false;
            uint64_t detach_seq = 0;
            bool do_attach = false;
            ANativeWindow* attach_win = nullptr;
            int32_t attach_w = 0, attach_h = 0;
            bool do_resize = false;
            int32_t resize_w = 0, resize_h = 0;
            bool do_resume = false;
            bool do_frame = false;
            bool is_paused = false;

            {
                std::unique_lock<std::mutex> lock(mu);
                cv.wait(lock, [this]() {
                    return shutdown_requested ||
                           has_pending_atlas ||
                           has_pending_surveyor_atlas ||
                           has_pending_ui_atlas ||
                           has_pending_scene_atlas ||
                           detach_requested_seq > detach_completed_seq ||
                           has_pending_attach ||
                           has_pending_resize ||
                           has_pending_resume ||
                           (pending_frame.valid && !paused);
                });
                while (lifecycle.requestEpoch() < latest_epoch) {
                    lifecycle.advanceRequestEpoch();
                    for(auto& slot:slots)slot.gpu_ts_written=false;
                    last_gpu_pass_us.store(-1,std::memory_order_relaxed);
                    last_ledger={};
                }
                if (has_pending_atlas) {
                    atlas_cpu = std::move(pending_atlas);
                    atlas_dirty = true;
                    has_pending_atlas = false;
                }
                if (has_pending_surveyor_atlas) {
                    surveyor_cpu = std::move(pending_surveyor_atlas);
                    surveyor_dirty = true;
                    has_pending_surveyor_atlas = false;
                }
                if (has_pending_ui_atlas) {
                    ui_cpu = std::move(pending_ui_atlas);
                    ui_dirty = true;
                    has_pending_ui_atlas = false;
                }
                if (has_pending_scene_atlas) {
                    scene_cpu = std::move(pending_scene_atlas);
                    scene_dirty = true;
                    has_pending_scene_atlas = false;
                }
                do_shutdown = shutdown_requested;
                if (detach_requested_seq > detach_completed_seq) {
                    do_detach = true;
                    detach_seq = detach_requested_seq;
                }
                if (has_pending_attach) {
                    do_attach = true;
                    attach_win = pending_attach_window;
                    pending_attach_window = nullptr;
                    attach_w = pending_attach_w;
                    attach_h = pending_attach_h;
                    has_pending_attach = false;
                }
                if (has_pending_resize) {
                    do_resize = true;
                    resize_w = pending_resize_w;
                    resize_h = pending_resize_h;
                    has_pending_resize = false;
                }
                if (has_pending_resume) {
                    do_resume = true;
                    has_pending_resume = false;
                }
                is_paused = paused;
                if (!is_paused && pending_frame.valid && !do_shutdown && !do_detach) {
                    std::swap(local_frame, pending_frame);
                    pending_frame.valid = false;
                    do_frame = true;
                }
            }

            reapQuarantinedGenerations();

            if (do_shutdown) {
                if (attach_win) ANativeWindow_release(attach_win);
                if (swapchain != VK_NULL_HANDLE) retireCurrentSwapchain(true, false, nullptr);
                RIVER_AT("before-device-close");
                destroyDeviceObjects(retiring);
                retirements().finish(retirement);
                RIVER_AT("after-device-close");
                publishStatus();
                std::lock_guard<std::mutex> lock(mu);
                detach_completed_seq = detach_requested_seq;
                cv_done.notify_all();
                return;
            }

            if (do_detach) {
                lifecycle.invalidateGeneration(false);
                if (swapchain != VK_NULL_HANDLE) retireCurrentSwapchain(true, false, nullptr);
                if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                }
                if (window) { ANativeWindow_release(window); window = nullptr; }
                if (!lifecycle.retirementUncertain()) fallback_reason = "surface_detached";
                publishStatus();
                { std::lock_guard<std::mutex> lock(mu); detach_completed_seq = detach_seq; }
                cv_done.notify_all();
                if (!do_attach) continue;
            }

            if (do_attach) {
                lifecycle.invalidateGeneration(false);
                if (swapchain != VK_NULL_HANDLE) retireCurrentSwapchain(true, false, nullptr);
                if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                }
                if (window) { ANativeWindow_release(window); window = nullptr; }

                if (lifecycle.retirementUncertain() || lifecycle.quarantineOverflow()) {
                    if (attach_win) ANativeWindow_release(attach_win);
                    fallback_reason = lifecycle.quarantineOverflow()
                        ? "quarantine_cap_exceeded_fail_closed"
                        : "retirement_uncertain_fail_closed";
                    publishStatus();
                    continue;
                }
                if (!ensureDevice()) {
                    if (attach_win) ANativeWindow_release(attach_win);
                    publishStatus();
                    continue;
                }
                window = attach_win;
                VkAndroidSurfaceCreateInfoKHR sci{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR, nullptr, 0, window};
                if (vkCreateAndroidSurfaceKHR(instance, &sci, nullptr, &surface) != VK_SUCCESS) {
                    fallback_reason = "vkCreateAndroidSurfaceKHR_failed";
                    ANativeWindow_release(window);
                    window = nullptr;
                    publishStatus();
                    continue;
                }
                VkBool32 supported = VK_FALSE;
                vkGetPhysicalDeviceSurfaceSupportKHR(phys_device, queue_family, surface, &supported);
                if (!supported) {
                    fallback_reason = "surface_present_unsupported";
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                    ANativeWindow_release(window);
                    window = nullptr;
                    publishStatus();
                    continue;
                }
                const uint64_t gen = lifecycle.beginGeneration();
                const auto size = requestedExtent(attach_w, attach_h, do_resize, resize_w, resize_h);
                if (createSwapchain(size.width, size.height, gen, VK_NULL_HANDLE)) {
                    lifecycle.markSwapchainReady();
                    fallback_reason = "awaiting_fresh_present_proof";
                }
                publishStatus();
                continue;
            }

            if (do_resume && surface != VK_NULL_HANDLE &&
                !lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow()) {
                const auto size = requestedExtent(static_cast<int32_t>(swapchain_extent.width),
                                                  static_cast<int32_t>(swapchain_extent.height),
                                                  do_resize, resize_w, resize_h);
                const int32_t rw = size.width;
                const int32_t rh = size.height;
                const uint64_t gen = lifecycle.beginGeneration();
                VkSwapchainKHR old_sw = VK_NULL_HANDLE;
                if (swapchain != VK_NULL_HANDLE) retireCurrentSwapchain(false, true, &old_sw);
                if (!lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow() &&
                    rw > 0 && rh > 0 && createSwapchain(rw, rh, gen, old_sw)) {
                    lifecycle.markSwapchainReady();
                    fallback_reason = "awaiting_fresh_present_proof_after_resume";
                }
                publishStatus();
                continue;
            }

            if (do_resize && surface != VK_NULL_HANDLE &&
                !lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow()) {
                const uint64_t gen = lifecycle.beginGeneration();
                VkSwapchainKHR old_sw = VK_NULL_HANDLE;
                if (swapchain != VK_NULL_HANDLE) retireCurrentSwapchain(false, true, &old_sw);
                if (!lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow() &&
                    createSwapchain(resize_w, resize_h, gen, old_sw)) {
                    lifecycle.markSwapchainReady();
                    fallback_reason = "awaiting_fresh_present_proof_after_resize";
                }
                publishStatus();
                continue;
            }

            if (do_frame && !is_paused) {
                workerRenderFrame(local_frame);
                publishStatus();
            }
        }
    }
};

DirectVulkanRenderer::DirectVulkanRenderer() noexcept
    : state_(std::make_shared<WorkerState>()) {}

DirectVulkanRenderer::~DirectVulkanRenderer() noexcept {
    beginRetirement();
}

void DirectVulkanRenderer::beginRetirement() noexcept {
    if (!state_) return;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return;
    if (state_->worker_started) WorkerState::retirements().begin(state_->retirement);
    state_->shutdown_requested = true;
    ++state_->latest_epoch;
    if (state_->pending_attach_window) {
        ANativeWindow_release(state_->pending_attach_window);
        state_->pending_attach_window = nullptr;
    }
    state_->has_pending_attach = false;
    state_->pending_frame.valid = false;
    state_->proven_active.store(false, std::memory_order_release);
    state_->cv.notify_all();
}

bool DirectVulkanRenderer::uploadTerrainAtlas(
    int32_t width,
    int32_t height,
    const uint8_t* rgba,
    int32_t byte_len) noexcept {
    if (!state_ || width <= 0 || height <= 0 || !rgba || byte_len <= 0) return false;
    const size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (static_cast<size_t>(byte_len) != expected) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->pending_atlas.width = width;
    state_->pending_atlas.height = height;
    state_->pending_atlas.rgba.assign(rgba, rgba + expected);
    state_->has_pending_atlas = true;
    state_->cv.notify_one();
    return true;
}

bool DirectVulkanRenderer::uploadSurveyorAtlas(
    int32_t width,
    int32_t height,
    const uint8_t* rgba,
    int32_t byte_len) noexcept {
    if (!state_ || width <= 0 || height <= 0 || !rgba || byte_len <= 0) return false;
    const size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (static_cast<size_t>(byte_len) != expected) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->pending_surveyor_atlas.width = width;
    state_->pending_surveyor_atlas.height = height;
    state_->pending_surveyor_atlas.rgba.assign(rgba, rgba + expected);
    state_->has_pending_surveyor_atlas = true;
    state_->cv.notify_one();
    return true;
}

bool DirectVulkanRenderer::uploadUiAtlas(
    int32_t width,
    int32_t height,
    const uint8_t* rgba,
    int32_t byte_len) noexcept {
    if (!state_ || width <= 0 || height <= 0 || !rgba || byte_len <= 0) return false;
    const size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (static_cast<size_t>(byte_len) != expected) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->pending_ui_atlas.width = width;
    state_->pending_ui_atlas.height = height;
    state_->pending_ui_atlas.rgba.assign(rgba, rgba + expected);
    state_->has_pending_ui_atlas = true;
    state_->cv.notify_one();
    return true;
}

bool DirectVulkanRenderer::uploadSceneAtlas(
    const uint8_t* rgba,
    int32_t byte_len) noexcept {
    constexpr int width = 512, height = 512;
    if (!state_ || !rgba) return false;
    const size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (static_cast<size_t>(byte_len) != expected) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->pending_scene_atlas.width = width;
    state_->pending_scene_atlas.height = height;
    state_->pending_scene_atlas.rgba.assign(rgba, rgba + expected);
    state_->has_pending_scene_atlas = true;
    state_->cv.notify_one();
    return true;
}

bool DirectVulkanRenderer::attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept {
    if (!state_ || !window || width <= 0 || height <= 0) return false;
    ANativeWindow_acquire(window);
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) { ANativeWindow_release(window); return false; }
    state_->ensureWorkerStarted();
    if (state_->pending_attach_window) ANativeWindow_release(state_->pending_attach_window);
    state_->pending_attach_window = window;
    state_->pending_attach_w = width;
    state_->pending_attach_h = height;
    state_->pending_attach_epoch = ++state_->latest_epoch;
    state_->has_pending_attach = true;
    state_->has_pending_resize = false;
    state_->pending_frame.valid = false;
    state_->cached_terrain_valid = false;
    state_->cached_light_valid = false;
    state_->cached_cols = 0;
    state_->cached_rows = 0;
    state_->proven_active.store(false, std::memory_order_release);
    state_->cv.notify_all();
    return true;
}

bool DirectVulkanRenderer::resize(int32_t width, int32_t height) noexcept {
    if (!state_ || width <= 0 || height <= 0) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->ensureWorkerStarted();
    state_->pending_resize_w = width;
    state_->pending_resize_h = height;
    state_->pending_resize_epoch = ++state_->latest_epoch;
    state_->has_pending_resize = true;
    state_->pending_frame.valid = false;
    state_->proven_active.store(false, std::memory_order_release);
    state_->cv.notify_all();
    return true;
}

void DirectVulkanRenderer::setPaused(bool paused) noexcept {
    if (!state_) return;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return;
    const bool was_paused = state_->paused;
    state_->paused = paused;
    if (paused) {
        ++state_->latest_epoch;
        state_->pending_frame.valid = false;
        state_->proven_active.store(false, std::memory_order_release);
    } else if (was_paused) {
        state_->pending_resume_epoch = ++state_->latest_epoch;
        state_->has_pending_resume = true;
        state_->proven_active.store(false, std::memory_order_release);
    }
    state_->cv.notify_all();
}

void DirectVulkanRenderer::detachSurface() noexcept {
    if (!state_) return;
    std::unique_lock<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return;
    state_->detach_epoch = ++state_->latest_epoch;
    if (state_->pending_attach_window) {
        ANativeWindow_release(state_->pending_attach_window);
        state_->pending_attach_window = nullptr;
    }
    state_->has_pending_attach = false;
    state_->has_pending_resize = false;
    state_->pending_frame.valid = false;
    state_->cached_terrain_valid = false;
    state_->cached_light_valid = false;
    state_->cached_cols = 0;
    state_->cached_rows = 0;
    state_->proven_active.store(false, std::memory_order_release);
    state_->swapchain_ready.store(false, std::memory_order_release);
    if (!state_->worker_started) return;
    const uint64_t target_seq = ++state_->detach_requested_seq;
    state_->cv.notify_all();
    state_->cv_done.wait_for(lock, std::chrono::milliseconds(kDetachAckTimeoutMs), [this, target_seq]() {
        return state_->detach_completed_seq >= target_seq || state_->shutdown_requested;
    });
}

DirectVulkanRenderer::CachedLayers DirectVulkanRenderer::cachedLayers(
        int32_t cols, int32_t rows) const noexcept {
    if (!state_ || cols <= 0 || rows <= 0 || cols > kMaxColsRows || rows > kMaxColsRows) return {};
    const size_t needed = static_cast<size_t>(cols) * static_cast<size_t>(rows);
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->cached_cols != cols || state_->cached_rows != rows) return {};
    return { state_->cached_terrain_valid && state_->cached_terrain_ids.size() == needed,
             state_->cached_light_valid && state_->cached_light_levels.size() == needed };
}

bool DirectVulkanRenderer::renderFrame(
    int32_t cols,
    int32_t rows,
    const int16_t* terrain_ids,
    int32_t id_count,
    const uint8_t* light_levels,
    int32_t light_count,
    float origin_x,
    float origin_y,
    float tile_pitch_px,
    int32_t view_w,
    int32_t view_h,
    int32_t sky_top_argb,
    int32_t sky_horizon_argb,
    float daylight,
    const float* bg_quad_floats,
    const int32_t* bg_quad_flags,
    int32_t bg_quad_count,
    const float* fg_quad_floats,
    const int32_t* fg_quad_flags,
    int32_t fg_quad_count,
    bool terrain_dirty,
    bool lights_dirty) noexcept {
    if (!state_ || cols <= 0 || rows <= 0 || cols > kMaxColsRows || rows > kMaxColsRows ||
        view_w <= 0 || view_h <= 0 || tile_pitch_px <= 0.0f) {
        return false;
    }
    const int32_t needed = cols * rows;
    if (needed <= 0 || needed > kMaxTiles) return false;
    if (terrain_ids && id_count < needed) return false;
    if (light_levels && light_count < needed) return false;
    {
        std::lock_guard<std::mutex> lock(state_->mu);
        if (state_->shutdown_requested || state_->paused) return false;
        const bool dims_changed = (state_->cached_cols != cols || state_->cached_rows != rows);
        if (dims_changed) {
            state_->cached_terrain_valid = false;
            state_->cached_light_valid = false;
            state_->cached_cols = cols;
            state_->cached_rows = rows;
        }
        const size_t needed_sz = static_cast<size_t>(needed);
        if (terrain_ids && (terrain_dirty || !state_->cached_terrain_valid)) {
            if (state_->cached_terrain_ids.size() != needed_sz) state_->cached_terrain_ids.resize(needed_sz);
            std::memcpy(state_->cached_terrain_ids.data(), terrain_ids, needed_sz * sizeof(int16_t));
            state_->cached_terrain_valid = true;
        }
        if (light_levels && (lights_dirty || !state_->cached_light_valid)) {
            if (state_->cached_light_levels.size() != needed_sz) state_->cached_light_levels.resize(needed_sz);
            std::memcpy(state_->cached_light_levels.data(), light_levels, needed_sz);
            state_->cached_light_valid = true;
        }
        if (!state_->cached_terrain_valid || !state_->cached_light_valid) {
            return false;
        }
        auto& pf = state_->pending_frame;
        if (pf.valid) {
            state_->worker_coalesces.fetch_add(1, std::memory_order_relaxed);
        }
        if (pf.terrain_ids.size() != needed_sz) pf.terrain_ids.resize(needed_sz);
        if (pf.light_levels.size() != needed_sz) pf.light_levels.resize(needed_sz);
        std::memcpy(pf.terrain_ids.data(), state_->cached_terrain_ids.data(), needed_sz * sizeof(int16_t));
        std::memcpy(pf.light_levels.data(), state_->cached_light_levels.data(), needed_sz);
        pf.bg_quads.clear();
        if (bg_quad_floats && bg_quad_flags && bg_quad_count > 0) {
            const int32_t clamped = std::min<int32_t>(bg_quad_count, static_cast<int32_t>(kMaxOverlayQuads));
            pf.bg_quads.resize(static_cast<size_t>(clamped));
            for (int32_t i = 0; i < clamped; ++i) {
                const float* f = bg_quad_floats + static_cast<size_t>(i) * 16u;
                pf.bg_quads[static_cast<size_t>(i)] = QuadInstance{
                    f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7],
                    f[8], f[9], f[10], f[11], f[12], f[13], f[14], f[15],
                    static_cast<uint32_t>(bg_quad_flags[i])};
            }
        }
        pf.fg_quads.clear();
        if (fg_quad_floats && fg_quad_flags && fg_quad_count > 0) {
            const uint32_t incoming = static_cast<uint32_t>(fg_quad_count);
            // Reuse the pending/worker buffers. Read JNI data only while the caller
            // owns it and copy each admitted slice once, in original painter order.
            pf.fg_quads.reserve(std::min(incoming, kTotalOverlayQuadBudget));
            const OverlayBudgetStats st = forEachAdmittedOverlay(
                fg_quad_flags, incoming, [&](uint32_t i, uint32_t texture) {
                    const float* f = fg_quad_floats + static_cast<size_t>(i) * 16u;
                    pf.fg_quads.push_back(QuadInstance{
                        f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7],
                        f[8], f[9], f[10], f[11], f[12], f[13], f[14], f[15], texture});
                });
            state_->dropped_cosmetic_quads.fetch_add(st.cosmetic_dropped, std::memory_order_relaxed);
            state_->dropped_critical_quads.fetch_add(st.critical_dropped, std::memory_order_relaxed);
        }
        pf.cols = cols;
        pf.rows = rows;
        pf.origin_x = origin_x;
        pf.origin_y = origin_y;
        pf.tile_pitch_px = tile_pitch_px;
        pf.view_w = view_w;
        pf.view_h = view_h;
        pf.sky_top_argb = sky_top_argb;
        pf.sky_horizon_argb = sky_horizon_argb;
        pf.daylight = daylight;
        pf.enqueue_ns = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::nanoseconds>(
                std::chrono::steady_clock::now().time_since_epoch()).count());
        pf.epoch = state_->latest_epoch;
        pf.valid = true;
        state_->cv.notify_one();
    }
    return state_->proven_active.load(std::memory_order_acquire);
}

bool DirectVulkanRenderer::isActive() const noexcept {
    return state_ && state_->proven_active.load(std::memory_order_acquire);
}

bool DirectVulkanRenderer::hasSwapchain() const noexcept {
    return state_ && state_->swapchain_ready.load(std::memory_order_acquire);
}

uint64_t DirectVulkanRenderer::framesPresented() const noexcept {
    return state_ ? state_->frames_presented.load(std::memory_order_relaxed) : 0;
}

uint64_t DirectVulkanRenderer::swapchainRecreations() const noexcept {
    return state_ ? state_->swapchain_recreations.load(std::memory_order_relaxed) : 0;
}

void DirectVulkanRenderer::proofSnapshot(uint64_t out[4], int64_t* costs) const noexcept {
    if (!out) return;
    if (!state_) {
        PresentedCosts{}.copy(costs, false);
        out[0] = out[1] = out[2] = out[3] = 0;
        return;
    }
    std::lock_guard<std::mutex> lock(state_->mu);
    const bool proven = state_->proven_active.load(std::memory_order_acquire) &&
                        state_->proven_epoch.load(std::memory_order_acquire) == state_->latest_epoch &&
                        !state_->paused && !state_->shutdown_requested;
    state_->cached_costs.copy(costs, proven && state_->cached_backend_epoch == state_->latest_epoch);
    out[0] = proven ? 1u : 0u;
    out[1] = state_->latest_epoch;
    out[2] = proven ? state_->proven_generation.load(std::memory_order_acquire) : 0u;
    out[3] = state_->frames_presented.load(std::memory_order_relaxed);
}

int64_t DirectVulkanRenderer::lastGpuPassUs() const noexcept {
    return state_ ? state_->last_gpu_pass_us.load(std::memory_order_relaxed) : -1;
}

std::string DirectVulkanRenderer::backendInfoJson() const {
    if (!state_) return "{\"active_backend\":\"UNINITIALIZED\"}";
    std::unique_lock<std::mutex> lock(state_->mu);
    if (state_->cached_backend_epoch != state_->latest_epoch) {
        return "{\"active_backend\":\"SURFACE_UNAVAILABLE\",\"proven_direct_vulkan\":false,"
               "\"display_timing_fps\":\"unmeasured\",\"fallback_reason\":\"surface_epoch_pending\"}";
    }
    auto json=state_->cached_backend_json;
    const auto scene=state_->cached_ledger;
    const auto times=state_->published_times;
    const auto available=state_->timings_available;
    const auto peak=state_->published_query_peak;
    const auto errors=state_->published_time_errors;
    lock.unlock();
    const auto r=times.report();
    if (!json.empty() && json.back()=='}') {
        json.pop_back();
        scene.append(json);
        char extra[512];
        std::snprintf(extra,sizeof(extra),
          ",\"display_intervals\":{\"source\":\"%s\",\"samples\":%u,\"median_us\":%u,"
          "\"p95_us\":%u,\"p99_us\":%u,\"worst_us\":%llu,\"missing_ids\":%llu,"
          "\"invalid\":%llu,\"query_peak_us\":%llu,\"query_errors\":%u}}",
          available ? "VK_GOOGLE_display_timing" : "unavailable",r.n,r.median,r.p95,r.p99,
          static_cast<unsigned long long>(times.worst_us),static_cast<unsigned long long>(times.missing_ids),
          static_cast<unsigned long long>(times.invalid),static_cast<unsigned long long>(peak),errors);
        json+=extra;
    }
    return json;
}

} // namespace eidolith::lumen
