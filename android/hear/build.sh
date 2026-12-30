#!/bin/sh
# Makes libears.so for both kinds of processor. See README.md beside this file.
set -e
cd "$(dirname "$0")"; here=$PWD; t=$(mktemp -d)
git clone -q https://github.com/dkaraush/tinyasr "$t/tinyasr"; cd "$t/tinyasr"; git checkout -q c2e03f26442ab2e4b9e14c3919a85eede2f86d84
rustup target add aarch64-linux-android x86_64-linux-android
bin=$(ls -d "$ANDROID_HOME"/ndk/29.* | tail -1)/toolchains/llvm/prebuilt/linux-x86_64/bin
export RUSTFLAGS="--remap-path-prefix=$HOME=/build --remap-path-prefix=$PWD=/tinyasr"
for x in "aarch64 arm64-v8a" "x86_64 x86_64"; do
  set -- $x
  cargo build -q --release --features c-api --target "$1-linux-android"
  "$bin/$1-linux-android26-clang" -shared -O2 -Wall -fvisibility=hidden -Iinclude "$here/ears.c" -Wl,--gc-sections,-z,max-page-size=16384,--no-undefined,--exclude-libs,ALL,--build-id=none \
    "target/$1-linux-android/release/libtinyasr.a" -lm -llog -ldl -o "$here/../app/src/main/jniLibs/$2/libears.so" -s
done
sha256sum "$here"/../app/src/main/jniLibs/*/libears.so; rm -rf "$t"
