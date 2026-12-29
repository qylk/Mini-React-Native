package com.minirn

import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import com.minirn.uimanager.events.JSTouchDispatcher
import com.minirn.views.view.ReactViewGroup

/**
 * 对应 RN 的 com.facebook.react.ReactRootView
 *
 * 它是整棵树的根：id = 1 就是 JS 侧的 rootTag（JS 分配 tag 时从 2 开始）。
 * 另外它负责两件事：
 *   1. 尺寸变化时通知上层重新布局（RN 里也是 root view 触发）
 *   2. 触摸事件交给 JSTouchDispatcher 翻译成 JS 事件
 */
class ReactRootView(context: Context) : ReactViewGroup(context) {

    var jsTouchDispatcher: JSTouchDispatcher? = null

    /** 尺寸确定/变化后的回调，由 ReactInstanceManager 接到 UIManagerModule.updateRootView */
    var onRootViewSizeChanged: ((Int, Int) -> Unit)? = null

    private var lastWidth = 0
    private var lastHeight = 0

    init {
        id = 1
        setBackgroundColor(Color.WHITE)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        if (w == lastWidth && h == lastHeight) return
        lastWidth = w
        lastHeight = h
        onRootViewSizeChanged?.invoke(w, h)
    }

    /** 所有触摸都走自己的 JS 分发器（对应 RN 的 ReactRootView.dispatchTouchEvent） */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val dispatcher = jsTouchDispatcher ?: return super.dispatchTouchEvent(event)
        dispatcher.handleTouchEvent(event, this)
        return true
    }
}