cmake_minimum_required(VERSION 3.22.1)
project(stereovu C)

# the DSP core, GL renderer and embedded shaders are shared with the Linux build
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../../shared ${CMAKE_CURRENT_BINARY_DIR}/shared)

add_library(stereovu SHARED jni_bridge.c)
target_link_libraries(stereovu PRIVATE vu_shared android log)
