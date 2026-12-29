cmake_minimum_required(VERSION 3.22)
project(minirnfabric C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# ---------------------------------------------------------------- QuickJS
# 纯 C 引擎，编成静态库。JS 引擎是可替换件，对应 RN 里的 libhermes.so / libjsc.so。
set(QJS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/quickjs)
add_library(quickjs STATIC
        ${QJS_DIR}/quickjs.c
        ${QJS_DIR}/cutils.c
        ${QJS_DIR}/libregexp.c
        ${QJS_DIR}/libunicode.c
        ${QJS_DIR}/xsum.c)
target_compile_definitions(quickjs PRIVATE _GNU_SOURCE)
target_include_directories(quickjs PUBLIC ${QJS_DIR})
target_compile_options(quickjs PRIVATE -O2 -Wno-unused-parameter -Wno-unused-variable)

# ---------------------------------------------------------------- Yoga
# 直接用 android/yoga 下的官方源码。Fabric 在 C++ 里用 Yoga，不再需要 Java 门面和 JNI 胶水。
set(YOGA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../yoga/src/main/cpp/third_party/yoga)
file(GLOB_RECURSE YOGA_SOURCES ${YOGA_DIR}/yoga/*.cpp)
add_library(yogacore STATIC ${YOGA_SOURCES})
target_include_directories(yogacore PUBLIC ${YOGA_DIR})
set_target_properties(yogacore PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
# Yoga 里用了 std::bit_cast 但没 include <bit>，NDK 的 libc++ 不会间接带出来，这里补上
target_compile_options(yogacore PRIVATE -fexceptions -frtti -O2 -Wno-unused-parameter -include bit)

# ---------------------------------------------------------------- Fabric
file(GLOB_RECURSE FABRIC_SOURCES
        ${CMAKE_CURRENT_SOURCE_DIR}/jsi/*.cpp
        ${CMAKE_CURRENT_SOURCE_DIR}/react/*.cpp)

add_library(fabricjni SHARED ${FABRIC_SOURCES})
target_include_directories(fabricjni PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(fabricjni quickjs yogacore android log)
target_compile_options(fabricjni PRIVATE
        -fexceptions -frtti -Wall
        # Debug 不优化：否则行号被合并/丢弃，断点"走不到"、变量显示的是 move 之后的值
        $<$<CONFIG:Debug>:-O0 -g3 -fno-omit-frame-pointer>
        $<$<NOT:$<CONFIG:Debug>>:-O2>)
