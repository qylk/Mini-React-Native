cmake_minimum_required(VERSION 3.22)
project(minirn CXX)

# 官方 Yoga 源码（C++）+ 它自带的 Java 绑定 JNI 层，一起编成 libyoga.so
# Yoga 的 Java 类 YogaNative 里会 System.loadLibrary("yoga")，所以库名必须叫 yoga
set(YOGA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/yoga)

file(GLOB_RECURSE YOGA_CORE ${YOGA_DIR}/yoga/*.cpp)
file(GLOB YOGA_JNI ${YOGA_DIR}/java/jni/*.cpp)

add_library(yoga SHARED ${YOGA_CORE} ${YOGA_JNI})

target_include_directories(yoga PRIVATE ${YOGA_DIR})
set_target_properties(yoga PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)

# Yoga 的 JNI 层会 throw C++ 异常来回传 Java 侧错误，所以不能关异常
target_compile_options(yoga PRIVATE -fexceptions -frtti -O2 -fvisibility=hidden -Wno-unused-parameter)
target_link_libraries(yoga android log)