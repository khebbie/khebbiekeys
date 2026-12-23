#!/usr/bin/env bash
# Builds the host llama.cpp library (once) and the llama_prompt_runner executable.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
LLAMA="$REPO/native/third_party/llama.cpp"
BUILD="${KHEBBIE_LLAMA_HOST_BUILD:-/tmp/khebbie-llama-host}"

if [ ! -f "$BUILD/bin/libllama.so" ] && [ ! -f "$BUILD/bin/libllama.dylib" ]; then
  cmake -S "$LLAMA" -B "$BUILD" \
    -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF \
    -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_COMMON=OFF \
    -DGGML_OPENMP=OFF >/dev/null
  cmake --build "$BUILD" --target llama ggml -j 8 >/dev/null
fi

g++ -O2 -std=c++17 \
  -I "$LLAMA/include" -I "$LLAMA/ggml/include" \
  "$HERE/llama_prompt_runner.cpp" -o "$BUILD/llama_prompt_runner" \
  -L "$BUILD/bin" -lllama -lggml -lggml-base -lggml-cpu \
  -Wl,-rpath,"$BUILD/bin"
echo "$BUILD/llama_prompt_runner"
