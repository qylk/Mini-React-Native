package com.minirn.bridge

import org.json.JSONArray

/**
 * 对应 RN 的 com.facebook.react.bridge.NativeModule
 *
 * RN 用 @ReactMethod 注解 + 反射把方法暴露给 JS；这个项目里用显式的 when 分发，
 * 少一层魔法，读代码时能一眼看出"这个方法是谁调的"。
 */
interface NativeModule {

    /** 模块名，JS 侧就是靠这个名字找模块：UIManager.createView(...) */
    fun getName(): String

    /** 一次桥调用的落点：method + 参数数组 */
    fun invoke(method: String, args: JSONArray)
}