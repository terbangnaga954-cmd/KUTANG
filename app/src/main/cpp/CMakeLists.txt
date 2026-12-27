cmake_minimum_required(VERSION 3.22.1)
project("tun2socks")

set(HEV_DIR "${CMAKE_CURRENT_SOURCE_DIR}/hev-socks5-tunnel")
if(NOT EXISTS "${HEV_DIR}/src/hev-main.c")
    message(FATAL_ERROR "hev-socks5-tunnel source tidak ditemukan di ${HEV_DIR}. Clone/submodule dulu sebelum assembleDebug.")
endif()

file(GLOB_RECURSE HEV_SOURCES
    "${HEV_DIR}/src/*.c"
    "${HEV_DIR}/third-party/lwip/src/core/*.c"
    "${HEV_DIR}/third-party/lwip/src/core/ipv4/*.c"
    "${HEV_DIR}/third-party/lwip/src/core/ipv6/*.c"
    "${HEV_DIR}/third-party/lwip/src/netif/*.c"
)

add_library(tun2socks SHARED
    kutang_tun.cpp
    ${HEV_SOURCES}
)

target_include_directories(tun2socks PRIVATE
    "${HEV_DIR}/src"
    "${HEV_DIR}/third-party/lwip/src/include"
    "${HEV_DIR}/third-party/yaml/include"
)

target_compile_definitions(tun2socks PRIVATE
    ENABLE_NETIF_driver=1
)

find_library(log-lib log)
target_link_libraries(tun2socks ${log-lib})
