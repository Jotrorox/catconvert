# The image codecs the systems don't bring themselves, behind the small C API in
# src/main/cpp/codecs.h. Android Studio's Gradle plugin builds this as a shared
# library with JNI, build-ios.sh as an object file for the Kotlin framework.
#
# To update a library, change its version and SHA-256 together.
cmake_minimum_required(VERSION 3.25)
project(catcodecs C CXX)

include(ExternalProject)

if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

# ---- Sources ----

# Shared by all architectures, so everything is downloaded only once.
set(CODEC_DOWNLOADS "${CMAKE_CURRENT_SOURCE_DIR}/build/downloads" CACHE PATH "Where the pinned sources are kept")

function(download name url sha256)
  set(file "${CODEC_DOWNLOADS}/${name}.tar.gz")
  file(MAKE_DIRECTORY "${CODEC_DOWNLOADS}")
  file(LOCK "${file}.lock" GUARD FUNCTION)
  # Does nothing when the file is already there with this hash.
  file(DOWNLOAD "${url}" "${file}" EXPECTED_HASH SHA256=${sha256} TLS_VERIFY ON)
  set(${name}_archive "${file}" PARENT_SCOPE)
endfunction()

download(aom https://storage.googleapis.com/aom-releases/libaom-3.15.3.tar.gz
  12c01dc731ed7b5a999e28120b45bf58a002ba3435a4ba2cfbc1e084a27c9c04)
download(brotli https://github.com/google/brotli/archive/refs/tags/v1.2.1.tar.gz
  98d35d11a78dc453aebb7d10c3748f3f73ff78c8267c0dc697b8631f67bf7e8f)
download(heif https://github.com/strukturag/libheif/releases/download/v1.23.7/libheif-1.23.7.tar.gz
  f7483e818503ea6224c8863e4a56ac02c7089021a98472c811c12aa19faf2475)
download(highway https://github.com/google/highway/archive/refs/tags/1.4.0.tar.gz
  e72241ac9524bb653ae52ced768b508045d4438726a303f10181a38f764a453c)
download(jxl https://github.com/libjxl/libjxl/archive/refs/tags/v0.13.0.tar.gz
  24d18c9af2d1f5a17730b3f8d3f70a5c16e5ac303f5d9d5fe9dc00cf7ca82af2)
# The commit libjxl 0.13.0 pins in its deps.sh.
download(skcms https://github.com/google/skcms/archive/96d9171c94b937a1b5f0293de7309ac16311b722.tar.gz
  9bb4b5bba0b7c04f6c2bce9ff713d61e23c9a20c4945161ae16290498ad74627)
download(webp https://storage.googleapis.com/downloads.webmproject.org/releases/webp/libwebp-1.6.0.tar.gz
  e4ab7009bf0629fd11982d4c2aa83964cf244cffba7347ecd39019a9e38c4564)
if(ANDROID)
  download(de265 https://github.com/strukturag/libde265/releases/download/v1.1.3/libde265-1.1.3.tar.gz
    554228bd17788c99a7e63b37ab5634722190e6e2bf60c1dcb01cef328e133905)
  download(kvazaar https://github.com/ultravideo/kvazaar/releases/download/v2.3.2/kvazaar-2.3.2.tar.gz
    b95d2e20f2b0d8d7ed320055740be2e7a730abe28b153b5a788cfca371cc38b2)
endif()

# ---- Libraries ----

set(PREFIX "${CMAKE_BINARY_DIR}/prefix")
file(MAKE_DIRECTORY "${PREFIX}/include")

set(COMMON_ARGS
  -DCMAKE_INSTALL_PREFIX=${PREFIX}
  -DCMAKE_INSTALL_LIBDIR=lib
  -DCMAKE_PREFIX_PATH=${PREFIX}
  -DCMAKE_FIND_ROOT_PATH=${PREFIX}
  # Finds libraries of the computer this runs on.
  -DCMAKE_DISABLE_FIND_PACKAGE_PkgConfig=ON
  # Codecs are far too slow without optimizations, so debug builds get them too.
  -DCMAKE_BUILD_TYPE=Release
  # Common symbols can't be hidden. Debug information would only slow the build down.
  "-DCMAKE_C_FLAGS=-fno-common -g0"
  -DCMAKE_CXX_FLAGS=-g0
  -DCMAKE_POSITION_INDEPENDENT_CODE=ON
  -DCMAKE_C_VISIBILITY_PRESET=hidden
  -DCMAKE_CXX_VISIBILITY_PRESET=hidden
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5
  # Their command line tools can't be installed as iOS apps.
  -DCMAKE_MACOSX_BUNDLE=OFF
  -DBUILD_SHARED_LIBS=OFF
  -DBUILD_TESTING=OFF
)
# How to compile for the phone; the libraries need to know the same as this file.
foreach(name CMAKE_MAKE_PROGRAM CMAKE_TOOLCHAIN_FILE ANDROID_ABI ANDROID_PLATFORM ANDROID_NDK ANDROID_STL
    CMAKE_SYSTEM_NAME CMAKE_SYSTEM_PROCESSOR CMAKE_OSX_SYSROOT CMAKE_OSX_ARCHITECTURES CMAKE_OSX_DEPLOYMENT_TARGET)
  if(DEFINED ${name} AND NOT "${${name}}" STREQUAL "")
    list(APPEND COMMON_ARGS "-D${name}=${${name}}")
  endif()
