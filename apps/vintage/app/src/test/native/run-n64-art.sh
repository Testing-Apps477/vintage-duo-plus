#!/bin/sh
# Builds the N64 packs' picture code (art.c) for the desktop and runs n64_art_harness.c under
# AddressSanitizer and UndefinedBehaviorSanitizer. Needs clang, or CC=gcc.
#
#   app/src/test/native/run-n64-art.sh
set -eu
here=$(cd "$(dirname "$0")" && pwd)
cpp=$(cd "$here/../../../.." && pwd)/app/src/main/cpp/n64
out="${TMPDIR:-/tmp}/gbaduo-native-harness"
mkdir -p "$out"
"${CC:-clang}" -g -O1 -fno-omit-frame-pointer -fsanitize=address,undefined -fno-sanitize-recover=undefined -Wall -I"$cpp" \
    "$here/n64_art_harness.c" "$cpp/art.c" -lm -o "$out/n64_art_harness"
ASAN_OPTIONS=detect_leaks=1 UBSAN_OPTIONS=print_stacktrace=1 "$out/n64_art_harness"
