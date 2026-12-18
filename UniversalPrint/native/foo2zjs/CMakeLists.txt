cmake_minimum_required(VERSION 3.22.1)
project(foo2zjs_android C)

add_library(foo2zjs SHARED
    foo2zjs.c
    jbig.c
    jbig_ar.c
    foo2zjs_jni.c
)

target_compile_features(foo2zjs PRIVATE c_std_11)
target_compile_options(foo2zjs PRIVATE -O2 -Wall -Wno-unused-parameter)
target_link_libraries(foo2zjs log)
