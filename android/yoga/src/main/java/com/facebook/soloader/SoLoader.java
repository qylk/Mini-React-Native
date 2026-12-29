package com.facebook.soloader;

/**
 * 一个极小的 SoLoader 替身。
 *
 * Yoga 官方的 Java 绑定里写着 SoLoader.loadLibrary("yoga")（那是 Facebook 的 so 加载库），
 * 我们不想为了一个字符串引入整个 SoLoader 依赖，所以直接用系统 API 顶上。
 * 这样 libyoga.so 会从 APK 的 lib/arm64-v8a/ 里被加载。
 */
public class SoLoader {
    public static void loadLibrary(String name) {
        System.loadLibrary(name);
    }

    public static void init(Object context, int flags) {
        // no-op
    }
}