#!/bin/sh
set -eu
export PATH="$HOME/.cargo/bin:$PATH"
cd "$(dirname "$0")/.."
if [ "${PLATFORM_NAME:-iphonesimulator}" = "iphoneos" ]; then
  requested_targets=aarch64-apple-ios
else
  requested_targets=""
  requested_archs=${ARCHS:-$(uname -m)}
  for requested_arch in $requested_archs; do
    case "$requested_arch" in
      arm64) requested_targets="$requested_targets aarch64-apple-ios-sim" ;;
      x86_64) requested_targets="$requested_targets x86_64-apple-ios" ;;
      *) printf 'Unsupported simulator architecture: %s\n' "$requested_arch" >&2; exit 1 ;;
    esac
  done
fi
for rust_target in $requested_targets; do
  cargo build --manifest-path rnote-ios-core/Cargo.toml --target "$rust_target" --release --locked
done
