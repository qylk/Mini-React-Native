package com.minirn.bridge

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.bridge.CatalystInstanceImpl
 *
 * 它持有三样东西，和 RN 完全一致：
 *   1. JS 引擎（JavaScriptExecutor）
 *   2. 原生模块表（NativeModule）
 *   3. 两个线程的调度：mqt_js 跑 JS，主线程跑 View
 *
 * 两个方向都只传 JSON 字符串：
 *   JS -> Native：nativeFlushQueueImmediate(json)   （RN: MessageQueue.flushedQueue）
 *   Native -> JS：callFunction(module, method, args)（RN: callFunctionReturnFlushedQueue）
 */
class CatalystInstanceImpl(private val executorFactory: () -> JavaScriptExecutor) {

    companion object {
        const val TAG = "MiniRN"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val jsThread = HandlerThread("mqt_js").apply { start() }
    private val jsHandler = Handler(jsThread.looper)

    private var executor: JavaScriptExecutor? = null
    private val modules = LinkedHashMap<String, NativeModule>()

    /** 对应 RN 的 onBatchComplete：一批 JS 调用结束后的回调 */
    var onBatchComplete: (() -> Unit)? = null

    fun registerModule(module: NativeModule) {
        modules[module.getName()] = module
    }

    /** 对应 RN 的 initializeBridge：起引擎、注入桥函数 */
    fun start() {
        jsHandler.post {
            try {
                val exec = executorFactory()
                executor = exec
                Log.i(TAG, "JS 引擎就绪: ${exec.getName()}")

                // Native 暴露给 JS 的两个函数（RN 里是 JSI HostFunction / native 模块）
                exec.registerFunction("nativeFlushQueueImmediate") { json -> onFlushFromJs(json) }
                exec.registerFunction("__fbLog") { message -> Log.i(TAG, "[JS] $message") }
            } catch (t: Throwable) {
                Log.e(TAG, "初始化 JS 线程失败", t)
            }
        }
    }

    /** 对应 RN 的 JSBundleLoader.loadScript -> JavaScriptExecutor.loadApplicationScript */
    fun loadScript(loader: JSBundleLoader) {
        jsHandler.post {
            try {
                val source = loader.loadScript()
                Log.i(TAG, "开始执行 bundle，共 ${source.length} 字符")
                executor?.loadApplicationScript(source, loader.sourceURL)
            } catch (t: Throwable) {
                Log.e(TAG, "加载 bundle 失败", t)
            }
        }
    }

    /** Native -> JS：调用 JS 模块的方法（RN 的 callFunction） */
    fun callFunction(module: String, method: String, argsJson: String) {
        Log.i(TAG, "-> $module.$method(${if (argsJson.length > 120) argsJson.substring(0, 120) + "…" else argsJson})")
        jsHandler.post {
            try {
                executor?.callFunction(module, method, argsJson)
            } catch (t: Throwable) {
                Log.e(TAG, "$module.$method 调用失败", t)
            }
        }
    }

    /**
     * JS -> Native：收到一批调用
     * 消息体：{"batchId":1,"calls":[["UIManager","createView",[tag,className,rootTag,props]], ...]}
     */
    private fun onFlushFromJs(payload: String) {
        mainHandler.post {
            try {
                val batch = JSONObject(payload)
                val batchId = batch.optInt("batchId", 0)
                val calls = batch.getJSONArray("calls")
                Log.i(TAG, "<- batch $batchId：${calls.length()} 次调用")

                for (i in 0 until calls.length()) {
                    val call = calls.getJSONArray(i)
                    val moduleName = call.getString(0)
                    val methodName = call.getString(1)
                    val args = call.optJSONArray(2) ?: JSONArray()
                    Log.i(TAG, "   $moduleName.$methodName(${args.toString()})")

                    val module = modules[moduleName]
                    if (module == null) {
                        Log.w(TAG, "未注册的原生模块: $moduleName")
                        continue
                    }
                    module.invoke(methodName, args)
                }

                // 一批调用结束 -> 让 UIManagerModule 去算布局、改视图
                onBatchComplete?.invoke()
            } catch (t: Throwable) {
                Log.e(TAG, "批次执行失败: $payload", t)
            }
        }
    }

    fun destroy() {
        jsHandler.post {
            try {
                executor?.close()
            } catch (t: Throwable) {
                Log.w(TAG, "释放 JS 引擎失败", t)
            }
            executor = null
        }
        jsThread.quitSafely()
    }
}