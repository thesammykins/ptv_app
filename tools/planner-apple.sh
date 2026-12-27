#!/usr/bin/env bash
# Builds the planner that every app shares into OUT/libptvbridge.a. PLATFORM is Xcode's name for what it's for, which is
# iphoneos for iPhones and iPads, or iphonesimulator. It needs a Mac with Xcode, and the compiler that
# tools/install-blood.sh installs. usage: planner-apple.sh PLATFORM OUT
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
case "$1" in
  iphoneos) target=ios-arm64 ;;
  iphonesimulator) target=ios-sim-arm64 ;;
  *) echo "nothing to build for $1" >&2; exit 1 ;;
esac
mkdir -p "$2"
out="$(cd "$2" && pwd)"
cd "$root/blood"
"$HOME/.blood/bin/blood" build ptvbridge --release --emit staticlib --target "$target" -o "$out/libptvbridge.a"
