package com.minirn.bridge

import android.util.Log
import com.eclipsesource.v8.JavaVoidCallback
import com.eclipsesource.v8.V8
import org.json.JSONObject

/**
 * V8 引擎实现（用 j2v8 这个 Java 绑定，所以桥接层一行 JNI 都不用写）。
 *
 * 对应 RN 里的 HermesExecutor / JSCExecutor —— 它们都是 JavaScriptExecutor 的实现。
 */
class V8Executor : JavaScriptExecutor {

    companion object {
        const val TAG = "MiniRN"
    }

    private val runtime: V8 = V8.createV8Runtime()

    override fun getName(): String = "V8Executor(j2v8)"

    override fun loadApplicationScript(script: String, sourceURL: String) {
        // 后两个参数是"脚本名 + 起始行号"，只影响异常堆栈里的定位信息
        runtime.executeScript(script, sourceURL, 0)
    }

    override fun setGlobalVariable(name: String, value: String) {
        runtime.executeVoidScript("globalThis.$name = " + JSONObject.quote(value) + ";")
    }

    override fun registerFunction(name: String, callback: (String) -> Unit) {
        runtime.registerJavaMethod(
            JavaVoidCallback { _, params -> callback(params.getString(0)) },
            name
        )
    }

    override fun callFunction(module: String, method: String, argsJson: String) {
        // 这就是 RN 的 callFunctionReturnFlushedQueue：Native 主动调用 JS 模块上的方法
        val script = "globalThis.__fbBatchedBridge.callFunctionReturnFlushedQueue(" +
            JSONObject.quote(module) + "," +
            JSONObject.quote(method) + "," +
            JSONObject.quote(argsJson) + ")"
        try {
            runtime.executeVoidScript(script)
        } catch (t: Throwable) {
            Log.e(TAG, "JS 执行异常: $module.$method", t)
            throw t
        }
    }

    override fun executeVoidScript(script: String) {
        runtime.executeVoidScript(script)
    }

    override fun close() {
        runtime.release()
    }
}