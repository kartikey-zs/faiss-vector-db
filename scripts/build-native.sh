#!/bin/bash
#
# Build native JNI library
#

set -e

echo "Building FAISS JNI native library..."

# Create build directory
mkdir -p build/native
cd build/native

# Configure with CMake
echo "Configuring with CMake..."
cmake ../..

# Build
echo "Building..."
CORES=$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)
cmake --build . --parallel $CORES

echo ""
echo "Build complete!"
echo "Native library location: $(pwd)"
ls -lh libfaiss_jni.* 2>/dev/null || ls -lh faiss_jni.dll 2>/dev/null || true
