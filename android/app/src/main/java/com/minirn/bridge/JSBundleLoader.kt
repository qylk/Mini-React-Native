package com.minirn.bridge

import android.content.Context

/**
 * 对应 RN 的 com.facebook.react.bridge.JSBundleLoader
 *
 * RN 有三种来源（assets / 文件 / 开发服务器），我们只要 assets 这一种，够用且最直观。
 */
class JSBundleLoader(private val context: Context, private val assetName: String) {

    /** 读出 bundle 源码；RN 里这个动作最终会交给 JavaScriptExecutor 执行 */
    fun loadScript(): String =
        context.assets.open(assetName).bufferedReader().use { it.readText() }

    /** 脚本名，会出现在 JS 报错的堆栈里 */
    val sourceURL: String get() = assetName
}