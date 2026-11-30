cmake_minimum_required(VERSION 3.22.1)
project(blackbox LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_package(shadowhook REQUIRED CONFIG)
find_package(xdl REQUIRED CONFIG)

add_library(blackbox SHARED
    BoxCore.cpp
    hidden_api.cpp
    IO.cpp
    Hook/BaseHook.cpp
    Hook/BinderHook.cpp
    Hook/DexFileHook.cpp
    Hook/EglThrottleHook.cpp
    Hook/FileSystemHook.cpp
    Hook/UnixFileSystemHook.cpp
    Hook/VCloudSettingsHook.cpp
    Hook/VMClassLoaderHook.cpp
    JniHook/JniHook.cpp
    Utils/AntiDetection.cpp
    Utils/HexDump.cpp
    Utils/NativePathRouter.cpp
    Utils/ShadowHookSupport.cpp
    Utils/VirtualSpoof.cpp
)

target_include_directories(blackbox BEFORE PRIVATE
    $<TARGET_PROPERTY:xdl::xdl,INTERFACE_INCLUDE_DIRECTORIES>
    $<TARGET_PROPERTY:shadowhook::shadowhook,INTERFACE_INCLUDE_DIRECTORIES>
)

target_include_directories(blackbox PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_compile_options(blackbox PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
    -Wno-error=format-security
    -fvisibility=hidden
    -ffunction-sections
    -fdata-sections
    -fno-rtti
)

target_link_options(blackbox PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
    $<$<CONFIG:Release>:-Wl,--strip-all>
)

target_link_libraries(blackbox PRIVATE
    shadowhook::shadowhook
    xdl::xdl
    log
    android
    z
)

# Standalone PIE helper packaged as libant_shell_exec.so inside nativeLibraryDir so
# rooted ADB sessions (UID 0, e.g. VMOS Cloud without su) can drop to UID 2000 BEFORE
# app_process opens /dev/binder.
add_executable(ant_shell_exec ShellUidExec.cpp)
set_target_properties(ant_shell_exec PROPERTIES
    PREFIX "lib"
    SUFFIX ".so"
    OUTPUT_NAME "ant_shell_exec"
)
target_compile_options(ant_shell_exec PRIVATE
    -Wall
    -Wextra
    -ffunction-sections
    -fdata-sections
    -fno-rtti
    -fno-exceptions
)
target_link_options(ant_shell_exec PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
    $<$<CONFIG:Release>:-Wl,--strip-all>
)
