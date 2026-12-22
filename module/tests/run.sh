#!/bin/sh
# Builds and runs the host tests, no phone needed.
set -e
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
CXX=${CXX:-g++}
$CXX -O1 -fPIC -shared -fno-inline -fsemantic-interposition -Wl,-z,relro,-z,now fake.cpp -o "$out/libfake.so"
$CXX -std=c++20 -g -Wall -Wextra -Werror -fsanitize=address,undefined test.cpp -L"$out" -lfake -Wl,-rpath,"$out" -o "$out/test"
"$out/test"
