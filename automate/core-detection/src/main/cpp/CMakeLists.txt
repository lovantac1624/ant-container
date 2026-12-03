cmake_minimum_required(VERSION 3.22.1)
project(automate_vision C)

add_library(automate_vision SHARED
    automate_vision.c
)

target_compile_options(automate_vision PRIVATE
    -std=c11
    -O3
    -fvisibility=hidden
    -ffunction-sections
    -fdata-sections
    -Wall
    -Wextra
)

target_link_options(automate_vision PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
)

target_link_libraries(automate_vision
    jnigraphics
    m
    log
)
