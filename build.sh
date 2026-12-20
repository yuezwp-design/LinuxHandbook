#!/bin/bash
# Linux命令手册 客户端构建：aapt2 + javac + d8 + zipalign + apksigner
# 纯 Java 动态 UI，无 Gradle、无第三方库。包名 com.yuez.linuxzs。
#
# 环境变量（可选）：
#   ANDROID_HOME / ANDROID_SDK_ROOT  Android SDK 路径（默认 ~/Android/Sdk）
#   JAVA_HOME                        JDK 路径（默认使用 PATH 中的 java/javac）
#   KEYSTORE / STORE_PASS / KEY_ALIAS / KEY_PASS
#                                    正式签名配置；不设置则用 debug keystore
#                                    （~/.android/debug.keystore，不存在时自动生成）
set -euo pipefail
export LANG=C.UTF-8 LC_ALL=C.UTF-8
PROJ="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
VCODE=403
VNAME=3.20.3
APP_ID=com.yuez.linuxzs
fail() { echo "BUILD FAIL: $*" >&2; exit 1; }
[ -d "$SDK" ] || fail "找不到 Android SDK: $SDK（请设置 ANDROID_HOME）"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
[ -n "$BT" ] || fail "SDK 里没有 build-tools"
AJAR="$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)"
[ -n "$AJAR" ] || fail "SDK 里没有 platforms/android-*/android.jar"
command -v javac >/dev/null || fail "找不到 javac（请安装 JDK 17+ 或设置 JAVA_HOME）"

OUT="$PROJ/out"
WORK="$OUT/work-client"
rm -rf "$WORK"; mkdir -p "$WORK/gen" "$WORK/classes" "$WORK/dex"
cd "$PROJ"

# assets 暂存：终端二进制以 base64 文本存仓库（便于文本化托管），
# 构建时解码进暂存目录并校验哈希，.b64 本身不打进 APK
mkdir -p "$WORK/assets"
cp -r app/src/main/assets/. "$WORK/assets/"
rm -f "$WORK/assets/terminal/"*.b64
for b64 in app/src/main/assets/terminal/*.b64; do
  [ -f "$b64" ] || continue
  base64 -d "$b64" > "$WORK/assets/terminal/$(basename "${b64%.b64}")"
done
if command -v sha256sum >/dev/null; then
  (cd "$WORK/assets/terminal" && sha256sum -c <<'SUMS'
4d60ab3f5a59ebb2ca863f2f514e6924401b581e9b64f602665c008177626651  busybox
6e123e7f3202a8c1e9b1f94d8941580a25135382b99e8d3e34fb858bba311348  busybox-x86_64
aced8200ab0c3c4ca6dde1af7a0643de4ff9a7b5f07fd7bd401e611342d3b072  pty
e0c90d57889a5392adc13f45f26637287d0457d9b7558ce05c0682f296c92372  pty-x86_64
SUMS
  ) || fail "终端二进制哈希校验失败"
fi

"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/compiled.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml "$WORK/compiled.zip" \
  -A "$WORK/assets" \
  --java "$WORK/gen" --min-sdk-version 21 --target-sdk-version 34 \
  --version-code "$VCODE" --version-name "$VNAME"
{ find app/src/main/java -name '*.java'
  find "$WORK/gen" -name '*.java'; } > "$WORK/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -classpath "$AJAR" \
  -d "$WORK/classes" @"$WORK/sources.txt"
find "$WORK/classes" -name '*.class' > "$WORK/classes.txt"
"$BT/d8" --lib "$AJAR" --min-api 21 --output "$WORK/dex" @"$WORK/classes.txt"
(cd "$WORK/dex" && zip -q "$WORK/unsigned.apk" classes*.dex)
"$BT/zipalign" -p -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

APK="$OUT/LinuxHandbook-v$VNAME.apk"
if [ -n "${KEYSTORE:-}" ]; then
  : "${STORE_PASS:?设置了 KEYSTORE 时还需 STORE_PASS}"
  : "${KEY_ALIAS:?设置了 KEYSTORE 时还需 KEY_ALIAS}"
  : "${KEY_PASS:?设置了 KEYSTORE 时还需 KEY_PASS}"
  "$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:STORE_PASS \
    --ks-key-alias "$KEY_ALIAS" --key-pass env:KEY_PASS \
    --out "$APK" "$WORK/aligned.apk"
else
  DEBUG_KS="$HOME/.android/debug.keystore"
  if [ ! -f "$DEBUG_KS" ]; then
    mkdir -p "$HOME/.android"
    keytool -genkeypair -keystore "$DEBUG_KS" -storepass android \
      -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
      -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
  fi
  STORE_PASS=android KEY_PASS=android "$BT/apksigner" sign \
    --ks "$DEBUG_KS" --ks-pass env:STORE_PASS \
    --ks-key-alias androiddebugkey --key-pass env:KEY_PASS \
    --out "$APK" "$WORK/aligned.apk"
  echo "提示：未设置 KEYSTORE，已用 debug keystore 签名（仅供本地测试）"
fi
"$BT/apksigner" verify --verbose "$APK" > "$WORK/verify.txt" 2>&1 \
  || { cat "$WORK/verify.txt" >&2; fail "apksigner verify 失败"; }
head -3 "$WORK/verify.txt"
"$BT/aapt2" dump badging "$APK" > "$WORK/badging.txt" 2>&1 \
  || { cat "$WORK/badging.txt" >&2; fail "aapt2 dump badging 失败"; }
head -3 "$WORK/badging.txt"
grep -qF "package: name='$APP_ID' versionCode='$VCODE' versionName='$VNAME'" \
  "$WORK/badging.txt" || fail "badging 包名/版本不符"
ls -lh "$APK"
echo "BUILD OK v$VNAME/$VCODE -> $APK"
