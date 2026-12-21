#!/bin/sh
# Builds ../shirox-core for the Android ABIs and generates its Kotlin bindings.
# Usage: build-core.sh <core dir> <jniLibs out dir> <kotlin out dir>
set -eu
CORE="$1"; JNI="$2"; KT="$3"
export PATH="$HOME/.cargo/bin:/opt/homebrew/opt/rustup/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
cd "$CORE"
# armeabi-v7a matters here: many Android TV boxes run a 32-bit userland on 64-bit chips.
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -P 24 -o "$JNI" build --release
# The release .so is stripped of UniFFI's metadata, so bindings come from the host build.
cargo build --lib
HOSTLIB=target/debug/libshirox_core.dylib
[ -f "$HOSTLIB" ] || HOSTLIB=target/debug/libshirox_core.so
cargo run --features bindgen --bin uniffi-bindgen -- generate --library "$HOSTLIB" --language kotlin --no-format --out-dir "$KT"
