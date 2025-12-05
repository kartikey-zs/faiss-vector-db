cmake_minimum_required(VERSION 3.17)
project(faiss_jni)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# macOS specific: Find OpenMP installed via Homebrew
if(APPLE)
    # Try to find OpenMP from Homebrew
    if(EXISTS "/opt/homebrew/opt/libomp")
        # Apple Silicon
        set(OpenMP_ROOT "/opt/homebrew/opt/libomp")
        set(OpenMP_C_FLAGS "-Xpreprocessor -fopenmp -I/opt/homebrew/opt/libomp/include")
        set(OpenMP_C_LIB_NAMES "omp")
        set(OpenMP_CXX_FLAGS "-Xpreprocessor -fopenmp -I/opt/homebrew/opt/libomp/include")
        set(OpenMP_CXX_LIB_NAMES "omp")
        set(OpenMP_omp_LIBRARY "/opt/homebrew/opt/libomp/lib/libomp.dylib")
    elseif(EXISTS "/usr/local/opt/libomp")
        # Intel Mac
        set(OpenMP_ROOT "/usr/local/opt/libomp")
        set(OpenMP_C_FLAGS "-Xpreprocessor -fopenmp -I/usr/local/opt/libomp/include")
        set(OpenMP_C_LIB_NAMES "omp")
        set(OpenMP_CXX_FLAGS "-Xpreprocessor -fopenmp -I/usr/local/opt/libomp/include")
        set(OpenMP_CXX_LIB_NAMES "omp")
        set(OpenMP_omp_LIBRARY "/usr/local/opt/libomp/lib/libomp.dylib")
    endif()

    # Add OpenMP flags to compiler
    if(OpenMP_CXX_FLAGS)
        set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} ${OpenMP_CXX_FLAGS}")
        link_directories(${OpenMP_ROOT}/lib)
    endif()
endif()

# Find JNI
find_package(JNI REQUIRED)
include_directories(${JNI_INCLUDE_DIRS})

# Find FAISS library
find_package(faiss REQUIRED)

# Source files
set(SOURCES
    src/main/cpp/faiss_jni.cpp
    src/main/cpp/index_wrapper.cpp
    src/main/cpp/exception_handler.cpp
)

# Include directories
include_directories(
    ${CMAKE_CURRENT_SOURCE_DIR}/src/main/cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/main/cpp/generated
)

# Create shared library
add_library(faiss_jni SHARED ${SOURCES})

# Link libraries
target_link_libraries(faiss_jni
    PRIVATE
    ${JNI_LIBRARIES}
    faiss
)

# Link OpenMP on macOS if found
if(APPLE AND OpenMP_omp_LIBRARY)
    target_link_libraries(faiss_jni PRIVATE ${OpenMP_omp_LIBRARY})
endif()

# Compiler flags
if(CMAKE_CXX_COMPILER_ID MATCHES "GNU|Clang")
    if(APPLE)
        # macOS: Avoid -march=native which can cause issues
        target_compile_options(faiss_jni PRIVATE
            -Wall
            -Wextra
            -O3
        )
    else()
        # Linux: Use full optimization
        target_compile_options(faiss_jni PRIVATE
            -Wall
            -Wextra
            -O3
            -march=native
            -ffast-math
        )
    endif()
endif()

if(MSVC)
    target_compile_options(faiss_jni PRIVATE
        /W4
        /O2
        /arch:AVX2
    )
endif()

# Install rules
install(TARGETS faiss_jni
    LIBRARY DESTINATION lib
    RUNTIME DESTINATION bin
    ARCHIVE DESTINATION lib
)

# Optional: GPU support
option(FAISS_ENABLE_GPU "Enable GPU support" OFF)
if(FAISS_ENABLE_GPU)
    find_package(CUDA REQUIRED)
    include_directories(${CUDA_INCLUDE_DIRS})
    target_sources(faiss_jni PRIVATE src/main/cpp/gpu_wrapper.cpp)
    target_link_libraries(faiss_jni PRIVATE ${CUDA_LIBRARIES})
    add_definitions(-DFAISS_GPU_ENABLED)
endif()

# Testing
enable_testing()
