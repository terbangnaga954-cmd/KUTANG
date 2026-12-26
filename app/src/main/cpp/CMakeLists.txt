cmake_minimum_required(VERSION 3.22.1)
project("kutang_tun2socks")

add_library(
    tun2socks
    SHARED
    kutang_tun.cpp
)

find_library(log-lib log)

target_link_libraries(
    tun2socks
    ${log-lib}
)
