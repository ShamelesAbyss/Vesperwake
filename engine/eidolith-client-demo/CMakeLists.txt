cmake_minimum_required(VERSION 3.22)
project(eidolith_client_demo LANGUAGES CXX)

set(EIDOLITH_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../..")
set(EIDOLITH_FFI_HOST_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../eidolith-ffi/target/release/libeidolith_ffi.a"
    CACHE FILEPATH "Path to host libeidolith_ffi.a")

add_executable(eidolith_client_demo main.cpp)
target_compile_features(eidolith_client_demo PRIVATE cxx_std_17)
target_compile_options(eidolith_client_demo PRIVATE -Wall -Wextra -Werror -Wno-missing-field-initializers)
target_include_directories(eidolith_client_demo PRIVATE
    "${EIDOLITH_ROOT}/app/src/main/cpp"
)
target_link_libraries(eidolith_client_demo PRIVATE
    "${EIDOLITH_FFI_HOST_LIB}"
    vulkan
    pthread
    dl
    m
)
