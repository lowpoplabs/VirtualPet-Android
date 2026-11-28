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

# LVGL and the shared code keep each source file's name for their messages.
# Left alone that is the whole path of wherever this was built, which says
# something of the builder's computer and makes two builds of the same commit
# differ. Shorten it to the path from the project's top.
get_filename_component(PROJECT_TOP ${CMAKE_CURRENT_SOURCE_DIR}/../../../.. ABSOLUTE)
add_compile_options(-ffile-prefix-map=${PROJECT_TOP}/=)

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

add_library(pet SHARED pet_host.c pet_sense.c)
target_compile_definitions(pet PRIVATE SHARED_VERSION="${SHARED_VERSION}")
target_link_libraries(pet PRIVATE pet_app lvgl android log m)
# For pet_view.h alone, which the shared code keeps to itself: a watch that
# mirrors a phone's pet draws it with no pet of its own (see pet_host.c).
target_include_directories(pet PRIVATE ${SHARED}/app/src)

# The watch project's own checks, built for Android. They are not part of
# the app: test.ps1 copies them to a phone and runs them there.
foreach(test food_test pet_core_test pet_brain_test pet_growth_test pet_days_test
             pet_places_test pet_config_test pet_hearing_test pet_ui_test
             pet_exchange_test pet_link_test)
    add_executable(${test} ${SHARED}/sim/${test}.c)
    target_link_libraries(${test} PRIVATE pet_app m)
    set_target_properties(${test} PROPERTIES RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/tests)
endforeach()
