#!/usr/bin/env bash
# 用 Android SDK 命令行工具直接构建 BandCmd 手机端 APK（不依赖 Gradle/AndroidX）。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$ROOT/.." && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
OUT="$ROOT/build"
DIST="$REPO/dist"
# 小米穿戴 SDK 不入库，由 tools/fetch-xms-sdk.sh 下载并校验（权利归小米，见 THIRD_PARTY_NOTICES.md）
XMS="$ROOT/libs/xms-wearable-lib_1.4_release.jar"
SHIZUKU_JARS="$ROOT/libs/shizuku-api-13.1.5.jar:$ROOT/libs/shizuku-aidl-13.1.5.jar:$ROOT/libs/shizuku-shared-13.1.5.jar:$ROOT/libs/shizuku-provider-13.1.5.jar:$ROOT/libs/annotation-1.3.0.jar"
KS="$OUT/bandcmd.p12"
KS_PASS="bandcmd-local"
KEY_ALIAS="bandcmd"
APK_NAME="BandCmd.apk"

if [ ! -f "$XMS" ]; then
  echo "缺少小米穿戴 SDK: $XMS" >&2
  echo "请先运行: bash \"$REPO/tools/fetch-xms-sdk.sh\"（SDK 权利归小米，不入库）" >&2
  exit 1
fi
if [ ! -f "$REPO/rpk/sign/release/private.pem" ]; then
  echo "缺少签名证书，请先运行: bash \"$REPO/tools/gen-signing.sh\"" >&2
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

echo "[1/7] aapt2 compile + link"
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res.zip"
"$BT/aapt2" link \
  -o "$OUT/base.apk" \
  -I "$PLATFORM" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 5 \
  --version-name 2.0.0 \
  --auto-add-overlay

echo "[1.5/7] aidl"
AIDL="$ROOT/aidl/io/github/dwvwvvwvwb/bandcmd/IShizukuShell.aidl"
"$BT/aidl" -I "$ROOT/aidl" -o "$OUT/gen" "$AIDL"

echo "[2/7] javac"
find "$ROOT/src" "$OUT/gen" -name '*.java' | sort > "$OUT/sources.txt"
javac -encoding UTF-8 --release 8 -Xlint:-options \
  -classpath "$PLATFORM:$XMS:$SHIZUKU_JARS" \
  -d "$OUT/classes" \
  @"$OUT/sources.txt"

echo "[3/7] jar"
jar cf "$OUT/app.jar" -C "$OUT/classes" .

echo "[4/7] d8"
IFS=':' read -r -a SHIZUKU_JAR_LIST <<< "$SHIZUKU_JARS"
"$BT/d8" --release --lib "$PLATFORM" --min-api 26 --output "$OUT/dex" \
  "$OUT/app.jar" "$XMS" "${SHIZUKU_JAR_LIST[@]}"

echo "[5/7] package + zipalign"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[6/7] keystore (from rpk/sign/release)"
if [ ! -f "$KS" ]; then
  openssl pkcs12 -export \
    -inkey "$REPO/rpk/sign/release/private.pem" \
    -in "$REPO/rpk/sign/release/certificate.pem" \
    -name "$KEY_ALIAS" \
    -out "$KS" \
    -passout "pass:$KS_PASS"
fi

echo "[7/7] apksigner"
"$BT/apksigner" sign \
  --ks "$KS" --ks-type PKCS12 --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$DIST/$APK_NAME" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "$DIST/$APK_NAME" | sed -n '1,8p'
echo "built -> $DIST/$APK_NAME"
