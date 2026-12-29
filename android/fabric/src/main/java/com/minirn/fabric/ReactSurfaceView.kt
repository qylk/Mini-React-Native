package com.minirn.fabric

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

/**
 * 对应 RN 的 com.facebook.react.fabric.ReactSurfaceView（新架构的根视图）。
 *
 * 职责和 Paper 的 ReactRootView 一样：
 *   1. 尺寸变化时告诉 C++（Yoga 的可用空间变了，要重新布局）
 *   2. 接收触摸，找到命中的 reactTag，交给 C++ 的事件分发
 *
 * 和 Paper 的区别：这里没有任何"调度批次"的逻辑，布局和挂载都在 C++ 那侧。
 */
class ReactSurfaceView(context: Context) : ViewGroup(context) {

    var surfaceId: Int = 1

    /** 尺寸变化回调（像素） */
    var onSurfaceSizeChanged: ((width: Int, height: Int) -> Unit)? = null

    /** 由 MountingManager 提供的命中测试 */
    var findTargetTagForTouch: ((x: Float, y: Float) -> Int)? = null

    /** 由 ReactHost 提供的事件派发（进 C++ 的 EventDispatcher） */
    var dispatchTouchEventToJs: ((tag: Int, eventName: String, x: Float, y: Float) -> Unit)? = null

    private var touchTargetTag = 0

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            onSurfaceSizeChanged?.invoke(w, h)
        }
    }

    /**
     * 子 View 的位置已经由 C++ 算好并逐个 layout 过了，这里保持不动
     * （对应 RN 里 ReactRootView 让 NativeViewHierarchyManager 绝对定位子 View 的做法）。
     */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child: View = getChildAt(i)
            child.layout(child.left, child.top, child.right, child.bottom)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchTargetTag = findTargetTagForTouch?.invoke(event.x, event.y) ?: 0
                if (touchTargetTag > 0) {
                    dispatchTouchEventToJs?.invoke(touchTargetTag, "topTouchStart", event.x, event.y)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (touchTargetTag > 0) {
                    dispatchTouchEventToJs?.invoke(touchTargetTag, "topTouchEnd", event.x, event.y)
                    touchTargetTag = 0
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (touchTargetTag > 0) {
                    dispatchTouchEventToJs?.invoke(touchTargetTag, "topTouchCancel", event.x, event.y)
                    touchTargetTag = 0
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }
}
