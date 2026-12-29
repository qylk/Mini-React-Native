package com.minirn.fabric

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.minirn.uimanager.PixelUtil
import com.minirn.uimanager.ViewManagerRegistry
import com.minirn.views.text.ReactTextViewManager
import com.minirn.views.view.ReactViewManager
import org.json.JSONObject

/**
 * 对应 RN 新架构里的 ReactHost / ReactInstance（Bridgeless 模式）。
 *
 * 它负责把四样东西装起来：
 *   QuickJS 运行时（FabricJni → C++ jsi::Runtime）
 *   C++ 渲染器（ShadowTree / Scheduler / FabricUIManager）
 *   MountingManager（Java 侧把 mutation 落到真实 View）
 *   ReactSurfaceView（根视图，负责尺寸与触摸）
 *
 * 和 Paper 版最大的不同：没有 MessageQueue，也没有 UIManagerModule，
 * JS 的 nativeFabricUIManager.createNode(...) 是**同步**进 C++ 的。
 */
class ReactHost(private val context: Context) {

    companion object {
        const val TAG = "MiniRN.Fabric"
        const val ROOT_TAG = 1
    }

    private val jsThread = HandlerThread("mqt_js").apply { start() }
    private val jsHandler = Handler(jsThread.looper)

    private val viewManagerRegistry = ViewManagerRegistry(
        listOf(ReactViewManager(context), ReactTextViewManager(context))
    )
    val mountingManager = MountingManager(viewManagerRegistry)

    private var runtimeHandle: Long = 0
    private var rootView: ReactSurfaceView? = null

    private var appKey: String = "MiniRNApp"
    private var surfaceStarted = false
    private var pendingWidth = 0
    private var pendingHeight = 0

    fun attach(rootView: ReactSurfaceView) {
        PixelUtil.init(context)
        this.rootView = rootView
        mountingManager.registerSurface(rootView.surfaceId, rootView)

        rootView.findTargetTagForTouch = { x, y -> mountingManager.findTargetTagForTouch(x, y) }
        rootView.onSurfaceSizeChanged = { w, h -> onSurfaceSizeChanged(w, h) }
        rootView.dispatchTouchEventToJs = { tag, name, x, y ->
            val handle = runtimeHandle
            if (handle != 0L) {
                FabricJni.nativeDispatchEvent(handle, tag, name, x, y)
            }
        }
    }

    /**
     * 对应 RN 的 ReactHost.start()：起引擎 → 装 C++ 渲染器 → 跑 bundle
     *
     * 可以传多个包，按顺序执行（拆包时是 [公共依赖包, 业务包]）：
     * 后一个包里的模块靠前一个包注册进同一张模块表，所以顺序不能反。
     * 不存在的包会被跳过，于是单包（没拆包）时也能照常启动。
     */
    fun start(moduleName: String, assetNames: List<String>) {
        appKey = moduleName
        jsHandler.post {
            try {
                runtimeHandle = FabricJni.nativeCreateRuntime()
                FabricJni.nativeSetPixelRatio(runtimeHandle, PixelUtil.getDensity())
                FabricJni.nativeSetMountingManager(runtimeHandle, mountingManager)

                for (assetName in assetNames) {
                    val script = readAssetOrNull(assetName)
                    if (script == null) {
                        Log.i(TAG, "跳过不存在的包 $assetName")
                        continue
                    }
                    Log.i(TAG, "开始执行 $assetName，共 ${script.length} 字符")
                    FabricJni.nativeEvaluate(runtimeHandle, script, assetName)
                }

                if (pendingWidth > 0) {
                    startSurfaceLocked(appKey, pendingWidth, pendingHeight)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "启动失败", t)
            }
        }
    }

    private fun onSurfaceSizeChanged(width: Int, height: Int) {
        jsHandler.post {
            if (!surfaceStarted) {
                pendingWidth = width
                pendingHeight = height
                if (runtimeHandle != 0L) {
                    // bundle 已经跑过，但尺寸才到：现在启动 surface
                    startSurfaceLocked(appKey, width, height)
                }
            } else {
                FabricJni.nativeUpdateSurfaceConstraints(runtimeHandle, ROOT_TAG, width.toFloat(), height.toFloat())
            }
        }
    }

    /** 对应 RN 的 SurfaceHandler.start()：给 C++ 约束 → 调用 JS 的 AppRegistry.runApplication */
    private fun startSurfaceLocked(moduleName: String, width: Int, height: Int) {
        if (surfaceStarted) return
        surfaceStarted = true
        FabricJni.nativeStartSurface(runtimeHandle, ROOT_TAG, width.toFloat(), height.toFloat())

        val args = JSONObject().put("rootTag", ROOT_TAG).toString()
        val script = "AppRegistry.runApplication(${JSONObject.quote(moduleName)}, $args)"
        FabricJni.nativeEvaluate(runtimeHandle, script, "launch.js")
        Log.i(TAG, "surface 已启动 ${width}x$height")
    }

    fun onHostDestroy() {
        val handle = runtimeHandle
        runtimeHandle = 0
        jsHandler.post {
            if (handle != 0L) {
                FabricJni.nativeDestroyRuntime(handle)
            }
        }
        mountingManager.unregisterSurface(ROOT_TAG)
        jsThread.quitSafely()
    }

    private fun readAssetOrNull(name: String): String? =
        try {
            context.assets.open(name).bufferedReader().use { it.readText() }
        } catch (e: java.io.FileNotFoundException) {
            null
        }
}
