package com.minirn.uimanager.events

import android.view.View
import android.view.ViewGroup

/**
 * 对应 RN 的 com.facebook.react.uimanager.TouchTargetHelper
 *
 * 作用：给一个坐标，找出"最深的、带 tag 的那个子视图"。
 * RN 也是拿 View.getId() 当 reactTag（NativeViewHierarchyManager.createView 里 view.id = tag）。
 */
object TouchTargetHelper {

    fun findTargetTagForTouch(x: Float, y: Float, view: ViewGroup): Int {
        // 从后往前找：后加进来的子视图盖在上面
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            if (x < child.left || x >= child.right || y < child.top || y >= child.bottom) continue

            // 先往深处找，找不到再用自己
            if (child is ViewGroup) {
                val tag = findTargetTagForTouch(x - child.left, y - child.top, child)
                if (tag > 0) return tag
            }
            if (child.id > 0) return child.id
        }
        return -1
    }
}