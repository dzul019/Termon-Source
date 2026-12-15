cmake_minimum_required(VERSION 3.18.1)

project("thermald_native")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -fvisibility=hidden -fexceptions -Wall -O3")

option(USE_OLLVM "Enable OLLVM obfuscation (flatten, sub, bcf)" OFF)
if(USE_OLLVM)
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -mllvm -fla -mllvm -sub -mllvm -bcf")
    add_definitions(-DOLLVM_OBFUSCATE_ENABLED)
endif()

add_library(
    thermald_native
    SHARED
    native-lib.cpp
    root/root_daemon.cpp
    root/command_mapper.cpp
    root/shell_bridge.cpp
    root/thermal_native.cpp
    root/gpu_native.cpp
    root/encrypt.cpp
    root/security_scanner.cpp
    root/sysopt.cpp
    root/sysman.cpp
    root/hidden_config.cpp
    root/uinput_engine.cpp
    root/process_profiler.cpp
    root/sysman_extended.cpp
    root/agent_bridge.cpp
    anti/anti_debug.cpp
    anti/anti_frida.cpp
    anti/anti_hook.cpp
    anti/anti_ptrace.cpp
    anti/integrity.cpp
    anti/self_destruct.cpp
)

target_include_directories(
    thermald_native
    PRIVATE
    ${CMAKE_SOURCE_DIR}/include
    ${CMAKE_SOURCE_DIR}/anti
    ${CMAKE_SOURCE_DIR}/root
)

add_executable(
    thermald_daemon
    daemon/thermald_daemon.c
)

target_link_libraries(thermald_daemon log)

find_library(log-lib log)
target_link_libraries(thermald_native ${log-lib})

if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_link_options(thermald_native PRIVATE "-Wl,-z,max-page-size=16384")
target_link_options(thermald_daemon PRIVATE "-Wl,-z,max-page-size=16384")
endif()
