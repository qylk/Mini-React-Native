#!/usr/bin/env bash
#
# 一键跑通：打包 JS -> 编译 APK -> 安装 -> 启动
#
# 依赖：node、JDK 17/21、Android SDK（含 NDK 27.2、CMake 3.22.1）、一个已启动的模拟器或真机
#
set -e
cd "$(dirname "$0")"

ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
PKG=com.minirn

echo "==> 1/3 打包 JS bundle (esbuild)"
node scripts/bundle.mjs

echo "==> 2/3 编译 APK（QuickJS + Yoga + C++ 渲染层都由 NDK 现编）"
(cd android && ./gradlew :app:assembleDebug -q)

echo "==> 3/3 安装并启动"
$ADB install -r android/app/build/outputs/apk/debug/app-debug.apk >/dev/null
$ADB shell am force-stop $PKG
$ADB shell am start -n $PKG/.MainActivity >/dev/null

echo ""
echo "已启动。查看 Fabric 日志（commit / transaction / frame）："
echo "  $ADB logcat -c && $ADB logcat -s MiniRN.Fabric"