// SPDX-License-Identifier: Apache-2.0
#include "eidolith_wsi_identity.hpp"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

using namespace eidolith::strata::identity;

namespace {
void expect(bool yes,const char* reason) {
    if (!yes) {
        std::fprintf(stderr,"%s\n",reason);
        std::exit(1);
    }
}
std::string wire(const WsiIdentity& id) {
    Token result{};
    expect(encode(id,result),"valid selected identity rejected");
    expect(result.back()=='\0',"wire token missing terminator");
    return {result.data(),tokenSize};
}
}

int main() {
    // Synthetic values only, not a driver or device claim.
    VkPhysicalDeviceProperties properties{};
    properties.apiVersion=VK_MAKE_API_VERSION(0,1,3,19);
    properties.driverVersion=0xffe0'ac41;
    properties.vendorID=0x1234;
    properties.deviceID=0x2345'6789;
    properties.deviceType=VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU;
    const VkExtent2D size{1080,2160};
    const VkSurfaceFormatKHR format{VK_FORMAT_R8G8B8A8_UNORM,VK_COLOR_SPACE_SRGB_NONLINEAR_KHR};
    VkPhysicalDeviceDriverProperties driver{};
    driver.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES;
    driver.driverID=VK_DRIVER_ID_IMAGINATION_PROPRIETARY;
    const auto native=selected(properties,&driver,3,format,size);
    const auto token=wire(native);
    expect(token=="vkws1:00403013ffe0ac41000012342345678900000001000000070000000300000025000000000000043800000870",
           "versioned token order or raw value changed");
    WsiIdentity unpacked{};
    expect(decode(token,unpacked) && fields(unpacked)==fields(native),"exact raw roundtrip failed");
    expect(bind(token,size,native)==Binding::matched,"matching native token did not bind");
    std::strcpy(properties.deviceName,"Never export this driver-reported string");
    std::memset(properties.pipelineCacheUUID,0xee,sizeof(properties.pipelineCacheUUID));
    expect(wire(selected(properties,&driver,3,format,size))==token,
           "private or arbitrary Vulkan property affected identity");

    auto changed=native;
    ++changed.queueFamily;
    expect(bind(token,size,changed)==Binding::nativeMismatch,"queue mismatch accepted");
    changed=native;
    changed.surfaceFormat=VK_FORMAT_B8G8R8A8_UNORM;
    expect(bind(token,size,changed)==Binding::nativeMismatch,"surface format mismatch accepted");
    changed=native;
    changed.driverVersion^=0x1000;
    expect(bind(token,size,changed)==Binding::nativeMismatch,"raw driver version mismatch accepted");
    changed=native;
    changed.driverId=VK_DRIVER_ID_QUALCOMM_PROPRIETARY;
    expect(bind(token,size,changed)==Binding::nativeMismatch,"driver implementation mismatch accepted");
    changed=native;
    --changed.width;
    expect(bind(token,size,changed)==Binding::extentMismatch,"native resize did not invalidate token");
    expect(bind(token,{1081,2160},native)==Binding::extentMismatch,"outer trace extent mismatch accepted");

    const auto malformed=[&](std::string attempt) {
        auto unchanged=native;
        expect(!decode(attempt,unchanged) && fields(unchanged)==fields(native),"malformed data modified output");
        expect(bind(attempt,size,native)==Binding::invalidMetadata,"untrusted metadata did not fail closed");
    };
    malformed("Tensor G5 Pixel 10 Pro Fold");
    malformed(token.substr(0,token.size()-1));
    malformed(token+"0");
    auto bad=token; bad[4]='2'; malformed(bad);
    bad=token; bad[15]='A'; malformed(bad);
    bad=token; bad[80]='\0'; malformed(bad);
    bad=token; bad.replace(prefix.size()+8*6,8,"00000040"); malformed(bad);
    bad=token; bad.replace(prefix.size()+8*8,8,"00000001"); malformed(bad);
    bad=token; bad.replace(prefix.size()+8*9,8,"00004001"); malformed(bad);
    Token poisoned{};
    poisoned.fill('!');
    const auto untouched=poisoned;
    changed=native;
    changed.width=8192; changed.height=8192;
    expect(!encode(changed,poisoned) && poisoned==untouched,"oversized extent wrote metadata");
    changed=native; changed.apiVersion=VK_MAKE_API_VERSION(1,1,0,0);
    expect(!encode(changed,poisoned) && poisoned==untouched,"non-Vulkan-API variant written");

    using Origin=CaptureOrigin;
    using Gate=PhysicalGate;
    for (auto origin:{Origin::unknown,Origin::host,Origin::emulator})
        expect(physicalGate(token,size,native,origin)==Gate::originNotVerified,"GPU tuple invented hardware provenance");
    expect(physicalGate(token,size,native,Origin::independentlyVerifiedHardware)==Gate::eligibleMetadata,
           "bound allowlisted identity rejected with separately verified origin");
    for (std::uint32_t id:{VK_DRIVER_ID_GOOGLE_SWIFTSHADER,VK_DRIVER_ID_MESA_LLVMPIPE,VK_DRIVER_ID_MESA_VENUS}) {
        changed=native; changed.driverId=id;
        expect(physicalGate(wire(changed),size,changed,Origin::independentlyVerifiedHardware)==Gate::notHardware,
               "known software/virtual driver accepted under injected hardware assertion");
    }
    changed=native; changed.deviceType=VK_PHYSICAL_DEVICE_TYPE_CPU;
    expect(physicalGate(wire(changed),size,changed,Origin::independentlyVerifiedHardware)==Gate::notHardware,
           "CPU Vulkan accepted as hardware GPU");
    changed=selected(properties,nullptr,3,format,size);
    expect(!changed.driverId && selected(properties,&driver,3,format,size).driverId==7,
           "optional native driver-properties presence was not recorded");
    auto unrelated=driver; unrelated.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
    expect(!selected(properties,&unrelated,3,format,size).driverId,
           "uninitialized/mistagged driver properties were treated as measured");
    expect(bind(wire(changed),size,changed)==Binding::matched &&
           physicalGate(wire(changed),size,changed,Origin::independentlyVerifiedHardware)==Gate::driverUnknown,
           "unavailable driver-properties query must parse but not qualify physical metadata");
    expect(physicalGate("my physical device",size,native,Origin::independentlyVerifiedHardware)==Gate::unbound,
           "injecting a label substituted for selected driver identity");
    std::puts("EIDOLITH_WSI_IDENTITY_HOST_PASS: numeric binding, privacy, fail-closed metadata and provenance");
}
