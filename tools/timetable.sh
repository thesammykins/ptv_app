#!/usr/bin/env bash
# Makes the timetable that comes inside an app from what PTV publishes now: OUT/victoria.pack, and OUT/about.json,
# which says where it came from. usage: timetable.sh OUT
# PTV's file is 290 MB, so the last one stays in ~/.cache/ptv-app and is fetched again only when there's a newer one.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mkdir -p "$1"
out="$(cd "$1" && pwd)"
kept="${XDG_CACHE_HOME:-$HOME/.cache}/ptv-app"
site=https://data.ptv.vic.gov.au/downloads/gtfs.zip
mkdir -p "$kept"

etag="$(curl --fail --silent --show-error --head --retry 3 "$site" | tr -d '\r' | sed -n 's/^etag: //Ip')"
[ -n "$etag" ] || { echo "PTV didn't say which timetable this is" >&2; exit 1; }
if [ "$etag" != "$(cat "$kept/etag" 2>/dev/null)" ]; then
  curl --fail --silent --show-error --retry 3 --header "If-Match: $etag" --output "$kept/gtfs.zip.part" "$site"
  mv "$kept/gtfs.zip.part" "$kept/gtfs.zip"
  printf '%s' "$etag" >"$kept/etag"
fi

(cd "$root/blood" && "$HOME/.blood/bin/blood" build ptvpack.main --release -o "$kept/ptvpack")
"$kept/ptvpack" "$kept/gtfs.zip" "$out" "$etag" "$(date +%s)"
