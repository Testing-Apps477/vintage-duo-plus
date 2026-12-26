# Included by PPSSPP's own project() call, as pspcore's file is for the phone app. mingw has no Direct2D 1.3, which only
# the Xbox version of PPSSPP draws text with.
include("${CMAKE_CURRENT_LIST_DIR}/../../vintage/pspcore/gbaduo.cmake")
function(leave_out_xbox)
    if(WIN32)
        set_source_files_properties(Common/Render/Text/draw_text_uwp.cpp TARGET_DIRECTORY Common PROPERTIES HEADER_FILE_ONLY ON)
        set_source_files_properties("${CMAKE_SOURCE_DIR}/Common/Render/Text/draw_text_uwp.cpp" TARGET_DIRECTORY Common PROPERTIES HEADER_FILE_ONLY ON)
        set_target_properties(ppsspp_libretro PROPERTIES SUFFIX ".dll")
    endif()
endfunction()
cmake_language(DEFER CALL leave_out_xbox)
