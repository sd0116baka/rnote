#!/bin/sh
set -eu
export PATH="$HOME/.cargo/bin:/opt/homebrew/bin:$PATH"
project_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
simulator_id=${1:-$(python3 "$project_root/scripts/simulator-id.py")}
if command -v xcodegen >/dev/null 2>&1; then xcodegen generate --spec "$project_root/project.yml"; fi
xcrun simctl boot "$simulator_id" >/dev/null 2>&1 || true
xcrun simctl bootstatus "$simulator_id" -b
xcodebuild -quiet -project "$project_root/RnotePad.xcodeproj" -scheme RnotePad \
  -destination "platform=iOS Simulator,id=$simulator_id" \
  -derivedDataPath "$project_root/build" CODE_SIGNING_ALLOWED=NO build
xcrun simctl install "$simulator_id" "$project_root/build/Build/Products/Debug-iphonesimulator/RnotePad.app"
xcrun simctl launch "$simulator_id" org.rnote.ipad
printf 'Rnote is running on simulator %s.\n' "$simulator_id"
