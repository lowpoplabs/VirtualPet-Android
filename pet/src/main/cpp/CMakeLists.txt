# The pet's native library: the whole shared app from the VirtualPet
# submodule, LVGL to draw it, and the host that stands in for the watch.
cmake_minimum_required(VERSION 3.22)
project(pet C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# The submodule, from pet/src/main/cpp.
get_filename_component(SHARED ${CMAKE_CURRENT_SOURCE_DIR}/../../../../VirtualPet ABSOLUTE)
if(NOT EXISTS ${SHARED}/app/include/pet_app.h)
    message(FATAL_ERROR "The VirtualPet folder is empty. Run: git submodule update --init")
endif()

# The version of the shared code this is pinned to, from the watch project's own file.
file(STRINGS ${SHARED}/firmware/version.txt SHARED_VERSION LIMIT_COUNT 1)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${SHARED}/firmware/version.txt)

# LVGL, at exactly the version the watch project's simulator names, so the
# two can never drift apart: moving the submodule's pin moves this too.
file(STRINGS ${SHARED}/sim/CMakeLists.txt LVGL_TAG_LINE REGEX "GIT_TAG +v[0-9]+\\.[0-9]+\\.[0-9]+")
string(REGEX MATCH "v[0-9]+\\.[0-9]+\\.[0-9]+" LVGL_TAG "${LVGL_TAG_LINE}")
if(NOT LVGL_TAG)
    message(FATAL_ERROR "Could not read the LVGL version from ${SHARED}/sim/CMakeLists.txt")
endif()
message(STATUS "shared code ${SHARED_VERSION}, LVGL ${LVGL_TAG}")

include(FetchContent)
# One download shared by every phone type and build type, in pet/build (not tracked).
get_filename_component(FETCH_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../build/fetch ABSOLUTE)
set(FETCHCONTENT_BASE_DIR ${FETCH_DIR}/${ANDROID_ABI} CACHE PATH "" FORCE)
set(LV_CONF_PATH ${CMAKE_CURRENT_SOURCE_DIR}/lv_conf.h CACHE STRING "" FORCE)
set(LV_CONF_BUILD_DISABLE_EXAMPLES ON CACHE BOOL "" FORCE)
set(LV_CONF_BUILD_DISABLE_DEMOS ON CACHE BOOL "" FORCE)
set(LV_CONF_BUILD_DISABLE_THORVG_INTERNAL ON CACHE BOOL "" FORCE)
FetchContent_Declare(
    lvgl
    GIT_REPOSITORY https://github.com/lvgl/lvgl.git
    GIT_TAG ${LVGL_TAG}
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(lvgl)

# The shared app, built by its own CMake file as the simulator builds it.
add_subdirectory(${SHARED}/app ${CMAKE_BINARY_DIR}/app)

# The numbers that say when something may be eaten again and how strong a
# signal must be are in the watch's firmware, not in the shared app. They are
# lifted out of it here, as written, so the phone and the watch cannot differ.
set(WATCH_NUMBERS "/* Made by CMake from VirtualPet/firmware/main/sensing.c. Do not edit. */\n#pragma once\n")
foreach(number REGROW_S PLACE_PRINT_MIN_RSSI PLACE_NAME_NEAR_RSSI PLACE_NAME_MIN_RSSI)
    file(STRINGS ${SHARED}/firmware/main/sensing.c line REGEX "^#define ${number} +[-(0-9]")
    list(LENGTH line found)
    if(NOT found EQUAL 1)
        message(FATAL_ERROR "${number} is no longer defined in VirtualPet/firmware/main/sensing.c as "
                            "it was: look at what changed there and at pet_sense.c")
    endif()
    string(APPEND WATCH_NUMBERS "${line}\n")
endforeach()
file(GENERATE OUTPUT ${CMAKE_BINARY_DIR}/generated/watch_numbers.h CONTENT "${WATCH_NUMBERS}")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${SHARED}/firmware/main/sensing.c)

add_library(pet SHARED pet_host.c pet_sense.c)
# app/src as well as app/include: the host asks which page is open (pet_pages.h), for the back gesture.
target_include_directories(pet PRIVATE ${CMAKE_BINARY_DIR}/generated ${SHARED}/app/src)
target_compile_definitions(pet PRIVATE SHARED_VERSION="${SHARED_VERSION}")
target_link_libraries(pet PRIVATE pet_app lvgl android log m)

# The watch project's own checks, built for Android. They are not part of
# the app: test.ps1 copies them to a phone and runs them there.
foreach(test food_test pet_core_test pet_brain_test pet_growth_test pet_days_test
             pet_places_test pet_config_test)
    add_executable(${test} ${SHARED}/sim/${test}.c)
    target_link_libraries(${test} PRIVATE pet_app m)
    set_target_properties(${test} PROPERTIES RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/tests)
endforeach()
