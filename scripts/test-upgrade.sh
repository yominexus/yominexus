#!/usr/bin/env bash
# Take over the data of the official Suwayomi-Server releases below. Needs build/YomiNexus.jar.
set -euo pipefail

cd -- "$(dirname -- "$0")/.."
mkdir -p build/suwayomi
for release in Suwayomi-Server/v2.4.2373 Suwayomi-Server-preview/v2.4.2539; do
    version="${release#*/}"
    jar="build/suwayomi/Suwayomi-Server-$version.jar"
    [ -f "$jar" ] || curl -fsSL --retry 3 -o "$jar" \
        "https://github.com/Suwayomi/${release%/*}/releases/download/$version/Suwayomi-Server-$version.jar"
    python3 tests/upgrade.py "$jar" "$@"
done
