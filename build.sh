#!/bin/bash
# 「简听」手工构建脚本：javac -> d8 -> aapt2 -> zipalign -> apksigner(v1)
# 工具链位置可用环境变量覆盖；默认使用同级目录 ../toolchain 下的 JDK17 与 Android SDK。
# 工具链获取方式（本机因代理认证问题无法用 sdkmanager，改为 curl 直接下载官方 zip）：
#   JDK17:      https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse
#   平台包:     https://dl.google.com/android/repository/android-19_r04.zip
#               （官方仓库已无 android-10 平台包，故用 android-19 的 android.jar 编译；
#                 源码严格只使用 API<=10 的 API，Manifest 声明 min/target=10）
#   build-tools:https://dl.google.com/android/repository/build-tools_r34-linux.zip
set -e
cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:-$PWD/../toolchain/jdk17}"
ANDROID_HOME="${ANDROID_HOME:-$PWD/../toolchain/android-sdk}"
export JAVA_HOME ANDROID_HOME
export PATH="$JAVA_HOME/bin:$PATH"

ANDROID_JAR="$ANDROID_HOME/platforms/android-19/android.jar"
BT="$ANDROID_HOME/build-tools/34.0.0"

rm -rf build
mkdir -p build/classes build/dex

echo "[1/6] javac (source/target 7, bootclasspath=android.jar)"
# 主体源码用 android-19 编译（只用 API<=10）；LocalHotspot 引用 API 26 类，
# 单独用 android-34 编译，运行时仅在 SDK>=26 设备上加载
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 7 -target 7 \
    -bootclasspath "$ANDROID_HOME/platforms/android-34/android.jar" \
    -d build/classes \
    src/com/kenji/simplemusic/LocalHotspot.java \
    src/com/kenji/simplemusic/WifiDirectHotspot.java
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 7 -target 7 \
    -bootclasspath "$ANDROID_JAR" \
    -cp build/classes \
    -d build/classes \
    $(ls src/com/kenji/simplemusic/*.java | grep -v -e LocalHotspot -e WifiDirectHotspot)

echo "[2/6] d8 --min-api 10"
"$BT/d8" --min-api 10 --lib "$ANDROID_JAR" --output build/dex \
    $(find build/classes -name '*.class')

echo "[3/6] aapt2 compile/link (min/target sdk 10)"
"$BT/aapt2" compile --dir res -o build/compiled.zip
"$BT/aapt2" link -o build/unsigned.apk \
    -I "$ANDROID_JAR" \
    --manifest AndroidManifest.xml \
    --min-sdk-version 10 --target-sdk-version 10 \
    build/compiled.zip

echo "[4/6] 加入 classes.dex（stored 不压缩，方便老系统 Dalvik 加载）"
(cd build/dex && zip -0 -q ../unsigned.apk classes.dex)

echo "[5/6] zipalign + 生成 debug 密钥（若不存在）"
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f debug.keystore ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -v \
        -keystore debug.keystore -alias simplemusic \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass android -keypass android \
        -dname "CN=SimpleMusic, O=Kenji, C=CN"
fi

echo "[6/6] apksigner 签名（只启用 v1，Android 2.3.5 只认 v1）"
"$BT/apksigner" sign \
    --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true \
    --v2-signing-enabled false \
    --v3-signing-enabled false \
    --v4-signing-enabled false \
    --out build/SimpleMusic-v0.11.apk \
    build/aligned.apk

"$BT/apksigner" verify --verbose build/SimpleMusic-v0.11.apk
"$BT/aapt2" dump badging build/SimpleMusic-v0.11.apk | head -5
ls -lh build/SimpleMusic-v0.11.apk
echo "构建完成: build/SimpleMusic-v0.11.apk"
