package com.minirn.fabric

import android.text.Layout
import com.minirn.uimanager.PixelUtil
import com.minirn.views.text.TextAttributeProps
import com.minirn.views.text.TextLayoutManager
import kotlin.math.ceil

/**
 * 文本测量 —— 对应 RN 的 com.facebook.react.views.text.TextLayoutManager 里
 * 被 C++ 通过 JNI 调用的那段（RN 走的是 TextLayoutManagerDelegate / Binding.cpp）。
 *
 * Fabric 的 ParagraphShadowNode 在 C++ 里，但真正量文字还得靠 Android 的 StaticLayout，
 * 所以 Yoga 的 measure 回调会跨一次 JNI 落到这里。
 */
object TextMeasurementHelper {

    /** 返回 [width, height]（px）；width 一定是整数像素，和绘制时的排版宽度完全一致 */
    @JvmStatic
    fun measure(text: String, fontSizeSp: Float, bold: Boolean, maxWidthPx: Float): FloatArray {
        val attributes = TextAttributeProps()
        attributes.fontSizePx = PixelUtil.toPixelFromSP(fontSizeSp.toDouble())
        attributes.bold = bold
        attributes.alignment = Layout.Alignment.ALIGN_NORMAL

        val paint = TextLayoutManager.createTextPaint(attributes)
        val intrinsicWidth = paint.measureText(text)
        val available = if (maxWidthPx.isFinite() && maxWidthPx > 0f) maxWidthPx else Float.MAX_VALUE

        return if (intrinsicWidth <= available) {
            // 兜底余量：StaticLayout 按整 px 断行，而 paint.measureText 返回浮点 advance，
            // 两者差零点几像素就会把最后一个词挤到下一行（"Hello " / "MiniRN"）。
            // 所以宽度取 ceil + 1，高度也用同一个整数宽度算出来，Yoga 的框和绘制结果才对得上。
            val widthPx = ceil(intrinsicWidth).toInt() + 1
            val layout = TextLayoutManager.buildLayout(text, attributes, widthPx)
            floatArrayOf(widthPx.toFloat(), layout.height.toFloat())
        } else {
            // 放不下：按可用宽度断行，宽度同样收敛成整数
            val widthPx = available.toInt()
            val layout = TextLayoutManager.buildLayout(text, attributes, widthPx)
            floatArrayOf(widthPx.toFloat(), layout.height.toFloat())
        }
    }
}
