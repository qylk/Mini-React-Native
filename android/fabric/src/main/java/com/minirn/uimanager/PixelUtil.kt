package com.minirn.uimanager

import android.content.Context

/**
 * 对应 RN 的 com.facebook.react.uimanager.PixelUtil
 *
 * JS 里写的所有数字都是 dp（RN 的逻辑像素），进 Yoga 之前必须换成 px，
 * 因为 Yoga 内部只认 px，布局结果也是 px。
 */
object PixelUtil {

    private var density = 1f
    private var scaledDensity = 1f

    fun init(context: Context) {
        val dm = context.resources.displayMetrics
        density = dm.density
        scaledDensity = dm.scaledDensity
    }

    fun toPixelFromDIP(value: Double): Float = (value * density).toFloat()

    /** 字体要用 scaledDensity：用户改系统字号时文字要跟着变（RN 也是这样） */
    fun toPixelFromSP(value: Double): Float = (value * scaledDensity).toFloat()

    fun getDensity(): Float = density
}