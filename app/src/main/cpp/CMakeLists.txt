cmake_minimum_required(VERSION 3.22.1)
project("cubiomes_jni" C)

set(CUBIOMES_DIR "${CMAKE_CURRENT_SOURCE_DIR}/cubiomes")

add_library(cubiomes_jni SHARED
    cubiomes_jni.c
    ${CUBIOMES_DIR}/biomenoise.c
    ${CUBIOMES_DIR}/biomes.c
    ${CUBIOMES_DIR}/finders.c
    ${CUBIOMES_DIR}/generator.c
    ${CUBIOMES_DIR}/layers.c
    ${CUBIOMES_DIR}/noise.c
    ${CUBIOMES_DIR}/quadbase.c
    ${CUBIOMES_DIR}/util.c
)

target_include_directories(cubiomes_jni PRIVATE ${CUBIOMES_DIR})
target_compile_options(cubiomes_jni PRIVATE -O3 -fwrapv -Wno-unused-parameter -Wno-sign-compare)

find_library(log-lib log)
target_link_libraries(cubiomes_jni ${log-lib} m)
