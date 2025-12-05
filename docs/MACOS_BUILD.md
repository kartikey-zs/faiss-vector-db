# macOS Build Instructions

## Prerequisites for macOS

On macOS, you need to install some additional dependencies due to Apple Clang not supporting OpenMP by default.

### Install Dependencies

```bash
# Install Homebrew if you don't have it
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"

# Install required dependencies
brew install cmake openblas libomp

# Optional: Install FAISS via Homebrew (easier than building from source)
brew install faiss
```

### Option 1: Use Pre-built FAISS (Recommended for macOS)

```bash
# Install FAISS from Homebrew
brew install faiss

# Build the Java wrapper
cd /path/to/faiss-java
./gradlew build
```

### Option 2: Build FAISS from Source

If you need to build FAISS from source on macOS:

```bash
# Install dependencies
brew install cmake openblas libomp llvm

# Clone FAISS
git clone https://github.com/facebookresearch/faiss.git
cd faiss

# Build with OpenMP support
cmake -B build \
    -DFAISS_ENABLE_GPU=OFF \
    -DFAISS_ENABLE_PYTHON=OFF \
    -DBUILD_TESTING=OFF \
    -DCMAKE_BUILD_TYPE=Release \
    -DOpenMP_ROOT=/opt/homebrew/opt/libomp \
    .

cmake --build build --parallel $(sysctl -n hw.ncpu)
sudo cmake --install build
```

## Building the Java JNI Wrapper

Once FAISS is installed, build the Java wrapper:

```bash
cd /path/to/faiss-java

# Clean previous builds (if any)
./gradlew clean

# Build everything
./gradlew build

# Run demo to verify it works
./gradlew runDemo
```

## Troubleshooting

### Error: Could NOT find OpenMP

If you see:
```
CMake Error: Could NOT find OpenMP_CXX
```

**Solution:**
```bash
# Install libomp
brew install libomp

# Verify installation
ls /opt/homebrew/opt/libomp  # Apple Silicon
# or
ls /usr/local/opt/libomp     # Intel Mac

# Try building again
./gradlew clean build
```

### Error: Could NOT find faiss

If CMake can't find FAISS:

**Solution 1 - Use Homebrew FAISS:**
```bash
brew install faiss
./gradlew build
```

**Solution 2 - Set CMake prefix path:**
```bash
export CMAKE_PREFIX_PATH=/opt/homebrew:$CMAKE_PREFIX_PATH
./gradlew build
```

**Solution 3 - Specify FAISS location:**
```bash
# If you built FAISS from source
export FAISS_DIR=/usr/local/lib/cmake/faiss
./gradlew build
```

### Error: Library not loaded: libfaiss.dylib

If you get a runtime error about missing libraries:

```bash
# Add library path to environment
export DYLD_LIBRARY_PATH=/opt/homebrew/lib:$DYLD_LIBRARY_PATH

# Or if FAISS is in /usr/local
export DYLD_LIBRARY_PATH=/usr/local/lib:$DYLD_LIBRARY_PATH

# Run your application
./gradlew runDemo
```

### Apple Silicon (M1/M2/M3) Specific Issues

On Apple Silicon Macs, make sure you're using ARM64 versions:

```bash
# Check your architecture
uname -m
# Should show: arm64

# Make sure Homebrew is ARM64
which brew
# Should show: /opt/homebrew/bin/brew

# Verify Java is ARM64
java -version
file $(which java)
```

## Environment Variables for macOS

Add these to your `~/.zshrc` or `~/.bash_profile`:

```bash
# For Apple Silicon
export DYLD_LIBRARY_PATH=/opt/homebrew/lib:$DYLD_LIBRARY_PATH
export CMAKE_PREFIX_PATH=/opt/homebrew:$CMAKE_PREFIX_PATH

# For Intel Mac
# export DYLD_LIBRARY_PATH=/usr/local/lib:$DYLD_LIBRARY_PATH
# export CMAKE_PREFIX_PATH=/usr/local:$CMAKE_PREFIX_PATH
```

## Quick Start Script for macOS

Here's a complete setup script:

```bash
#!/bin/bash
set -e

echo "Setting up FAISS Java on macOS..."

# Install dependencies
brew install cmake openblas libomp faiss

# Clone and build
git clone https://github.com/yourusername/faiss-java.git
cd faiss-java

# Build
./gradlew clean build

# Run demo
./gradlew runDemo

echo "Setup complete!"
```

## Verifying Installation

After successful build:

```bash
# Check native library was built
ls -lh build/native/libfaiss_jni.dylib

# Run tests
./gradlew test

# Run demo
./gradlew runDemo
```

## Performance Notes for macOS

- Apple Silicon (M1/M2/M3) has excellent performance for FAISS
- OpenMP provides good parallelization on both Intel and ARM Macs
- For best performance, use HNSW or IVF indexes
- Exact search (IndexFlatL2) is still very fast on M1/M2/M3

## Need Help?

If you're still having issues:

1. Check the logs: `cat build/native/CMakeOutput.log`
2. Verify dependencies: `brew list | grep -E 'faiss|libomp|openblas'`
3. Check Java version: `java -version` (should be 11+)
4. Open an issue with the full error message
