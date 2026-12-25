cmake_minimum_required(VERSION 3.22.1)
project(anipresence_discord CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# DISCORD_SDK_REAL=ON when android/app/libs/discord_partner_sdk.aar exists
# (set from Gradle). The real bridge links the official Discord Social SDK
# via Prefab; otherwise a stub with identical JNI symbols is built so the
# app still compiles/runs (presence reports "SDK not bundled").
option(DISCORD_SDK_REAL "Build against the real Discord Social SDK" OFF)

if(DISCORD_SDK_REAL)
    find_package(discord_partner_sdk REQUIRED CONFIG)
    add_library(anipresence_discord SHARED presence_bridge.cpp)
    target_link_libraries(anipresence_discord PRIVATE
        discord_partner_sdk::discord_partner_sdk
        android
        log
    )
else()
    add_library(anipresence_discord SHARED presence_bridge_stub.cpp)
    target_link_libraries(anipresence_discord PRIVATE android log)
    message(STATUS "AniPresence: building STUB Discord bridge (no discord_partner_sdk.aar)")
endif()
