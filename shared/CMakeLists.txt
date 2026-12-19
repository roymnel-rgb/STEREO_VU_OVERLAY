cmake_minimum_required(VERSION 3.16)
project(vu_shared C)

include(${CMAKE_CURRENT_SOURCE_DIR}/cmake/embed_shaders.cmake)

set(SH ${CMAKE_CURRENT_SOURCE_DIR}/shaders)
set(EMBED_C ${CMAKE_CURRENT_BINARY_DIR}/vu_shaders_embedded.c)
vu_embed_shaders(${EMBED_C}
  vu_src_glyphs ${SH}/vu_glyphs.glsl
  vu_src_common ${SH}/vu_common.glsl
  vu_src_vert   ${SH}/vu_vert.glsl
  vu_src_scene  ${SH}/vu_scene.frag
  vu_src_post   ${SH}/vu_post.frag)

add_library(vu_shared STATIC
  src/vu_core.c
  src/vu_render.c
  ${EMBED_C})
target_include_directories(vu_shared PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/include)
set_target_properties(vu_shared PROPERTIES C_STANDARD 11 POSITION_INDEPENDENT_CODE ON)

if(ANDROID)
  target_link_libraries(vu_shared PUBLIC GLESv3 log m)
else()
  find_package(PkgConfig REQUIRED)
  pkg_check_modules(EPOXY REQUIRED epoxy)
  target_include_directories(vu_shared PUBLIC ${EPOXY_INCLUDE_DIRS})
  target_link_libraries(vu_shared PUBLIC ${EPOXY_LIBRARIES} m pthread)
endif()
