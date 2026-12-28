#!/bin/bash
set -eu
# Standard Android NDK toolchain, Rust target installed with rustup.
: "${ANDROID_NDK_HOME:?Point ANDROID_NDK_HOME to an Android NDK installation}"
cc=( "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android35-clang )
cargo build --release --target aarch64-linux-android
"${cc[0]}" -shared -fPIC -O2 src/bridge.c target/aarch64-linux-android/release/libdictate.a \
  -Wl,--exclude-libs,ALL,--gc-sections,-z,max-page-size=16384,-soname,libvoice.so -s -llog -ldl -lm \
  -o src/main/jniLibs/arm64-v8a/libvoice.so
