package com.minirn.bridge

/**
 * 对应 RN 的 com.facebook.react.bridge.JavaScriptExecutor
 *
 * RN 里它是 JSI 之上的 C++ 封装（HybridData），对外只暴露 getName/close；
 * 更早的版本还有 loadApplicationScript / setGlobalVariable，这里按"能看懂"的原则保留这组方法。
 *
 * 换引擎（V8 / Hermes / JSC）时，只需要再写一个实现类，上层完全不用改。
 */
interface JavaScriptExecutor {

    /** 引擎名字，对应 RN 的 getName()，日志里用来区分用的是哪个引擎 */
    fun getName(): String

    /** 执行整个 bundle（RN: loadApplicationScript） */
    fun loadApplicationScript(script: String, sourceURL: String)

    /** 在 JS 里注入一个全局变量，value 是 JSON 文本（RN: setGlobalVariable） */
    fun setGlobalVariable(name: String, value: String)

    /** 把 Java 方法挂到 JS 全局上，相当于 RN 的 JSI HostFunction */
    fun registerFunction(name: String, callback: (String) -> Unit)

    /** 调用 JS 模块的方法（RN: callFunctionReturnFlushedQueue） */
    fun callFunction(module: String, method: String, argsJson: String)

    fun executeVoidScript(script: String)

    fun close()
}