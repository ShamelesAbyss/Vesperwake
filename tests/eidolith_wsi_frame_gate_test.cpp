// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_wsi_frame_gate.hpp"
#include <array>
#include <cassert>
#include <cstdio>

int main() {
    using namespace eidolith::wsi;
    constexpr std::array outcomes = {VK_SUCCESS,VK_SUBOPTIMAL_KHR,VK_TIMEOUT,VK_NOT_READY,
        VK_ERROR_OUT_OF_DATE_KHR,VK_ERROR_SURFACE_LOST_KHR,VK_ERROR_DEVICE_LOST,
        VK_ERROR_OUT_OF_HOST_MEMORY,VK_INCOMPLETE,VK_ERROR_INITIALIZATION_FAILED};
    unsigned admitted=0;
    for(const auto a:outcomes) {
        const auto phase=acquired(a);
        assert((phase==Acquire::acquired)==(a==VK_SUCCESS || a==VK_SUBOPTIMAL_KHR));
        assert((phase==Acquire::retry)==(a==VK_TIMEOUT || a==VK_NOT_READY));
        assert((phase==Acquire::replace_surface)==(a==VK_ERROR_OUT_OF_DATE_KHR || a==VK_ERROR_SURFACE_LOST_KHR));
        for(const auto p:outcomes) {
            const auto decision=presented(a,p);
            for(const auto f:outcomes) {
                const bool actual=publishEvidence(decision,f);
                assert(actual==(a==VK_SUCCESS && p==VK_SUCCESS && f==VK_SUCCESS));
                admitted+=actual;
            }
        }
    }
    assert(admitted==1);
    assert(presented(VK_SUCCESS,VK_ERROR_SURFACE_LOST_KHR)==Present::replace_surface);
    assert(presented(VK_SUBOPTIMAL_KHR,VK_SUCCESS)==Present::suboptimal);
    assert(presented(VK_TIMEOUT,VK_SUCCESS)==Present::fault);
    std::puts("EIDOLITH_WSI_FRAME_GATE_PASS: 1000 Vulkan-status combinations (host policy only)");
}
