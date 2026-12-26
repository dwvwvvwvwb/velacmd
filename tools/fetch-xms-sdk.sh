#!/usr/bin/env bash
# 获取并校验小米穿戴 SDK（xms-wearable-lib 1.4），供 Android 端编译使用。
#
# 说明：
#   - 本 SDK 权利归小米，不得单独抽取、转售或商业分发，不随本项目（AGPL-3.0）许可重新授权。
#   - 本仓库不包含该 SDK；.gitignore 已忽略 android/libs/xms-wearable-lib* 与 *.aar。
#   - 脚本只做一件事：下载小米官方 interconnect 开发测试示例包 -> 校验 AAR 的 SHA-256
#     -> 原样提取 classes.jar -> 校验 JAR 的 SHA-256 -> 放到 android/libs/。
#   - 官方示例 ZIP 内没有 LICENSE 文件，本项目不宣称已获得明确的再分发许可。
#   - 若官网链接失效，可自行从官方入口下载示例 ZIP，然后：
#         XMS_DEMO_ZIP=/path/to/interconnect_dev_test_demo.zip bash tools/fetch-xms-sdk.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT_JAR="$ROOT/android/libs/xms-wearable-lib_1.4_release.jar"
ZIP_URL="${XMS_DEMO_URL:-https://cdn.cnbj3-fusion.fds.api.mi-img.com/quickapp-vela/interconnect_dev_test_demo.zip}"
AAR_IN_ZIP="interconnect_dev_test_demo/libs/xms-wearable-lib_1.4_release.aar"
AAR_SHA="9c40fd1c5409bb948523d503af71e2978ae522c35636afe7d64f474c0f6bc195"
JAR_SHA="0fda1b23e2d87f02041e1d19f7ee8f872c762a4b4eff0dc613fd9c1358526d22"

sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}

if [ -f "$OUT_JAR" ] && [ "$(sha256 "$OUT_JAR")" = "$JAR_SHA" ]; then
  echo "已存在且校验通过: $OUT_JAR"
  exit 0
fi

command -v unzip >/dev/null 2>&1 || { echo "缺少 unzip，请先安装" >&2; exit 1; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

ZIP=""
if [ -n "${XMS_DEMO_ZIP:-}" ] && [ -f "${XMS_DEMO_ZIP:-}" ]; then
  ZIP="$XMS_DEMO_ZIP"
elif command -v curl >/dev/null 2>&1; then
  echo "下载官方示例包: $ZIP_URL"
  curl -fsSL --retry 2 --connect-timeout 20 -o "$TMP/demo.zip" "$ZIP_URL" && ZIP="$TMP/demo.zip" || true
elif command -v wget >/dev/null 2>&1; then
  echo "下载官方示例包: $ZIP_URL"
  wget -q --tries=2 -O "$TMP/demo.zip" "$ZIP_URL" && ZIP="$TMP/demo.zip" || true
fi

if [ -z "$ZIP" ]; then
  echo "下载失败。请手动打开官方入口下载示例 ZIP，然后运行：" >&2
  echo "  XMS_DEMO_ZIP=/path/to/interconnect_dev_test_demo.zip bash tools/fetch-xms-sdk.sh" >&2
  exit 1
fi

# 从 zip 原样提取 AAR
if ! unzip -p "$ZIP" "$AAR_IN_ZIP" > "$TMP/sdk.aar" 2>/dev/null || [ ! -s "$TMP/sdk.aar" ]; then
  echo "示例包内未找到 $AAR_IN_ZIP，请确认下载的是官方 interconnect 示例包" >&2
  exit 1
fi

GOT_AAR="$(sha256 "$TMP/sdk.aar")"
if [ "$GOT_AAR" != "$AAR_SHA" ]; then
  echo "AAR SHA-256 不匹配：期望 $AAR_SHA，实际 $GOT_AAR" >&2
  exit 1
fi

# 原样提取 AAR 内的 classes.jar
mkdir -p "$(dirname "$OUT_JAR")"
unzip -p "$TMP/sdk.aar" classes.jar > "$OUT_JAR"

GOT_JAR="$(sha256 "$OUT_JAR")"
if [ "$GOT_JAR" != "$JAR_SHA" ]; then
  rm -f "$OUT_JAR"
  echo "classes.jar SHA-256 不匹配：期望 $JAR_SHA，实际 $GOT_JAR" >&2
  exit 1
fi

echo "已获取并校验: $OUT_JAR"
echo "  AAR SHA-256: $AAR_SHA"
echo "  JAR SHA-256: $JAR_SHA"
echo "提醒：该 SDK 权利归小米，不得单独抽取、转售或商业分发；不进版本控制，不要提交到仓库。"
