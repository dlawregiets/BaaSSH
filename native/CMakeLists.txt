cmake_minimum_required(VERSION 3.22)
project(baassh-core LANGUAGES C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT DEFINED GHOSTTY_VT_LIB OR NOT DEFINED GHOSTTY_VT_INCLUDE)
    message(FATAL_ERROR "GHOSTTY_VT_LIB and GHOSTTY_VT_INCLUDE are required")
endif()
if(NOT DEFINED LIBSSH2_LIB OR NOT DEFINED LIBSSH2_INCLUDE)
    message(FATAL_ERROR "LIBSSH2_LIB and LIBSSH2_INCLUDE are required")
endif()
if(NOT DEFINED OPENSSL_LIB OR NOT DEFINED OPENSSL_INCLUDE)
    message(FATAL_ERROR "OPENSSL_LIB and OPENSSL_INCLUDE are required")
endif()

add_library(baassh-core SHARED
    src/terminal_jni.c
    src/ssh_jni.c
)

target_include_directories(baassh-core PRIVATE
    ${GHOSTTY_VT_INCLUDE}
    ${LIBSSH2_INCLUDE}
    ${OPENSSL_INCLUDE}
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party
    ${JAVA_HOME}/include
    ${JAVA_HOME}/include/linux
)

target_compile_options(baassh-core PRIVATE
    -O2
    -fvisibility=hidden
    -fstack-protector-strong
    -D_FORTIFY_SOURCE=2
    -Wall
    -Wextra
)

target_link_options(baassh-core PRIVATE
    -Wl,-z,relro,-z,now
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
)

find_library(ANDROID_LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(baassh-core PRIVATE
    ${GHOSTTY_VT_LIB}
    ${LIBSSH2_LIB}
    ${OPENSSL_LIB}
    ${ANDROID_LOG_LIB}
    ${ANDROID_LIB}
    dl
)
