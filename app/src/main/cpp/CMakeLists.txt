cmake_minimum_required(VERSION 3.22.1)

project("tenvaddemo")

# Add our JNI library (without FMOD native code)
add_library(${CMAKE_PROJECT_NAME} SHARED
    native-lib.cpp
)

# Include headers
target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
    ${CMAKE_SOURCE_DIR}
)

# Import pre-built ten_vad library
add_library(ten_vad SHARED IMPORTED)
set_target_properties(ten_vad PROPERTIES IMPORTED_LOCATION
    ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libten_vad.so)

# Link libraries
target_link_libraries(${CMAKE_PROJECT_NAME}
    android
    log
    ten_vad
)
