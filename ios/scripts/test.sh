#!/bin/sh
set -eu
export PATH="$HOME/.cargo/bin:/opt/homebrew/bin:$PATH"
project_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
simulator_id=${1:-$(python3 "$project_root/scripts/simulator-id.py")}
cargo test --manifest-path "$project_root/rnote-ios-core/Cargo.toml" --locked
if command -v xcodegen >/dev/null 2>&1; then xcodegen generate --spec "$project_root/project.yml"; fi
xcrun simctl boot "$simulator_id" >/dev/null 2>&1 || true
xcrun simctl bootstatus "$simulator_id" -b
mkdir -p "$project_root/Artifacts"
result_path="$project_root/Artifacts/Tests-$(date -u +%Y%m%dT%H%M%SZ).xcresult"
xcodebuild -quiet -project "$project_root/RnotePad.xcodeproj" -scheme RnotePad \
  -destination "platform=iOS Simulator,id=$simulator_id" \
  -derivedDataPath "$project_root/build" -resultBundlePath "$result_path" \
  -parallel-testing-enabled NO -test-timeouts-enabled YES -maximum-test-execution-time-allowance 120 CODE_SIGNING_ALLOWED=NO test
printf 'Test results: %s\n' "$result_path"
