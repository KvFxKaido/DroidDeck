#!/bin/bash
# Rebuilds app/src/main/res/raw/tv_mouse_assoc.bin (a dex) from TvMouseAssoc.java.
# Needs javac and d8 from the Android SDK build-tools: ANDROID_HOME must be set.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
d8=$(ls "$ANDROID_HOME"/build-tools/*/d8 | sort -V | tail -1)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac --release 11 -d "$work/classes" "$here/TvMouseAssoc.java"
"$d8" --release --min-api 28 --output "$work" "$work/classes/TvMouseAssoc.class"
cp "$work/classes.dex" "$here/../../app/src/main/res/raw/tv_mouse_assoc.bin"
sha256sum "$here/../../app/src/main/res/raw/tv_mouse_assoc.bin"
