#!/bin/bash
# Rebuilds app/src/main/res/raw/now_playing.bin (a dex) from NowPlaying.java.
# Needs javac and the Android SDK's platform and d8: ANDROID_HOME must be set.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out="$here/../../app/src/main/res/raw/now_playing.bin"
d8=$(ls "$ANDROID_HOME"/build-tools/*/d8 | sort -V | tail -1)
platform=$(ls "$ANDROID_HOME"/platforms/*/android.jar | sort -V | tail -1)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac --release 11 -cp "$platform" -d "$work/classes" "$here/NowPlaying.java"
find "$work/classes" -name '*.class' -print0 | xargs -0 "$d8" --release --min-api 28 --lib "$platform" --output "$work"
cp "$work/classes.dex" "$out"
sha256sum "$out"
