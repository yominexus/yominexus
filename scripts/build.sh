#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "$0")/.."
HUSKY=0 pnpm --dir webui build
printf 'r%s\n' "$(git rev-list --count HEAD)" > webui/build/revision
mkdir -p build
jar --create --file build/WebUI.zip --no-manifest -C webui/build .

(cd engines/suwayomi && ./gradlew :server:shadowJar \
    -PbundledWebUI=../../build/WebUI.zip -ParchiveFileName=YomiNexus.jar "$@")
cp engines/suwayomi/server/build/YomiNexus.jar build/YomiNexus.jar
