cmake_minimum_required(VERSION 3.22.1)
project(localsd LANGUAGES C CXX)

# Her zaman optimize derle; Debug derleme cok yavas olur.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# stable-diffusion.cpp (alt modulleriyle birlikte) bu klasore klonlanir.
# GitHub Actions bunu otomatik yapar; elle derleyeceksen README'ye bak.
set(SD_DIR ${CMAKE_CURRENT_SOURCE_DIR}/stable-diffusion.cpp)
if(NOT EXISTS ${SD_DIR}/CMakeLists.txt OR NOT EXISTS ${SD_DIR}/ggml/CMakeLists.txt)
    message(FATAL_ERROR
        "stable-diffusion.cpp bulunamadi: ${SD_DIR}\n"
        "scripts/fetch_sd.sh dosyasini calistirip tekrar dene.")
endif()

# CPU hedefi. Varsayilan guvenli taban; daha hizli secenek icin README'ye bak.
set(LOCALSD_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "ggml icin ARM mimarisi")

set(SD_BUILD_EXAMPLES     OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_LIBS  OFF CACHE BOOL "" FORCE)
set(SD_BUILD_PCH          OFF CACHE BOOL "" FORCE)
set(SD_WEBP               OFF CACHE BOOL "" FORCE)
set(SD_WEBM               OFF CACHE BOOL "" FORCE)
set(SD_OPENSSL            OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP           OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE           OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH     "${LOCALSD_ARM_ARCH}" CACHE STRING "" FORCE)

# Kutuphane buyuk sablon dosyalari icerir; derleme cok bellek ister.
# Ayni anda en fazla 3 dosya derlensin (Ninja).
set_property(GLOBAL PROPERTY JOB_POOLS sd_compile=3)
set(CMAKE_JOB_POOL_COMPILE sd_compile)

add_subdirectory(${SD_DIR} sd-build)

add_library(sdjni SHARED sdjni.cpp)
target_include_directories(sdjni PRIVATE ${SD_DIR}/include)
target_link_libraries(sdjni PRIVATE stable-diffusion log)
# Android 15+ cihazlar icin 16 KB sayfa uyumlulugu.
target_link_options(sdjni PRIVATE -Wl,-z,max-page-size=16384)
