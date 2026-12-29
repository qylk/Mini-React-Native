package com.minirn.views.view

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import kotlin.math.roundToInt

/**
 * 对应 RN 的 com.facebook.react.views.view.ReactViewGroup
 *
 * 它是所有"盒子"类组件的原生视图（对应 iOS 的 RCTView）：
 *   - 是个 ViewGroup，因为 RN 里每个 View 都能装子 View
 *   - 自己不做任何布局计算，尺寸/位置全由 Yoga 算好后由 NativeViewHierarchyManager 写进来
 *   - 背景、圆角、边框这些"视觉属性"在这里落地
 */
open class ReactViewGroup(context: Context) : ViewGroup(context) {

    private var backgroundColorValue = Color.TRANSPARENT
    private var borderRadiusPx = 0f
    private var borderWidthPx = 0f
    private var borderColor = Color.TRANSPARENT

    init {
        clipChildren = false
    }

    /** 尺寸不听 Android 的，直接用 NativeViewHierarchyManager 传进来的 EXACTLY 值 */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec)
        )
    }

    /**
     * 空实现：子视图的位置由 NativeViewHierarchyManager.updateLayout 直接 layout() 写入。
     * 这里如果按 Android 的规矩再排一遍，就会把 Yoga 算好的 frame 覆盖掉。
     */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {}

    /* ---------------- 视觉属性（和 RN 的同名方法一致） ---------------- */

    override fun setBackgroundColor(color: Int) {
        backgroundColorValue = color
        updateBackgroundDrawable()
    }

    fun setBorderRadius(radiusPx: Float) {
        borderRadiusPx = radiusPx
        updateBackgroundDrawable()
    }

    fun setBorderWidth(widthPx: Float) {
        borderWidthPx = widthPx
        updateBackgroundDrawable()
    }

    fun setBorderColor(color: Int) {
        borderColor = color
        updateBackgroundDrawable()
    }

    private fun updateBackgroundDrawable() {
        if (borderRadiusPx <= 0f && borderWidthPx <= 0f) {
            background = null
            super.setBackgroundColor(backgroundColorValue)
            return
        }
        background = GradientDrawable().apply {
            setColor(backgroundColorValue)
            if (borderRadiusPx > 0f) cornerRadius = borderRadiusPx
            if (borderWidthPx > 0f) setStroke(borderWidthPx.roundToInt(), borderColor)
        }
    }
}