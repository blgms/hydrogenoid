cmake_minimum_required(VERSION 3.22.1)
project(audioengine CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(audioengine SHARED audio_engine.cpp)

target_link_libraries(audioengine oboe::oboe android log)
