cmake_minimum_required(VERSION 3.22.1)
project(myboxnode CXX)

# nodejs-mobile 包解出来的目录（Gradle 的 prepareNodeLibs 生成，-DNODE_ROOT=... 传入）
set(NODE_ROOT "" CACHE PATH "nodejs-mobile root")
if(NOT NODE_ROOT)
    message(FATAL_ERROR "NODE_ROOT 未设置")
endif()

include_directories(${NODE_ROOT}/include/node)

add_library(node SHARED IMPORTED)
set_target_properties(node PROPERTIES
        IMPORTED_LOCATION "${NODE_ROOT}/bin/${ANDROID_ABI}/libnode.so")

add_library(myboxnode SHARED node_jni.cpp)
target_link_libraries(myboxnode node)
