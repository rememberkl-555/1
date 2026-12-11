#!/usr/bin/env bash
set -euo pipefail

VARIANT="${1:-debug}"

case "$VARIANT" in
  debug)
    echo "==> Building DroidCtl debug APK..."
    ./gradlew :app:assembleDebug
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
    ;;
  release)
    echo "==> Building DroidCtl release APK..."
    ./gradlew :app:assembleRelease
    APK_PATH="app/build/outputs/apk/release/app-release.apk"
    ;;
  *)
    echo "Usage: ./build.sh [debug|release]"
    exit 1
    ;;
esac

if [ -f "$APK_PATH" ]; then
  echo "==> Built APK: $APK_PATH ($(du -h "$APK_PATH" | cut -f1))"
  if command -v apksigner >/dev/null 2>&1; then
    echo "==> Signing Certificate SHA-256 Fingerprint:"
    apksigner verify --print-certs "$APK_PATH" | grep -E "Signer #1 certificate (DN|SHA-256)" || true
  elif command -v keytool >/dev/null 2>&1; then
    echo "==> Signing Certificate SHA-256 Fingerprint:"
    keytool -printcert -jarfile "$APK_PATH" | grep -E "Owner:|SHA256:" || true
  fi
else
  echo "ERROR: Expected APK not found at $APK_PATH"
  exit 1
fi
