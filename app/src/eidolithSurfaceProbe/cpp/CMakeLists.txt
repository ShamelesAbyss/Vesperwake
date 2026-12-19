# SPDX-License-Identifier: Apache-2.0
cmake_minimum_required(VERSION 3.22.1)
project(eidolith_surface_pair_probe LANGUAGES CXX)

if(NOT ANDROID OR NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
  message(FATAL_ERROR "Surface pair JNI requires an isolated Android Debug build")
endif()

# The game has minSdk 26; the explicitly selected Activity enforces API34+ at
# runtime, while JNI checks presence of the newer buffer identity symbol.
get_filename_component(repo "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
set(shader "${repo}/shaders/eidolith_atlas_crop.comp")
set(spirv "${repo}/shaders/eidolith_atlas_crop.vulkan11.spv")
file(SHA256 "${shader}" shader_sha)
file(SHA256 "${spirv}" spirv_sha)
if(NOT shader_sha STREQUAL "8814d60df903eb0d07d8401391f7801ec22727efa13272f6b0817edf0bc3af63" OR
   NOT spirv_sha STREQUAL "255b58cefbb46e2e0c9991ca42eaa891c7e45c6c6baa00dddb62822c3b1f69ca")
  message(FATAL_ERROR "EIDOLITH canonical shader source/SPIR-V pair does not match the reviewed fixture")
endif()
file(READ "${spirv}" spirv_hex HEX)
string(REGEX REPLACE "(..)(..)(..)(..)" "0x\\4\\3\\2\\1u,\n" spirv_words "${spirv_hex}")
file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/eidolith_surface_canonical_spirv.hpp"
  "#pragma once\n#include <cstdint>\nnamespace eidolith::ahb::pair_bridge {\n"
  "inline constexpr std::uint32_t canonicalSpirv[]={\n${spirv_words}};\n}\n")

add_library(eidolith_surface_pair_probe SHARED
  eidolith_ahb_pair_bridge_jni.cpp eidolith_ahb_pair_pinned_factory.cpp)
target_include_directories(eidolith_surface_pair_probe PRIVATE
  "../../main/cpp" "${CMAKE_CURRENT_BINARY_DIR}")
target_compile_definitions(eidolith_surface_pair_probe PRIVATE VESPER_EIDOLITH_SURFACE_PAIR_PINNED=1)
target_compile_features(eidolith_surface_pair_probe PRIVATE cxx_std_17)
target_compile_options(eidolith_surface_pair_probe PRIVATE -Wall -Wextra -Werror
  -Wno-missing-field-initializers -fvisibility=hidden)
target_link_options(eidolith_surface_pair_probe PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(eidolith_surface_pair_probe PRIVATE android vulkan dl)
