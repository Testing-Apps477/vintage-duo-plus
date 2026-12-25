# SwanStation (engine/swanstation) with the files in overlay/ put over its own. The submodule stays as it is upstream:
# its sources are copied into the build folder first, since headers changed too, and those are found beside the files
# that include them.
cmake_minimum_required(VERSION 3.22)
project(swancore C CXX)

get_filename_component(SWAN_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../engine/swanstation" ABSOLUTE)
if(NOT EXISTS "${SWAN_DIR}/src/libretro/libretro_host_interface.cpp")
    message(FATAL_ERROR "SwanStation source missing at ${SWAN_DIR} (git submodule update --init --recursive)")
endif()

set(OVERLAY "${CMAKE_CURRENT_SOURCE_DIR}/overlay")
set(STAGE "${CMAKE_CURRENT_BINARY_DIR}/swan")
file(GLOB_RECURSE OVERLAY_FILES CONFIGURE_DEPENDS RELATIVE "${OVERLAY}" "${OVERLAY}/*")

# Only what changed is written, so a second configure doesn't build everything again.
file(GLOB_RECURSE SWAN_FILES RELATIVE "${SWAN_DIR}"
    "${SWAN_DIR}/src/*" "${SWAN_DIR}/dep/*" "${SWAN_DIR}/CMakeModules/*" "${SWAN_DIR}/CMakeLists.txt")
list(REMOVE_ITEM SWAN_FILES ${OVERLAY_FILES})
foreach(FILE IN LISTS SWAN_FILES)
    configure_file("${SWAN_DIR}/${FILE}" "${STAGE}/${FILE}" COPYONLY)
endforeach()
foreach(FILE IN LISTS OVERLAY_FILES)
    configure_file("${OVERLAY}/${FILE}" "${STAGE}/${FILE}" COPYONLY)
endforeach()

# It expects to be the top project, and looks for its modules there.
file(READ "${STAGE}/CMakeLists.txt" SWAN_LISTS)
string(REPLACE "\${CMAKE_SOURCE_DIR}" "\${CMAKE_CURRENT_SOURCE_DIR}" SWAN_LISTS "${SWAN_LISTS}")
file(WRITE "${STAGE}/CMakeLists.txt" "${SWAN_LISTS}")

set(APP_LIBRARY_DIR "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
add_subdirectory("${STAGE}" swanstation)
# Android only packages libraries called lib*.so.
set_target_properties(swanstation_libretro PROPERTIES OUTPUT_NAME "libswanstation")
if(APP_LIBRARY_DIR)
    set_target_properties(swanstation_libretro PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${APP_LIBRARY_DIR}")
endif()
