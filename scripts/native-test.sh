#!/usr/bin/env bash
# Compiles and runs the host-side tests for our UxPlay patches and the audio playout buffer.
# Applies all patches to a temporary copy of UxPlay's lib/ so the submodule is untouched.
set -euo pipefail
cd "$(dirname "$0")/.."
UX=app/src/main/cpp/third_party/UxPlay
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
git -C "$UX" archive HEAD lib | tar -x -C "$TMP"
for p in app/src/main/cpp/patches/UxPlay/*.patch; do
  (cd "$TMP" && git apply --unidiff-zero "$OLDPWD/$p")
done
for t in tests/native/test_*.c; do
  cc -std=c99 -Wall -Werror -I"$TMP/lib" "$t" -o "$TMP/test"
  "$TMP/test"
done
# built next to a fake audio_time.h, so the tests control the clock
mkdir "$TMP/audio"
cp app/src/main/cpp/timeline_buffer.h tests/native/fake/audio_time.h "$TMP/audio/"
for t in tests/native/test_*.cpp; do
  c++ -std=c++17 -Wall -Werror -I"$TMP/audio" "$t" -o "$TMP/test"
  "$TMP/test"
done
