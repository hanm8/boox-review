#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
swift build --package-path mac -c release
bin=$(swift build --package-path mac -c release --show-bin-path)
bundle="dist/BOOX Review.app"
mkdir -p "$bundle/Contents/MacOS"
install -m 755 "$bin/boox-bridge" "$bundle/Contents/MacOS/boox-bridge"
install -m 644 mac/Info.plist "$bundle/Contents/Info.plist"
codesign --force --sign - "$bundle"
codesign --verify --strict "$bundle"
