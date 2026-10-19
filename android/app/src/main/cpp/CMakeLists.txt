# Builds the JNI shim and links the Rust core built by scripts/build-core.sh.
cmake_minimum_required(VERSION 3.22.1)
project(rnote_jni C)

set(RUST_LIB_DIR
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../rnote-android-core/target/aarch64-linux-android/release")

add_library(rnote_core STATIC IMPORTED)
set_target_properties(rnote_core PROPERTIES IMPORTED_LOCATION
                                            "${RUST_LIB_DIR}/librnote_android_core.a")

add_library(rnote_jni SHARED rnote_jni.c)
target_link_libraries(rnote_jni rnote_core log dl m)
