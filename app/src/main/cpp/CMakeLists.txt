cmake_minimum_required(VERSION 3.18)
project(vdr C)

set(CMAKE_C_STANDARD 99)
set(TP ${CMAKE_CURRENT_SOURCE_DIR}/third_party)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# ---------------- libFLAC (encoder for rips, decoder for cue+flac images) ----------------
set(FLAC_DIR ${TP}/flac/src/libFLAC)
add_library(vdr_flac STATIC
    ${FLAC_DIR}/bitmath.c ${FLAC_DIR}/bitreader.c ${FLAC_DIR}/bitwriter.c ${FLAC_DIR}/cpu.c
    ${FLAC_DIR}/crc.c ${FLAC_DIR}/fixed.c ${FLAC_DIR}/float.c ${FLAC_DIR}/format.c ${FLAC_DIR}/lpc.c
    ${FLAC_DIR}/md5.c ${FLAC_DIR}/memory.c ${FLAC_DIR}/metadata_iterators.c ${FLAC_DIR}/metadata_object.c
    ${FLAC_DIR}/stream_decoder.c ${FLAC_DIR}/stream_encoder.c ${FLAC_DIR}/stream_encoder_framing.c
    ${FLAC_DIR}/window.c)
target_include_directories(vdr_flac PUBLIC ${TP}/flac/include PRIVATE ${FLAC_DIR}/include)
target_compile_definitions(vdr_flac PUBLIC FLAC__NO_DLL PRIVATE
    FLAC__HAS_OGG=0 FLAC__NO_ASM HAVE_STDINT_H=1 HAVE_LROUND=1 HAVE_FSEEKO=1
    PACKAGE_VERSION="1.5.0" FLAC__HAS_X86INTRIN=0 FLAC__HAS_NEONINTRIN=0 FLAC__HAS_A64NEONINTRIN=0
    ENABLE_64_BIT_WORDS=1 _FILE_OFFSET_BITS=64)
target_compile_options(vdr_flac PRIVATE -O2 -w)

# ---------------- LAME (MP3 encoder) ----------------
set(LAME_DIR ${TP}/lame/libmp3lame)
add_library(vdr_lame STATIC
    ${LAME_DIR}/bitstream.c ${LAME_DIR}/encoder.c ${LAME_DIR}/fft.c ${LAME_DIR}/gain_analysis.c
    ${LAME_DIR}/id3tag.c ${LAME_DIR}/lame.c ${LAME_DIR}/mpglib_interface.c ${LAME_DIR}/newmdct.c
    ${LAME_DIR}/presets.c ${LAME_DIR}/psymodel.c ${LAME_DIR}/quantize.c ${LAME_DIR}/quantize_pvt.c
    ${LAME_DIR}/reservoir.c ${LAME_DIR}/set_get.c ${LAME_DIR}/tables.c ${LAME_DIR}/takehiro.c
    ${LAME_DIR}/util.c ${LAME_DIR}/vbrquantize.c ${LAME_DIR}/VbrTag.c ${LAME_DIR}/version.c)
target_include_directories(vdr_lame PUBLIC ${TP}/lame/include PRIVATE ${LAME_DIR} ${CMAKE_CURRENT_SOURCE_DIR}/lame_config)
target_compile_definitions(vdr_lame PRIVATE HAVE_CONFIG_H)
target_compile_options(vdr_lame PRIVATE -O2 -w -ffp-contract=off)

# ---------------- libchdr (MAME CHD reader) ----------------
set(CHDR_WANT_SUBCODE ON CACHE BOOL "" FORCE)
set(CHDR_WANT_RAW_DATA_SECTOR ON CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
add_subdirectory(${TP}/libchdr ${CMAKE_CURRENT_BINARY_DIR}/libchdr EXCLUDE_FROM_ALL)

# ---------------- vgmstream (plays game audio: ADX, AFS, XA, VAG, ADS, HCA, ...) ----------------
# Built with its own decoders only (no ffmpeg/mpg123/vorbis), which covers the CD-era console formats.
set(VGM_DIR ${TP}/vgmstream)
file(GLOB_RECURSE VGM_SOURCES ${VGM_DIR}/src/*.c)
add_library(vdr_vgm STATIC ${VGM_SOURCES})
target_include_directories(vdr_vgm PUBLIC ${VGM_DIR}/src PRIVATE ${VGM_DIR}/ext_includes
    ${VGM_DIR}/src/base ${VGM_DIR}/src/coding ${VGM_DIR}/src/layout ${VGM_DIR}/src/meta ${VGM_DIR}/src/util)
target_compile_options(vdr_vgm PRIVATE -O2 -w)

# ---------------- JNI glue ----------------
add_library(vdr SHARED vdr_jni.c)
if(NOT ANDROID)
    find_package(JNI REQUIRED)
    target_include_directories(vdr PRIVATE ${JNI_INCLUDE_DIRS})
endif()
target_link_libraries(vdr PRIVATE vdr_flac vdr_lame chdr-static vdr_vgm m)
if(ANDROID)
    target_link_libraries(vdr PRIVATE log)
    # 16 KB page size support (Android 15+ devices)
    target_link_options(vdr PRIVATE "-Wl,-z,max-page-size=16384")
endif()
