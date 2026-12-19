find_package(PkgConfig REQUIRED)
pkg_check_modules(GTK4 REQUIRED gtk4)
pkg_check_modules(PULSE REQUIRED libpulse)
pkg_check_modules(X11 x11)

add_executable(stereo-vu-overlay src/main.c src/audio_pulse.c)
target_include_directories(stereo-vu-overlay PRIVATE ${GTK4_INCLUDE_DIRS} ${PULSE_INCLUDE_DIRS} ${X11_INCLUDE_DIRS})
target_link_libraries(stereo-vu-overlay PRIVATE vu_shared ${GTK4_LIBRARIES} ${PULSE_LIBRARIES} ${X11_LIBRARIES})
set_target_properties(stereo-vu-overlay PROPERTIES C_STANDARD 11)

add_executable(vu-probe src/probe.c src/audio_pulse.c)
target_include_directories(vu-probe PRIVATE ${PULSE_INCLUDE_DIRS})
target_link_libraries(vu-probe PRIVATE vu_shared ${PULSE_LIBRARIES})

include(GNUInstallDirs)
install(TARGETS stereo-vu-overlay vu-probe RUNTIME DESTINATION ${CMAKE_INSTALL_BINDIR})
install(FILES stereo-vu-overlay.desktop DESTINATION ${CMAKE_INSTALL_DATADIR}/applications)
