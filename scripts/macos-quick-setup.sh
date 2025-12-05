#!/bin/bash
#
# Quick setup script for macOS users
#

set -e

echo "=========================================="
echo "FAISS Java - macOS Quick Setup"
echo "=========================================="
echo ""

# Check if Homebrew is installed
if ! command -v brew &> /dev/null; then
    echo "Error: Homebrew is not installed."
    echo "Please install Homebrew first:"
    echo "  /bin/bash -c \"\$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)\""
    exit 1
fi

echo "Step 1: Installing dependencies via Homebrew..."
echo "This will install: cmake, openblas, libomp, and faiss"
echo ""

brew install cmake openblas libomp faiss

echo ""
echo "Step 2: Verifying installation..."
echo ""

# Check FAISS
if brew list faiss &> /dev/null; then
    echo "✓ FAISS installed successfully"
    FAISS_VERSION=$(brew info faiss --json | grep -o '"version":"[^"]*' | cut -d'"' -f4)
    echo "  Version: $FAISS_VERSION"
else
    echo "✗ FAISS installation failed"
    exit 1
fi

# Check OpenMP
if [ -d "/opt/homebrew/opt/libomp" ] || [ -d "/usr/local/opt/libomp" ]; then
    echo "✓ OpenMP (libomp) installed successfully"
else
    echo "✗ OpenMP installation failed"
    exit 1
fi

echo ""
echo "Step 3: Setting up environment variables..."
echo ""

# Detect architecture
ARCH=$(uname -m)
if [ "$ARCH" = "arm64" ]; then
    BREW_PREFIX="/opt/homebrew"
else
    BREW_PREFIX="/usr/local"
fi

cat << EOF

Add these to your ~/.zshrc or ~/.bash_profile:

export DYLD_LIBRARY_PATH=${BREW_PREFIX}/lib:\$DYLD_LIBRARY_PATH
export CMAKE_PREFIX_PATH=${BREW_PREFIX}:\$CMAKE_PREFIX_PATH

Or run this command to add them now:

cat << 'ENVEOF' >> ~/.zshrc
# FAISS Java environment
export DYLD_LIBRARY_PATH=${BREW_PREFIX}/lib:\$DYLD_LIBRARY_PATH
export CMAKE_PREFIX_PATH=${BREW_PREFIX}:\$CMAKE_PREFIX_PATH
ENVEOF

source ~/.zshrc

EOF

echo ""
echo "Step 4: Building FAISS Java wrapper..."
echo ""

# Get script directory
SCRIPT_DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
PROJECT_DIR="$( cd "$SCRIPT_DIR/.." && pwd )"

cd "$PROJECT_DIR"

# Clean previous builds
echo "Cleaning previous builds..."
./gradlew clean

# Build
echo "Building project..."
./gradlew build

if [ $? -eq 0 ]; then
    echo ""
    echo "=========================================="
    echo "✓ BUILD SUCCESSFUL!"
    echo "=========================================="
    echo ""
    echo "You can now run the demo:"
    echo "  ./gradlew runDemo"
    echo ""
    echo "Or run tests:"
    echo "  ./gradlew test"
    echo ""
else
    echo ""
    echo "=========================================="
    echo "✗ BUILD FAILED"
    echo "=========================================="
    echo ""
    echo "Please check the error messages above."
    echo "For help, see docs/MACOS_BUILD.md"
    echo ""
    exit 1
fi