endforeach()

# library(<name> LIBS <static libraries it installs> [DEPENDS ...] [ARGS ...] [PATCH ...])
function(library name)
  cmake_parse_arguments(LIB "" "" "LIBS;DEPENDS;ARGS;PATCH" ${ARGN})
  set(files ${LIB_LIBS})
  list(TRANSFORM files REPLACE "(.+)" "${PREFIX}/lib/lib\\1.a")
  ExternalProject_Add(${name}
    URL "${${name}_archive}"
    DOWNLOAD_EXTRACT_TIMESTAMP OFF
    PATCH_COMMAND ${LIB_PATCH}
    CMAKE_ARGS ${COMMON_ARGS} ${LIB_ARGS}
    DEPENDS ${LIB_DEPENDS}
    BUILD_BYPRODUCTS ${files}
    LOG_CONFIGURE ON
    LOG_INSTALL ON
    LOG_OUTPUT_ON_FAILURE ON
    # Ninja runs only one such step at a time. Each of them already keeps all cores busy.
    USES_TERMINAL_BUILD ON
  )
endfunction()

set(AOM_ARGS -DENABLE_APPS=OFF -DENABLE_DOCS=OFF -DENABLE_EXAMPLES=OFF -DENABLE_TESTDATA=OFF -DENABLE_TESTS=OFF -DENABLE_TOOLS=OFF)
if(CMAKE_SYSTEM_PROCESSOR MATCHES "86")
  find_program(NASM NAMES nasm yasm)
  if(NOT NASM)
    message(WARNING "nasm is not installed, so AVIF will be slow in the ${CMAKE_SYSTEM_PROCESSOR} build")
    list(APPEND AOM_ARGS -DAOM_TARGET_CPU=generic)
  endif()
endif()
if(NOT ANDROID)
  list(APPEND AOM_ARGS -DCONFIG_AV1_DECODER=0)
endif()
library(aom LIBS aom ARGS ${AOM_ARGS})

library(brotli LIBS brotlienc brotlidec brotlicommon ARGS -DBROTLI_DISABLE_TESTS=ON -DBROTLI_BUILD_TOOLS=OFF)
library(highway LIBS hwy ARGS -DHWY_ENABLE_CONTRIB=OFF -DHWY_ENABLE_EXAMPLES=OFF -DHWY_ENABLE_TESTS=OFF)
library(jxl LIBS jxl jxl_cms jxl_threads DEPENDS brotli highway
  PATCH ${CMAKE_COMMAND} -E chdir <SOURCE_DIR>/third_party
    ${CMAKE_COMMAND} -DARCHIVE=${skcms_archive} -DTO=skcms -P ${CMAKE_CURRENT_SOURCE_DIR}/extract.cmake
  ARGS
    -DJPEGXL_FORCE_SYSTEM_BROTLI=ON
    -DJPEGXL_FORCE_SYSTEM_HWY=ON
    -DJPEGXL_ENABLE_SKCMS=ON
    -DJPEGXL_BUNDLE_LIBPNG=OFF
    # Phones have these, but they gain next to nothing over NEON and each adds a copy of the code.
    -DJPEGXL_ENABLE_HWY_NEON_BF16=OFF
    -DJPEGXL_ENABLE_HWY_SVE=OFF
    -DJPEGXL_ENABLE_HWY_SVE2=OFF
    -DJPEGXL_ENABLE_HWY_SVE2_128=OFF
    -DJPEGXL_ENABLE_BENCHMARK=OFF
    -DJPEGXL_ENABLE_DOXYGEN=OFF
    -DJPEGXL_ENABLE_EXAMPLES=OFF
    -DJPEGXL_ENABLE_JNI=OFF
    -DJPEGXL_ENABLE_MANPAGES=OFF
    -DJPEGXL_ENABLE_OPENEXR=OFF
    -DJPEGXL_ENABLE_SJPEG=OFF
    -DJPEGXL_ENABLE_TCMALLOC=OFF
    -DJPEGXL_ENABLE_TOOLS=OFF
    -DJPEGXL_ENABLE_TRANSCODE_JPEG=OFF
)

