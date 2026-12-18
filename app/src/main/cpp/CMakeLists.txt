cmake_minimum_required(VERSION 3.22.1)
project(pose_input C)

add_library(pose_input SHARED pose_input.c)
target_compile_options(pose_input PRIVATE -O3 -ffp-contract=off)
target_link_libraries(pose_input jnigraphics)
