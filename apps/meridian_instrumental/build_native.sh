#!/usr/bin/env bash
set -euo pipefail

# Cross-compile libmeridian_instrumental.so for Android arm64-v8a & armeabi-v7a
# Matches meridian-data/.github/workflows/build-plugins.yml NDK conventions (16KB page size).

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CPP_SRC="$SCRIPT_DIR/src/main/cpp/meridian_engine_jni.cpp"
NDK_DIR="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "$NDK_DIR" ] || [ ! -d "$NDK_DIR" ]; then
  NDK_DIR="$(ls -1d "${ANDROID_HOME:-$ANDROID_SDK_ROOT}"/ndk/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [ -z "$NDK_DIR" ] || [ ! -d "$NDK_DIR" ]; then
  echo "Android NDK not found. Set ANDROID_NDK_HOME." >&2
  exit 1
fi

TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin"

build_abi() {
  local abi="$1"
  local compiler="$2"
  local out_dir="$SCRIPT_DIR/src/main/jniLibs/$abi"
  mkdir -p "$out_dir"
  "$TOOLCHAIN/$compiler" -shared -fPIC -O3 -std=c++17 -fno-exceptions -fno-rtti \
    "$CPP_SRC" -lm -ldl -static-libstdc++ -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 \
    -o "$out_dir/libmeridian_instrumental.so"
  ls -lh "$out_dir/libmeridian_instrumental.so"
}

build_abi "arm64-v8a" "aarch64-linux-android26-clang++"
build_abi "armeabi-v7a" "armv7a-linux-androideabi26-clang++"
