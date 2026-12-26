#!/usr/bin/env bash
# 生成 APK 与 RPK 共用的自签名证书（PEM）。两端必须使用同一套证书，否则小米运动健康会丢弃消息。
#
#   - 生成到 rpk/sign/debug 与 rpk/sign/release（同一套）；rpk/sign/ 已被 .gitignore 忽略。
#   - 私钥绝不提交到仓库；请自行离线备份。丢失私钥后无法给已安装用户升级（只能卸载重装）。
#   - 请不要使用网络上公开的示例 keystore/证书（别人可以伪造同签名安装包）。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SIGN="$ROOT/rpk/sign"
FORCE=0
[ "${1:-}" = "--force" ] && FORCE=1

if [ -f "$SIGN/release/private.pem" ] && [ "$FORCE" -ne 1 ]; then
  echo "已存在 $SIGN/release/private.pem，不覆盖。"
  echo "重新生成会使已安装的 APK/RPK 无法覆盖升级（需两端卸载重装）。确定要重置请加 --force。"
  exit 0
fi

command -v openssl >/dev/null 2>&1 || { echo "缺少 openssl" >&2; exit 1; }

SUBJ="${SIGN_SUBJ:-/C=CN/O=BandCmd/CN=BandCmd}"
mkdir -p "$SIGN/debug" "$SIGN/release"
for d in debug release; do
  openssl req -x509 -newkey rsa:2048 -nodes -sha256 -days 3650 \
    -keyout "$SIGN/$d/private.pem" -out "$SIGN/$d/certificate.pem" \
    -subj "$SUBJ" >/dev/null 2>&1
  chmod 600 "$SIGN/$d/private.pem"
done

echo "已生成证书: $SIGN/{debug,release}/{private.pem,certificate.pem}"
openssl x509 -in "$SIGN/release/certificate.pem" -noout -fingerprint -sha256
echo "请备份 $SIGN 目录；该目录不会（也不应）被提交到仓库。"
