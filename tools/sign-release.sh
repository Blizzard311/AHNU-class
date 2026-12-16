#!/usr/bin/env bash
# Only the original release certificate may produce the public installation file.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
input=app/build/outputs/apk/release/app-release-unsigned.apk
destination=build/release/AHNU-class.apk
tools="$ANDROID_HOME/build-tools/34.0.0"
expected=775d9470f0e06fc197ea0516764bd5d0d04e7cdb28bd6ccadde62a066ad75810
fail() {
    # Fixed messages only. Never include passwords, aliases or keystore contents.
    if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
        printf '::error title=AHNU-class 签名检查::%s\n' "$1"
    else
        echo "$1" >&2
    fi
    exit 1
}
trap 'fail "签名工具执行失败，请检查 Android Build Tools 34.0.0。"' ERR

[[ -s "$input" ]] || fail '请先构建 :app:assembleRelease。'
[[ -n "${KEYSTORE_PATH:-}" || -n "${KEYSTORE_BASE64:-}" ]] || fail '缺少原签名文件。请在 Actions 配置 KEYSTORE_BASE64，或在本机指定 KEYSTORE_PATH。'
[[ -n "${KEYSTORE_PASSWORD:-}" ]] || fail '请配置 KEYSTORE_PASSWORD。'
export KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/ahnu-sign.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
if [[ -z "${KEYSTORE_PATH:-}" ]]; then
    KEYSTORE_PATH="$work/signing.keystore"
    printf '%s' "$KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode > "$KEYSTORE_PATH" ||
        fail '签名文件的 Base64 格式有误。'
fi
unset KEYSTORE_BASE64
[[ -s "$KEYSTORE_PATH" ]] || fail '未找到可用的原签名文件。'
options=(--ks "$KEYSTORE_PATH" --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEY_PASSWORD)
if [[ -n "${KEY_ALIAS:-}" ]]; then options+=(--ks-key-alias "$KEY_ALIAS"); fi
"$tools/zipalign" -c 4 "$input"
"$tools/apksigner" sign "${options[@]}" --out "$work/AHNU-class.apk" "$input" 2>"$work/error.log" ||
    fail '签名失败。请在 Actions 核对密钥库、密码、别名和私钥密码的配置。'
unset KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD
certs=$("$tools/apksigner" verify --print-certs "$work/AHNU-class.apk" |
    awk '/^Signer #[0-9]+ certificate SHA-256 digest: / { print $NF }')
[[ "$certs" == "$expected" ]] || fail '签名不匹配 0.5.0 至 0.6.0 的证书。已停止，不会发布。'
"$tools/aapt" dump badging "$work/AHNU-class.apk" > "$work/badging"
grep -Eq "^package: name='io[.]github[.]blizzard311[.]kexu[.]mobile' versionCode='[0-9]+' versionName='[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}'" "$work/badging" ||
    fail '正式包名或版本无效。'
grep -Fxq "application-label:'AHNU-class'" "$work/badging" || fail '应用名称必须为 AHNU-class。'
if grep -q '^application-debuggable' "$work/badging"; then fail '禁止发布调试包。'; fi
version=$(sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p" "$work/badging")
code=$(sed -n "s/^package: .*versionCode='\([0-9]*\)'.*/\1/p" "$work/badging")
[[ "$code" -gt 8 ]] || fail 'versionCode 必须高于 0.6.0。'
mkdir -p "$(dirname "$destination")"
mv "$work/AHNU-class.apk" "$destination"
printf '已核对正式包 %s (%s) 和原签名证书。\n' "$version" "$code"
sha256sum "$destination"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    printf 'version=%s\n' "$version" >> "$GITHUB_OUTPUT"
fi
