package com.minirn.uimanager

import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.uimanager.ReactStylesDiffMap
 *
 * 一次 props 变更的只读视图。注意：style 在 JS 侧就已经被拍平成平铺键值了
 * （RN 的 ReactNativeAttributePayload 也是这么干的），所以这里读到的是
 * { flex: 1, backgroundColor: '#3B6BFF' }，而不是嵌套的 style 对象。
 */
class ReactStylesDiffMap(val map: JSONObject) {

    fun hasKey(name: String): Boolean = map.has(name) && !map.isNull(name)

    fun isNull(name: String): Boolean = map.has(name) && map.isNull(name)

    fun getString(name: String): String? = if (hasKey(name)) map.optString(name) else null

    fun getDouble(name: String, def: Double = 0.0): Double =
        if (hasKey(name)) map.optDouble(name, def) else def

    fun getInt(name: String, def: Int = 0): Int = if (hasKey(name)) map.optInt(name, def) else def

    fun getBoolean(name: String, def: Boolean = false): Boolean =
        if (hasKey(name)) map.optBoolean(name, def) else def

    /** 原始值：可能是 Number 也可能是 String（"50%" / "auto"） */
    fun getDynamic(name: String): Any? = if (hasKey(name)) map.get(name) else null

    fun keys(): List<String> = map.keys().asSequence().toList()

    override fun toString(): String = map.toString()
}