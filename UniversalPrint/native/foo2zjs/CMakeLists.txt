cmake_minimum_required(VERSION 3.22.1)
project(universalprint_native C)

add_library(foo2zjs SHARED
    foo2zjs.c
    jbig.c
    jbig_ar.c
    foo2zjs_jni.c
    hp1005_firmware_converter.c
)
add_library(foo2xqx SHARED
    ../foo2xqx/foo2xqx.c
    ../foo2xqx/foo2xqx_jni.c
    jbig.c
    jbig_ar.c
)
target_include_directories(foo2xqx PRIVATE ../foo2xqx ../foo2zjs)
target_compile_features(foo2zjs PRIVATE c_std_11)
target_compile_features(foo2xqx PRIVATE c_std_11)
target_compile_options(foo2zjs PRIVATE -O2 -Wall -Wno-unused-parameter)
target_compile_options(foo2xqx PRIVATE -O2 -Wall -Wno-unused-parameter)
target_link_libraries(foo2zjs log)
target_link_libraries(foo2xqx log)
