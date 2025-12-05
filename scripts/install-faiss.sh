#!/bin/bash
#
# Install FAISS library from source
#

set -e

echo "Installing FAISS from source..."

# Determine OS
OS="$(uname -s)"

# Install dependencies
if [ "$OS" = "Linux" ]; then
    echo "Detected Linux"
    sudo apt-get update
    sudo apt-get install -y build-essential cmake libopenblas-dev python3-dev
elif [ "$OS" = "Darwin" ]; then
    echo "Detected macOS"
    brew install cmake openblas libomp
    echo "Installed OpenMP library (libomp) for macOS"
else
    echo "Unsupported OS: $OS"
    exit 1
fi

# Clone FAISS
FAISS_DIR="/tmp/faiss-build"
rm -rf "$FAISS_DIR"
git clone https://github.com/facebookresearch/faiss.git "$FAISS_DIR"
cd "$FAISS_DIR"

# Build FAISS
echo "Building FAISS..."

# macOS-specific: Set OpenMP paths for FAISS build
if [ "$OS" = "Darwin" ]; then
    if [ -d "/opt/homebrew/opt/libomp" ]; then
        # Apple Silicon
        OPENMP_ROOT="/opt/homebrew/opt/libomp"
    elif [ -d "/usr/local/opt/libomp" ]; then
        # Intel Mac
        OPENMP_ROOT="/usr/local/opt/libomp"
    fi

    if [ -n "$OPENMP_ROOT" ]; then
        echo "Configuring FAISS with OpenMP from: $OPENMP_ROOT"
        cmake -B build \
            -DFAISS_ENABLE_GPU=OFF \
            -DFAISS_ENABLE_PYTHON=OFF \
            -DBUILD_TESTING=OFF \
            -DCMAKE_BUILD_TYPE=Release \
            -DOpenMP_ROOT="$OPENMP_ROOT" \
            -DOpenMP_C_FLAGS="-Xpreprocessor -fopenmp -I${OPENMP_ROOT}/include" \
            -DOpenMP_C_LIB_NAMES="omp" \
            -DOpenMP_CXX_FLAGS="-Xpreprocessor -fopenmp -I${OPENMP_ROOT}/include" \
            -DOpenMP_CXX_LIB_NAMES="omp" \
            -DOpenMP_omp_LIBRARY="${OPENMP_ROOT}/lib/libomp.dylib" \
            .
    else
        echo "Warning: OpenMP not found, building without OpenMP support"
        cmake -B build \
            -DFAISS_ENABLE_GPU=OFF \
            -DFAISS_ENABLE_PYTHON=OFF \
            -DBUILD_TESTING=OFF \
            -DCMAKE_BUILD_TYPE=Release \
            .
    fi
else
    # Linux build
    cmake -B build \
        -DFAISS_ENABLE_GPU=OFF \
        -DFAISS_ENABLE_PYTHON=OFF \
        -DBUILD_TESTING=OFF \
        -DCMAKE_BUILD_TYPE=Release \
        .
fi

cmake --build build --parallel $(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)

# Install
echo "Installing FAISS..."
sudo cmake --install build

echo "FAISS installed successfully!"
echo ""
echo "To verify installation:"
echo "  pkg-config --modversion faiss"
