#!/bin/zsh
# Copies the generated test media onto a running emulator and has Android index it.
#
#   tools/test-media/seed-emulator.sh          # push test-media/out/* to /sdcard and scan
#   tools/test-media/seed-emulator.sh --remove # delete exactly those files again and rescan
#
# Make the media first: python3 tools/test-media/make_photos.py
#                       swift tools/test-media/make_videos.swift test-media/out/DCIM/Camera
set -euo pipefail
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="$REPO/test-media/out"
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
[[ -d "$OUT" ]] || { echo "no test media in $OUT"; exit 1; }
"$ADB" get-state >/dev/null

cd "$OUT"
if [[ "${1:-}" == "--remove" ]]; then
    find . -type f | sed 's#^\./##' | while read -r f; do "$ADB" shell rm -f "\"/sdcard/$f\"" </dev/null; done
else
    find . -type f | sed 's#^\./##' | while read -r f; do
        "$ADB" shell mkdir -p "\"/sdcard/$(dirname "$f")\"" </dev/null
        "$ADB" push -q -a "$f" "/sdcard/$f" </dev/null  # -a keeps file times
    done
fi
# Ask MediaStore to rescan shared storage so the app sees the change at once.
"$ADB" shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null
echo "done: $(find . -type f | wc -l | tr -d ' ') files ${1:+removed}"
