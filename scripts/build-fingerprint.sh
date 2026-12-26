#!/usr/bin/env bash
# Android's rust-std targets ship separately from the NDK linker.
set -euo pipefail
sdk=$1
out=$2
mkdir -p "$out"
version=$3
case "$(uname -s)" in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) echo "Build with macOS or Linux and Android NDK $version." >&2; exit 1 ;;
esac
toolchain="$sdk/ndk/$version/toolchains/llvm/prebuilt/$host/bin"
if [[ ! -d "$toolchain" ]]; then
    echo "Install Android NDK $version with SDK Manager." >&2
    exit 1
fi
cd "$(dirname "$0")/../native/fingerprint"
export CARGO_TARGET_DIR="$out/../cargo"
export PATH="$HOME/.cargo/bin:$PATH"
build_abi() {
    local target=$1 abi=$2 clang=$3
    local linker_var="CARGO_TARGET_$(echo "$target" | tr 'a-z-' 'A-Z_')_LINKER"
    env "$linker_var=$toolchain/${clang}29-clang" \
        RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" \
        cargo build --locked --release --target "$target"
    mkdir -p "$out/$abi"
    cp "$CARGO_TARGET_DIR/$target/release/libswipetune_audio.so" "$out/$abi/"
}
build_abi aarch64-linux-android arm64-v8a aarch64-linux-android
build_abi armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi
build_abi x86_64-linux-android x86_64 x86_64-linux-android
build_abi i686-linux-android x86 i686-linux-android
