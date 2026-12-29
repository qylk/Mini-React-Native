package com.minirn

import android.app.Activity
import android.os.Bundle

/**
 * 宿主 Activity。对应 RN 的 ReactActivity：
 *   ReactActivity.onCreate -> ReactActivityDelegate -> ReactRootView + ReactInstanceManager
 *
 * 这里把两步写明白：
 *   1. 建 ReactInstanceManager（它顺手建好了 ReactRootView 和整条 UI 链路）
 *   2. 把根视图挂到窗口上，然后启动 JS
 */
class MainActivity : Activity() {

    private lateinit var reactInstanceManager: ReactInstanceManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        reactInstanceManager = ReactInstanceManager(this)
        setContentView(reactInstanceManager.reactRootView)

        reactInstanceManager.start(
            moduleName = "MiniRNApp",
            assetName = "index.android.bundle.js"
        )
    }

    override fun onDestroy() {
        reactInstanceManager.onHostDestroy()
        super.onDestroy()
    }
}