package com.minirn.uimanager.events

/**
 * 对应 RN 的 com.facebook.react.uimanager.events.TouchEventType
 *
 * 事件名用的是 RN 的"冒泡事件名"（topXxx），JS 侧再映射成 onTouchStart 这类 prop 名。
 */
enum class TouchEventType(val jsEventName: String) {
    START("topTouchStart"),
    END("topTouchEnd"),
    CANCEL("topTouchCancel");

    companion object {
        fun getJSEventName(type: TouchEventType): String = type.jsEventName
    }
}