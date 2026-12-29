package com.minirn.uimanager.events

import com.minirn.bridge.CatalystInstanceImpl
import org.json.JSONArray
import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.uimanager.events.RCTEventEmitter
 *
 * 全项目唯一的"Native -> JS"事件出口。RN 里它是一个 NativeModule，
 * JS 侧的 receiveEvent 是自动生成的 wrapper；这里直接调桥同名的 JS 模块。
 */
interface RCTEventEmitter {
    fun receiveEvent(targetTag: Int, eventName: String, params: JSONObject)
}

class RCTEventEmitterImpl(private val catalystInstance: CatalystInstanceImpl) : RCTEventEmitter {

    override fun receiveEvent(targetTag: Int, eventName: String, params: JSONObject) {
        // 对应 RN: RCTEventEmitter.receiveEvent(tag, eventName, params)
        val args = JSONArray().put(targetTag).put(eventName).put(params)
        catalystInstance.callFunction("RCTEventEmitter", "receiveEvent", args.toString())
    }
}