#!/bin/sh
# Builds the Android static library that reuses the upstream Rnote drawing core.
set -eu
export PATH="$HOME/.cargo/bin:$PATH"
cd "$(dirname "$0")/.."

: "${ANDROID_HOME:=/opt/homebrew/share/android-commandlinetools}"
: "${ANDROID_NDK_HOME:=$ANDROID_HOME/ndk/28.2.13676358}"
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64/bin"

if [ ! -d "$TOOLCHAIN" ]; then
  echo "Android NDK toolchain not found: $TOOLCHAIN" >&2
  exit 1
fi

export CC_aarch64_linux_android="$TOOLCHAIN/aarch64-linux-android26-clang"
export AR_aarch64_linux_android="$TOOLCHAIN/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN/aarch64-linux-android26-clang"

cargo build --manifest-path rnote-android-core/Cargo.toml --target aarch64-linux-android --release --locked
