# The pet's native library: the shared C core from the VirtualPet submodule,
# with the glue that lets Kotlin call it.
cmake_minimum_required(VERSION 3.22)
project(pet C)

set(CMAKE_C_STANDARD 11)

# The submodule, from pet/src/main/cpp.
set(SHARED ${CMAKE_CURRENT_SOURCE_DIR}/../../../../VirtualPet)
if(NOT EXISTS ${SHARED}/app/include/pet_app.h)
    message(FATAL_ERROR "The VirtualPet folder is empty. Run: git submodule update --init")
endif()

# The version of the shared code this is pinned to, from the watch project's own file.
file(STRINGS ${SHARED}/firmware/version.txt SHARED_VERSION LIMIT_COUNT 1)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${SHARED}/firmware/version.txt)

# So far only the food classifier, to prove the shared code builds here. The rest follows.
add_library(pet SHARED
    pet_jni.c
    ${SHARED}/app/src/pet_food.c
)
target_include_directories(pet PRIVATE ${SHARED}/app/include)
target_compile_definitions(pet PRIVATE SHARED_VERSION="${SHARED_VERSION}")
