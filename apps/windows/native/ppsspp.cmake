# Included by PPSSPP's own project() call, as pspcore's file is for the phone app. Building for Windows
# with mingw takes a few changes; it has no Direct2D 1.3, for one, which only the Xbox version of PPSSPP draws text with.
include("${CMAKE_CURRENT_LIST_DIR}/../../vintage/pspcore/gbaduo.cmake")
if(WIN32)
    string(APPEND CMAKE_CXX_STANDARD_LIBRARIES " -lwinmm") # after everything else, for the network library's clock
endif()
function(for_mingw)
    if(WIN32)
        set_source_files_properties("${CMAKE_SOURCE_DIR}/Common/Render/Text/draw_text_uwp.cpp" TARGET_DIRECTORY Common PROPERTIES HEADER_FILE_ONLY ON)
        # Names mingw's headers lack, with Windows' own numbers.
        set_source_files_properties("${CMAKE_SOURCE_DIR}/Core/HLE/proAdhoc.cpp" TARGET_DIRECTORY Core PROPERTIES
            COMPILE_DEFINITIONS "TCP_KEEPALIVE=3;TCP_KEEPCNT=16;TCP_KEEPINTVL=17")
        set_target_properties(ppsspp_libretro PROPERTIES SUFFIX ".dll")
    endif()
endfunction()
cmake_language(DEFER CALL for_mingw)
