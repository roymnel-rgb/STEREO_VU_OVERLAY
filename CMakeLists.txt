cmake_minimum_required(VERSION 3.16)
project(stereo_vu_overlay C)

option(BUILD_LINUX_APP "Build the GTK4 overlay" ON)
option(BUILD_TESTS "Build DSP test and headless renderer" ON)

enable_testing()
add_subdirectory(shared)
if(BUILD_TESTS)
  add_subdirectory(tests)
endif()
if(BUILD_LINUX_APP)
  add_subdirectory(linux)
endif()