library(webp LIBS webpdemux webpmux webp sharpyuv ARGS
  -DWEBP_BUILD_ANIM_UTILS=OFF -DWEBP_BUILD_CWEBP=OFF -DWEBP_BUILD_DWEBP=OFF -DWEBP_BUILD_GIF2WEBP=OFF
  -DWEBP_BUILD_IMG2WEBP=OFF -DWEBP_BUILD_VWEBP=OFF -DWEBP_BUILD_WEBPINFO=OFF -DWEBP_BUILD_WEBPMUX=OFF
  -DWEBP_BUILD_EXTRAS=OFF)

set(HEIF_ARGS
  -DENABLE_PLUGIN_LOADING=OFF
  -DBUILD_DOCUMENTATION=OFF
  -DWITH_EXAMPLES=OFF
  -DWITH_GDK_PIXBUF=OFF
  -DWITH_LIBSHARPYUV=OFF
  -DWITH_X264=OFF
  -DWITH_X265=OFF
  -DWITH_OpenH264_DECODER=OFF
)
if(ANDROID)
  library(de265 LIBS de265 ARGS -DENABLE_SDL=OFF)
  library(kvazaar LIBS kvazaar
    PATCH ${CMAKE_COMMAND} -P ${CMAKE_CURRENT_SOURCE_DIR}/kvazaar.cmake
    ARGS -DBUILD_TESTS=OFF -DBUILD_KVAZAAR_BINARY=OFF)
  library(heif LIBS heif DEPENDS aom de265 kvazaar ARGS ${HEIF_ARGS} -DWITH_KVAZAAR=ON)
  set(LIBRARIES heif aom kvazaar de265)
else()
  # iOS writes HEIC and reads AVIF and HEIC itself.
  library(heif LIBS heif DEPENDS aom ARGS ${HEIF_ARGS} -DWITH_LIBDE265=OFF -DWITH_AOM_DECODER=OFF)
  set(LIBRARIES heif aom)
endif()
list(APPEND LIBRARIES webpdemux webpmux webp sharpyuv jxl jxl_cms jxl_threads hwy brotlienc brotlidec brotlicommon)
set(PROJECTS heif webp jxl)
list(TRANSFORM LIBRARIES REPLACE "(.+)" "${PREFIX}/lib/lib\\1.a")

# ---- Our own code ----

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(OUR_SOURCES src/main/cpp/codecs.cpp src/main/cpp/gif.cpp src/main/cpp/heif.cpp src/main/cpp/jxl.cpp
  src/main/cpp/webp.cpp)

if(ANDROID)
  add_library(catcodecs SHARED ${OUR_SOURCES} src/main/cpp/jni.cpp)
  target_link_libraries(catcodecs PRIVATE ${LIBRARIES} jnigraphics log)
  target_link_options(catcodecs PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections)
else()
  add_library(catcodecs STATIC ${OUR_SOURCES})
  # One object file that keeps all names but ours to itself. Compose brings its own
  # copies of some of these libraries, and the linker must not mix them up.
  set(merged "${CMAKE_BINARY_DIR}/libcatcodecs-merged.a")
  set(exported cat_encode cat_read_info cat_free_info cat_decode cat_free
    cat_open_reader cat_read_frame cat_close_reader
    cat_open_writer cat_write_frame cat_finish_writer cat_close_writer)
  list(TRANSFORM exported PREPEND "_")
  list(JOIN exported "\n" exported_lines)
  file(WRITE "${CMAKE_BINARY_DIR}/exported.txt" "${exported_lines}\n")
  list(TRANSFORM exported PREPEND "-Wl,-u,")
  separate_arguments(compile_flags NATIVE_COMMAND "${CMAKE_CXX_FLAGS}")
  add_custom_command(
    OUTPUT "${merged}"
    COMMAND ${CMAKE_CXX_COMPILER} ${compile_flags} -target ${CAT_TARGET} -isysroot ${CMAKE_OSX_SYSROOT} -nostdlib -r
      ${exported} -Wl,-exported_symbols_list,${CMAKE_BINARY_DIR}/exported.txt
      $<TARGET_FILE:catcodecs> ${LIBRARIES} -o catcodecs.o
    COMMAND ${CMAKE_COMMAND} -E rm -f "${merged}"
    COMMAND ${CMAKE_AR} rcs "${merged}" catcodecs.o
    DEPENDS catcodecs ${LIBRARIES}
    VERBATIM
  )
  add_custom_target(merged ALL DEPENDS "${merged}")
endif()
target_include_directories(catcodecs PRIVATE "${PREFIX}/include")
target_compile_definitions(catcodecs PRIVATE LIBHEIF_STATIC_BUILD JXL_STATIC_DEFINE JXL_THREADS_STATIC_DEFINE
  JXL_CMS_STATIC_DEFINE)
target_compile_options(catcodecs PRIVATE -Wall -Wextra)
add_dependencies(catcodecs ${PROJECTS})
