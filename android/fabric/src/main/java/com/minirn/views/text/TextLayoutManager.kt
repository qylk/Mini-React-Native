package com.minirn.views.text

import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.minirn.uimanager.PixelUtil

/**
 * 对应 RN 的 com.facebook.react.views.text.TextLayoutManager
 *
 * 文本的"测量"和"绘制"都走这里，用的是同一套 TextPaint + StaticLayout，
 * 这样 Yoga 量出来的尺寸和真正画出来的结果才不会差一两个像素。
 */
object TextLayoutManager {

    fun createTextPaint(attributes: TextAttributeProps): TextPaint {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
        paint.color = attributes.color
        paint.textSize =
            if (attributes.fontSizePx > 0f) attributes.fontSizePx
            else PixelUtil.toPixelFromSP(14.0)
        paint.typeface = Typeface.create(
            Typeface.DEFAULT,
            if (attributes.bold) Typeface.BOLD else Typeface.NORMAL
        )
        return paint
    }

    fun buildLayout(text: String, attributes: TextAttributeProps, widthPx: Int): StaticLayout {
        return StaticLayout.Builder
            .obtain(text, 0, text.length, createTextPaint(attributes), if (widthPx < 1) 1 else widthPx)
            .setIncludePad(false)
            .setAlignment(attributes.alignment)
            .setLineSpacing(attributes.lineSpacingExtraPx, 1f)
            .build()
    }

    /** 段落对齐枚举也放在这里，方便对照 */
    fun defaultAlignment(): Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
}