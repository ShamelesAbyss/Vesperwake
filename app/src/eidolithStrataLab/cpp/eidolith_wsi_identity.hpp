// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <vulkan/vulkan.h>
#include <array>
#include <cstddef>
#include <cstdint>
#include <string_view>

namespace eidolith::strata::identity {
// Test-only numeric allowlist. Never export whole Vulkan structs, UUIDs,
// build fingerprints, platform strings, labels, GPU names or serial numbers.
struct WsiIdentity {
    std::uint32_t apiVersion, driverVersion, vendorId, deviceId, deviceType;
    std::uint32_t driverId; // 0 if the driver-properties query was unavailable.
    std::uint32_t queueFamily, surfaceFormat, colorSpace, width, height;
};

inline constexpr std::string_view prefix="vkws1:";
inline constexpr std::size_t wordCount=11, wordDigits=8;
inline constexpr auto tokenSize=prefix.size()+wordCount*wordDigits;
static_assert(tokenSize==94,"must fit the pacing context's 96-character identifier");
using Token=std::array<char,tokenSize+1>;
using Words=std::array<std::uint32_t,wordCount>;

inline constexpr auto fields(const WsiIdentity& v) noexcept -> Words {
    return {v.apiVersion,v.driverVersion,v.vendorId,v.deviceId,v.deviceType,
            v.driverId,v.queueFamily,v.surfaceFormat,v.colorSpace,v.width,v.height};
}

// Call with properties of the device actually selected for this live session,
// after selecting the final queue/format/extent (not an OS or harness label).
inline constexpr auto selected(const VkPhysicalDeviceProperties& gpu,
                               const VkPhysicalDeviceDriverProperties* driver,
                               std::uint32_t queueFamily,VkSurfaceFormatKHR surface,
                               VkExtent2D extent) noexcept -> WsiIdentity {
    const auto driverId=driver && driver->sType==VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES
        ? static_cast<std::uint32_t>(driver->driverID) : 0u;
    return {gpu.apiVersion,gpu.driverVersion,gpu.vendorID,gpu.deviceID,
            static_cast<std::uint32_t>(gpu.deviceType),driverId,queueFamily,
            static_cast<std::uint32_t>(surface.format),
            static_cast<std::uint32_t>(surface.colorSpace),extent.width,extent.height};
}

// The same accepted format, queue-index and extent envelope as the Strata lab.
// driverVersion is opaque vendor data, not a Vulkan API version.
inline constexpr bool valid(const WsiIdentity& v) noexcept {
    return VK_API_VERSION_VARIANT(v.apiVersion)==0 && VK_API_VERSION_MAJOR(v.apiVersion)>0 &&
        v.deviceType<=VK_PHYSICAL_DEVICE_TYPE_CPU && v.driverId<0x7fff'ffffu &&
        v.queueFamily<64 && v.colorSpace==VK_COLOR_SPACE_SRGB_NONLINEAR_KHR &&
        (v.surfaceFormat==VK_FORMAT_R8G8B8A8_UNORM || v.surfaceFormat==VK_FORMAT_B8G8R8A8_UNORM) &&
        v.width>0 && v.height>0 && v.width<=8192 && v.height<=8192 &&
        std::uint64_t{v.width}*v.height<=16'777'216;
}

// Exactly 94 ASCII characters plus a NUL; no platform string enters this ABI.
// On failure, return false without modifying the caller's output.
[[nodiscard]] inline bool encode(const WsiIdentity& value,Token& out) noexcept {
    if (!valid(value)) return false;
    Token buffer{};
    for (std::size_t i=0;i<prefix.size();++i) buffer[i]=prefix[i];
    std::size_t i=prefix.size();
    for (auto field:fields(value))
        for (int shift=28;shift>=0;shift-=4) buffer[i++]="0123456789abcdef"[(field>>shift)&15u];
    out=buffer;
    return true;
}

[[nodiscard]] inline bool decode(std::string_view wire,WsiIdentity& out) noexcept {
    if (wire.size()!=tokenSize || wire.substr(0,prefix.size())!=prefix) return false;
    Words recovered{};
    std::size_t offset=prefix.size();
    for (auto& word:recovered) {
        for (std::size_t i=0;i<wordDigits;++i) {
            const char ch=wire[offset++];
            if (ch>='0' && ch<='9') word=(word<<4) | static_cast<unsigned>(ch-'0');
            else if (ch>='a' && ch<='f') word=(word<<4) | static_cast<unsigned>(ch-'a'+10);
            else return false;
        }
    }
    const WsiIdentity value{recovered[0],recovered[1],recovered[2],recovered[3],recovered[4],
        recovered[5],recovered[6],recovered[7],recovered[8],recovered[9],recovered[10]};
    if (!valid(value)) return false;
    out=value;
    return true;
}

enum class Binding { matched, invalidMetadata, extentMismatch, nativeMismatch };

// Matching is only exact metadata binding, not cryptographic attestation.
// Reject human-readable labels, altered/partial tokens and an incorrect
// outer trace extent. No prefix, substring or device-name match is accepted.
[[nodiscard]] inline Binding bind(std::string_view recorded,VkExtent2D traceExtent,
                                  const WsiIdentity& native) noexcept {
    WsiIdentity supplied{};
    if (!valid(native) || !decode(recorded,supplied)) return Binding::invalidMetadata;
    if (traceExtent.width!=native.width || traceExtent.height!=native.height ||
        traceExtent.width!=supplied.width || traceExtent.height!=supplied.height)
        return Binding::extentMismatch;
    return fields(supplied)==fields(native) ? Binding::matched : Binding::nativeMismatch;
}

enum class CaptureOrigin { unknown, host, emulator, independentlyVerifiedHardware };
enum class PhysicalGate { eligibleMetadata, unbound, originNotVerified, notHardware, driverUnknown };

// This checks eligibility of the metadata, never readiness of the game, and
// cannot identify a Fold or certify the asserted capture origin. The origin
// must be established independently from the native Vulkan tuple.
[[nodiscard]] inline PhysicalGate physicalGate(std::string_view recorded,VkExtent2D traceExtent,
                                                const WsiIdentity& native,CaptureOrigin origin) noexcept {
    if (bind(recorded,traceExtent,native)!=Binding::matched) return PhysicalGate::unbound;
    if (origin!=CaptureOrigin::independentlyVerifiedHardware) return PhysicalGate::originNotVerified;
    if ((native.deviceType!=VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU &&
         native.deviceType!=VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) ||
        native.driverId==VK_DRIVER_ID_GOOGLE_SWIFTSHADER ||
        native.driverId==VK_DRIVER_ID_MESA_LLVMPIPE || native.driverId==VK_DRIVER_ID_MESA_VENUS)
        return PhysicalGate::notHardware;
    if (!native.driverId || !native.driverVersion || !native.deviceId || !native.vendorId)
        return PhysicalGate::driverUnknown;
    return PhysicalGate::eligibleMetadata;
}
}
