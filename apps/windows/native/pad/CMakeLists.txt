# vdp_pad: controllers, by SDL, and pc.c. Also builds by itself.
cmake_minimum_required(VERSION 3.22.1)
project(vdp_pad C)
if(NOT JNI_INCLUDE)
    set(JNI_INCLUDE "$ENV{JAVA_HOME}/include")
endif()

# Only SDL's part for controllers, inside our own library. Audio is on for Windows, without its drivers, because SDL ties
# DirectInput (the controllers that aren't like an Xbox's) to it.
foreach(part VIDEO GPU RENDER CAMERA HAPTIC POWER SENSOR DIALOG TRAY WASAPI DISKAUDIO DBUS IBUS LIBURING PIPEWIRE TESTS TEST_LIBRARY SHARED INSTALL)
    set(SDL_${part} OFF CACHE BOOL "" FORCE)
endforeach()
set(SDL_STATIC ON CACHE BOOL "" FORCE)
set(SDL_STATIC_PIC ON CACHE BOOL "" FORCE)
set(SDL_AUDIO ${WIN32} CACHE BOOL "" FORCE)
set(SDL_UNIX_CONSOLE_BUILD ON CACHE BOOL "" FORCE)
add_subdirectory(../sdl sdl EXCLUDE_FROM_ALL)

add_library(vdp_pad SHARED pad.c)
target_include_directories(vdp_pad PRIVATE "${JNI_INCLUDE}")
target_link_libraries(vdp_pad SDL3::SDL3-static)
if(WIN32)
    target_include_directories(vdp_pad BEFORE PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../shim-win")
    target_sources(vdp_pad PRIVATE ../pc.c)
    target_link_libraries(vdp_pad crypt32 dwmapi)
    set_target_properties(vdp_pad PROPERTIES PREFIX "")
else()
    target_include_directories(vdp_pad PRIVATE "${JNI_INCLUDE}/linux")
endif()
