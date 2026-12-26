# Included by PPSSPP's own project() call (CMAKE_PROJECT_PPSSPP_INCLUDE, see build.gradle.kts). Once the whole project
# is read, adds the app's functions (shim/) to its libretro core and gives the library a name Android packages.
set(GBADUO_SHIM "${CMAKE_CURRENT_LIST_DIR}/shim/gbaduo_shim.cpp")
set(GBADUO_LIBRARY_DIR "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")

function(gbaduo_finish)
    target_sources(ppsspp_libretro PRIVATE "${GBADUO_SHIM}")
    # Only lib*.so files go into an APK; the linker drops the code nothing calls.
    set_target_properties(ppsspp_libretro PROPERTIES OUTPUT_NAME "libppsspp_libretro" SUFFIX ".so")
    set_property(TARGET ppsspp_libretro APPEND_STRING PROPERTY LINK_FLAGS " -Wl,--gc-sections")
    if(GBADUO_LIBRARY_DIR)
        set_target_properties(ppsspp_libretro PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${GBADUO_LIBRARY_DIR}")
    endif()
endfunction()

cmake_language(DEFER CALL gbaduo_finish)
