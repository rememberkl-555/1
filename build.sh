#!/usr/bin/env bash
set -euo pipefail

VARIANT="${1:-debug}"

case "$VARIANT" in
  debug)
    if [ ! -f debug.keystore ]; then
      echo "ERROR: 缺少 debug.keystore，请先执行 README 中的 keytool 命令生成调试签名："
      echo "  keytool -genkeypair -v -keystore debug.keystore -storetype PKCS12 -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname \"CN=Android Debug,O=Android,C=US\""
      exit 1
    fi
    echo "==> 正在构建 DroidCtl debug APK..."
    ./gradlew :app:assembleDebug
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
    ;;
  release)
    for v in KEYSTORE_PATH STORE_PASSWORD KEY_PASSWORD; do
      if [ -z "${!v:-}" ]; then
        echo "ERROR: release 构建缺少环境变量 $v"
        exit 1
      fi
    done
    if [ ! -f "$KEYSTORE_PATH" ]; then
      echo "ERROR: keystore 不存在：$KEYSTORE_PATH"
      exit 1
    fi
    echo "==> 正在构建 DroidCtl release APK..."
    ./gradlew :app:assembleRelease
    APK_PATH="app/build/outputs/apk/release/app-release.apk"
    ;;
  *)
    echo "用法: ./build.sh [debug|release]"
    exit 1
    ;;
esac

if [ -f "$APK_PATH" ]; then
  echo "==> 已生成 APK: $APK_PATH ($(du -h "$APK_PATH" | cut -f1))"
  if command -v apksigner >/dev/null 2>&1; then
    echo "==> 签名证书 SHA-256 指纹："
    apksigner verify --print-certs "$APK_PATH" | grep -E "Signer #1 certificate (DN|SHA-256)" || true
  elif command -v keytool >/dev/null 2>&1; then
    echo "==> 签名证书 SHA-256 指纹："
    keytool -printcert -jarfile "$APK_PATH" | grep -E "Owner:|SHA256:" || true
  fi
else
  echo "ERROR: 未在预期路径找到 APK：$APK_PATH"
  exit 1
fi
