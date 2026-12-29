package com.minirn

import android.content.Context
import com.minirn.bridge.CatalystInstanceImpl
import com.minirn.bridge.JSBundleLoader
import com.minirn.bridge.V8Executor
import com.minirn.uimanager.NativeViewHierarchyManager
import com.minirn.uimanager.PixelUtil
import com.minirn.uimanager.UIImplementation
import com.minirn.uimanager.UIManagerModule
import com.minirn.uimanager.UIViewOperationQueue
import com.minirn.uimanager.ViewManagerRegistry
import com.minirn.uimanager.events.JSTouchDispatcher
import com.minirn.uimanager.events.RCTEventEmitterImpl
import com.minirn.views.text.ReactTextViewManager
import com.minirn.views.view.ReactViewManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.ReactInstanceManager
 *
 * 它是"总装车间"：把各个零件按 RN 的依赖顺序装起来，然后负责启动。
 * 依赖链就是 RN 真实的分层：
 *
 *   ViewManagerRegistry（有哪些组件）
 *     ├─ NativeViewHierarchyManager（真正改 View 树）
 *     ├─ UIViewOperationQueue（视图操作队列）
 *     └─ UIImplementation（改影子树 + 排操作）
 *          └─ UIManagerModule（JS 命令的落点，NativeModule）
 *               └─ CatalystInstanceImpl（桥 + JS 引擎）
 */
class ReactInstanceManager(private val context: Context) {

    private val viewManagerRegistry = ViewManagerRegistry(
        listOf(
            ReactViewManager(context),
            ReactTextViewManager(context)
        )
    )
    private val nativeViewHierarchyManager = NativeViewHierarchyManager(viewManagerRegistry)
    private val operationsQueue = UIViewOperationQueue(nativeViewHierarchyManager)
    private val uiImplementation = UIImplementation(viewManagerRegistry, operationsQueue)

    val reactRootView = ReactRootView(context)

    private val uiManagerModule = UIManagerModule(uiImplementation, reactRootView)
    private val catalystInstance = CatalystInstanceImpl { V8Executor() }
    private val eventEmitter = RCTEventEmitterImpl(catalystInstance)

    init {
        PixelUtil.init(context)

        reactRootView.jsTouchDispatcher = JSTouchDispatcher(eventEmitter, nativeViewHierarchyManager)
        reactRootView.onRootViewSizeChanged = { width, height ->
            uiManagerModule.updateRootView(reactRootView.id, width, height)
        }

        // 注册原生模块：JS 里的 UIManager.createView 就是找这个名字
        catalystInstance.registerModule(uiManagerModule)
        // 一批 JS 调用结束 -> 算布局、改视图（RN: CatalystInstance.onBatchComplete）
        catalystInstance.onBatchComplete = { uiManagerModule.onBatchComplete() }

        uiManagerModule.addRootView()
    }

    /** 对应 RN 的 onHostResume：起引擎、加载 bundle、启动应用 */
    fun start(moduleName: String, assetName: String) {
        catalystInstance.start()
        catalystInstance.loadScript(JSBundleLoader(context, assetName))

        // 对应 RN 的 AppRegistry.runApplication(appKey, { rootTag })
        val args = JSONArray()
            .put(moduleName)
            .put(JSONObject().put("rootTag", reactRootView.id))
        catalystInstance.callFunction("AppRegistry", "runApplication", args.toString())
    }

    fun onHostDestroy() {
        catalystInstance.destroy()
    }
}