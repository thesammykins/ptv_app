#!/usr/bin/env bash
# Builds the planner that every app shares into OUT/PtvBridge.xcframework, for iPhones, iPads and their simulators.
# It needs a Mac with Xcode, and the compiler that tools/install-blood.sh installs. usage: planner-apple.sh OUT
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mkdir -p "$1"
out="$(cd "$1" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

cp -R "$root/blood/apple" "$work/include"
slices=()
for target in ios-arm64 ios-sim-arm64; do
  mkdir "$work/$target"
  (cd "$root/blood" && "$HOME/.blood/bin/blood" build ptvbridge --release --emit staticlib --target "$target" -o "$work/$target/libptvbridge.a")
  slices+=(-library "$work/$target/libptvbridge.a" -headers "$work/include")
done
rm -rf "$out/PtvBridge.xcframework"
xcodebuild -create-xcframework "${slices[@]}" -output "$out/PtvBridge.xcframework"
