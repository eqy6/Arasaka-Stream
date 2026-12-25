cmake_minimum_required(VERSION 3.22.1)
project(arasaka_discord CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# SDK Discord fourni par l'AAR (app/libs/discord_partner_sdk.aar) via Prefab
find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(arasaka_discord SHARED discord_bridge.cpp)
target_link_libraries(arasaka_discord discord_partner_sdk::discord_partner_sdk log)
