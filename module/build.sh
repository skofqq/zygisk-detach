#!/bin/bash
# Builds out/zygisk-detach-module-<version>.zip. Needs ANDROID_NDK_HOME, Rust and zip.
set -euo pipefail
cd "$(dirname "$0")"
API=24
NDK=${ANDROID_NDK_HOME:?set it to the Android NDK folder}
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
version=$(sed -n 's/^version=//p' template/module.prop)

rm -rf ./out
mkdir -p out/zip/zygisk
cp -r template/. out/zip/
cp LICENSE NOTICE out/zip/

# abi for zygisk, Magisk's $ARCH, Rust target, clang target
while read -r abi arch rust clang; do
	"$BIN/clang++" --target="$clang$API" -std=c++20 -O2 -Wall -Wextra -Wno-unused-parameter -Werror=format \
		-fPIC -shared -fvisibility=hidden -fno-exceptions -fno-rtti -fno-threadsafe-statics -nostdlib++ \
		-Wl,-z,max-page-size=16384 -Wl,--gc-sections -Wl,--no-undefined -s \
		zygisk/module.cpp -llog -ldl -o "out/zip/zygisk/$abi.so"
	env_name=$(echo "$rust" | tr 'a-z-' 'A-Z_')
	export "CARGO_TARGET_${env_name}_LINKER=$BIN/clang"
	export "CARGO_TARGET_${env_name}_RUSTFLAGS=-Clink-arg=--target=$clang$API -Clink-arg=-Wl,-z,max-page-size=16384"
	(cd cli && cargo build --release --locked --target "$rust")
	mkdir -p "out/zip/bin/$arch"
	cp "cli/target/$rust/release/detach" "out/zip/bin/$arch/detach"
done <<-EOF
	arm64-v8a arm64 aarch64-linux-android aarch64-linux-android
	armeabi-v7a arm armv7-linux-androideabi armv7a-linux-androideabi
	x86_64 x64 x86_64-linux-android x86_64-linux-android
	x86 x86 i686-linux-android i686-linux-android
EOF

(cd out/zip && zip -qr9 "../zygisk-detach-module-$version.zip" .)
rm -rf ./out/zip
ls -l out
