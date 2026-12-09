#!/usr/bin/env bash
# Build and sign a release APK for QuotaMeter.
# Signing config is read from ~/.android/quotameter-release-keystore.properties
# Output APK is copied to the project root as quotameter-release-<versionName>.apk

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
KEYSTORE_PROPS="$HOME/.android/quotameter-release-keystore.properties"
APK_DIR="$PROJECT_ROOT/app/build/outputs/apk/release"

# ── preflight ────────────────────────────────────────────────────────────────
if [[ ! -f "$KEYSTORE_PROPS" ]]; then
  echo "ERROR: keystore properties not found at $KEYSTORE_PROPS" >&2
  exit 1
fi

# source keystore props as shell vars for verification
store_file=$(grep '^storeFile' "$KEYSTORE_PROPS" | cut -d= -f2-)
if [[ ! -f "$store_file" ]]; then
  echo "ERROR: keystore file not found: $store_file" >&2
  exit 1
fi

# ── build ────────────────────────────────────────────────────────────────────
cd "$PROJECT_ROOT"

echo "→ Cleaning previous build..."
./gradlew clean --quiet

echo "→ Assembling release APK..."
./gradlew assembleRelease

# ── locate output ────────────────────────────────────────────────────────────
apk_path=$(find "$APK_DIR" -name "*.apk" | head -1)
if [[ -z "$apk_path" ]]; then
  echo "ERROR: No APK found in $APK_DIR" >&2
  exit 1
fi

# extract versionName from latest git tag or gradle.properties (matching app/build.gradle.kts)
base_version=$(grep -E '^app\.versionName=' "$PROJECT_ROOT/gradle.properties" | cut -d= -f2- | tr -d '[:space:]' || true)
base_version="${base_version:-1.0.1}"
git_tag=$(git -C "$PROJECT_ROOT" describe --tags --abbrev=0 2>/dev/null || echo "")
git_ver="${git_tag#v}"
if [[ -n "$git_ver" ]] && [[ "$(printf '%s\n%s\n' "$base_version" "$git_ver" | sort -V | tail -n1)" == "$git_ver" ]]; then
  version="$git_ver"
else
  version="$base_version"
fi
dest="$PROJECT_ROOT/quotameter-release-${version}.apk"

cp "$apk_path" "$dest"

# ── verify signature ─────────────────────────────────────────────────────────
echo "→ Verifying APK signature..."
if command -v apksigner &>/dev/null; then
  apksigner verify --verbose "$dest" 2>&1 | grep -E 'Verified|v[0-9]'
elif command -v jarsigner &>/dev/null; then
  jarsigner -verify -verbose -certs "$dest" 2>&1 | grep -E 'jar verified|WARNING'
else
  echo "  (apksigner/jarsigner not in PATH — skipping verification)"
fi

echo ""
echo "✓ Release APK ready: $dest"
echo "  Size: $(du -sh "$dest" | cut -f1)"
