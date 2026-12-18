// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <vulkan/vulkan.h>
namespace eidolith::wsi {
enum class Acquire { acquired, retry, replace_surface, fault };
enum class Present { stable, suboptimal, replace_surface, fault };

constexpr Acquire acquired(VkResult result) {
    switch(result) {
        case VK_SUCCESS:
        case VK_SUBOPTIMAL_KHR: return Acquire::acquired;
        case VK_NOT_READY:
        case VK_TIMEOUT: return Acquire::retry;
        case VK_ERROR_OUT_OF_DATE_KHR:
        case VK_ERROR_SURFACE_LOST_KHR: return Acquire::replace_surface;
        default: return Acquire::fault;
    }
}

// Call only after an accepted acquire. A suboptimal acquisition is processed
// through an ordinary present, but it can never qualify proof or timing.
constexpr Present presented(VkResult acquire, VkResult present) {
    if(acquired(acquire)!=Acquire::acquired) return Present::fault;
    switch(present) {
        case VK_SUCCESS: return acquire==VK_SUCCESS ? Present::stable : Present::suboptimal;
        case VK_SUBOPTIMAL_KHR: return Present::suboptimal;
        case VK_ERROR_OUT_OF_DATE_KHR:
        case VK_ERROR_SURFACE_LOST_KHR: return Present::replace_surface;
        default: return Present::fault;
    }
}

constexpr bool publishEvidence(Present present,VkResult renderFence) {
    return present==Present::stable && renderFence==VK_SUCCESS;
}
}
