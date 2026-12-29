package com.minirn.uimanager.events

import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import com.minirn.uimanager.NativeViewHierarchyManager
import com.minirn.uimanager.PixelUtil
import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.uimanager.JSTouchDispatcher
 *
 * 它把 Android 的 MotionEvent 翻译成 JS 认识的事件：
 *   ACTION_DOWN  -> topTouchStart
 *   ACTION_UP    -> topTouchEnd
 *   ACTION_CANCEL-> topTouchCancel
 *
 * 简化点：RN 还处理多点触控、事件池化、PointerEvents；我们只做单指。
 */
class JSTouchDispatcher(
    private val eventEmitter: RCTEventEmitter,
    private val nativeViewHierarchyManager: NativeViewHierarchyManager
) {

    companion object {
        const val TAG = "MiniRN"
    }

    /** 按下时命中的目标，抬起/取消时沿用它（保证 start/end 是同一个 target） */
    private var targetTag = -1

    fun handleTouchEvent(event: MotionEvent, rootView: ViewGroup) {
        Log.i(TAG, "handleTouchEvent(action=${event.actionMasked}) at (${event.x}, ${event.y})")
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                targetTag = TouchTargetHelper.findTargetTagForTouch(event.x, event.y, rootView)
                Log.i(TAG, "  targetTag=$targetTag")
                if (targetTag > 0) dispatchEvent(TouchEventType.START, event)
            }

            MotionEvent.ACTION_UP -> {
                if (targetTag > 0) {
                    dispatchEvent(TouchEventType.END, event)
                    targetTag = -1
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                if (targetTag > 0) {
                    dispatchEvent(TouchEventType.CANCEL, event)
                    targetTag = -1
                }
            }
        }
    }

    private fun dispatchEvent(type: TouchEventType, event: MotionEvent) {
        val target = nativeViewHierarchyManager.resolveView(targetTag)
        if (target == null) {
            Log.w(TAG, "  resolveView($targetTag) 为 null")
            return
        }

        // locationX/locationY 是"相对目标视图自己"的坐标，单位 dp（RN 的约定）
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        val density = PixelUtil.getDensity().toDouble()

        val params = JSONObject()
            .put("target", targetTag)
            .put("locationX", (event.rawX - location[0]) / density)
            .put("locationY", (event.rawY - location[1]) / density)
            .put("timestamp", System.currentTimeMillis())

        Log.i(TAG, "  -> ${TouchEventType.getJSEventName(type)} target=$targetTag $params")
        eventEmitter.receiveEvent(targetTag, TouchEventType.getJSEventName(type), params)
    }
}