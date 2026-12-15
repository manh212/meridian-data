cmake_minimum_required(VERSION 3.22.1)
project(meridian_spatial LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(PHONON_LIBRARY "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libphonon.so")
if(NOT EXISTS "${PHONON_LIBRARY}")
    find_program(XZ_COMMAND xz REQUIRED)
    set(PHONON_LIBRARY "${CMAKE_CURRENT_BINARY_DIR}/libphonon.so")
    execute_process(
        COMMAND "${XZ_COMMAND}" -dc "${CMAKE_CURRENT_SOURCE_DIR}/../../../libs/${ANDROID_ABI}/libphonon.so.xz"
        OUTPUT_FILE "${PHONON_LIBRARY}"
        COMMAND_ERROR_IS_FATAL ANY
    )
endif()
file(SHA256 "${PHONON_LIBRARY}" PHONON_SHA256)
if(NOT PHONON_SHA256 STREQUAL "05b953634ad38fb6b1307cadd4d3be78e61c07205e38db958789ca14f4c70487")
    message(FATAL_ERROR "Steam Audio binary checksum mismatch")
endif()
add_library(phonon SHARED IMPORTED)
set_target_properties(
    phonon
    PROPERTIES
    IMPORTED_LOCATION "${PHONON_LIBRARY}"
)

add_library(
    meridian_spatial
    SHARED
    realtime_spatial_jni.cpp
    multi_object_spatial_jni.cpp
    ffmpeg_pcm_jni.cpp
)

target_include_directories(
    meridian_spatial
    PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/third_party/steam_audio/include"
)

target_compile_options(
    meridian_spatial
    PRIVATE
    -O3
    -Wall
    -Wextra
    -Werror=return-type
    -fno-exceptions
    -fno-rtti
)

target_link_libraries(
    meridian_spatial
    phonon
    android
    log
    dl
)
