package com.minirn

import android.app.Activity
import android.os.Bundle
import com.minirn.fabric.ReactHost
import com.minirn.fabric.ReactSurfaceView

/**
 * 宿主 Activity。对应 RN 新架构里的 ReactActivity + ReactSurface：
 *
 *   ReactActivity.onCreate -> ReactActivityDelegate -> ReactSurface + ReactHost
 *
 * 这里把三步写明白：
 *   1. 建 ReactSurfaceView（根视图，负责尺寸与触摸）
 *   2. 把它交给 ReactHost（起 QuickJS、装 C++ 渲染器、装 MountingManager）
 *   3. start() 里先跑 bundle，等拿到尺寸再 startSurface（调 AppRegistry.runApplication）
 */
class MainActivity : Activity() {

    private lateinit var reactHost: ReactHost
    private lateinit var surfaceView: ReactSurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        surfaceView = ReactSurfaceView(this)
        reactHost = ReactHost(this)
        reactHost.attach(surfaceView)
        setContentView(surfaceView)

        reactHost.start(
            moduleName = "MiniRNApp",
            // 先公共依赖包、再业务包，顺序不能反：业务包里的 require 要命中前一个包注册的模块。
            // 前一个包不存在时会被跳过（ReactHost.start 里判断），所以单包形态也能启动。
            assetNames = listOf(
                "loader.android.bundle.js",
                "index.android.bundle.js",
            )
        )
    }

    override fun onDestroy() {
        reactHost.onHostDestroy()
        super.onDestroy()
    }
}
