// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

namespace eidolith_wide_upload {
struct Words {
    std::uint32_t* values{};
    std::size_t count{};
    explicit operator bool() const noexcept { return values != nullptr; }
    std::uint32_t* data() const noexcept { return values; }
    std::size_t size() const noexcept { return count; }
    const std::uint32_t& operator[](std::size_t index) const noexcept { return values[index]; }
};

// Host copy storage only. This object never owns a surface, Vulkan handle or
// GPU-visible memory. JNI overwrites the whole logical view before reading it.
template <std::size_t MaxBytes>
class Scratch {
    std::unique_ptr<std::uint32_t[]> words_;
    std::size_t capacity_{};

public:
    // Use only for a generated, build-pinned shader. The template bound must be
    // sizeof(that shader), not a generic public-JNI allowance.
    Words stagePinnedShader(std::size_t bytes) {
        static_assert(MaxBytes>=5*sizeof(std::uint32_t) && MaxBytes%sizeof(std::uint32_t)==0);
        return bytes==MaxBytes ? stage(bytes) : Words{};
    }

    Words stage(std::size_t bytes) {
        if (!bytes || bytes > MaxBytes || bytes % sizeof(std::uint32_t)) return {};
        const auto wanted = bytes / sizeof(std::uint32_t);
        if (wanted > capacity_) {
            // Grow exactly to the validated high-water size. JNI fills every
            // returned word; value-initialization would copy/clear twice.
            words_.reset(new std::uint32_t[wanted]);
            capacity_ = wanted;
        }
        return {words_.get(), wanted};
    }
};
} // namespace eidolith_wide_upload
