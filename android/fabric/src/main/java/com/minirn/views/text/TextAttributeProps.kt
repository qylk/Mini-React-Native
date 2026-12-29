package com.minirn.views.text

import android.graphics.Color
import android.text.Layout
import com.minirn.uimanager.ColorPropConverter
import com.minirn.uimanager.PixelUtil
import com.minirn.uimanager.ReactStylesDiffMap

/**
 * 对应 RN 的 com.facebook.react.views.text.TextAttributeProps
 *
 * 一份"文本样式"快照：颜色、字号、粗细、对齐、行高。
 * 影子节点和真实视图各持有一份，测量和绘制都读它，保证"量出来的尺寸 = 画出来的样子"。
 */
class TextAttributeProps {

    var color: Int = Color.parseColor("#111111")
    var fontSizePx: Float = 0f
    var bold: Boolean = false
    var alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    var lineSpacingExtraPx: Float = 0f

    fun apply(props: ReactStylesDiffMap) {
        if (props.hasKey("color")) {
            color = ColorPropConverter.getColor(props.getString("color"))
        }
        if (props.hasKey("fontSize")) {
            fontSizePx = PixelUtil.toPixelFromSP(props.getDouble("fontSize"))
        }
        if (props.hasKey("fontWeight")) {
            bold = isBold(props.getDynamic("fontWeight"))
        }
        if (props.hasKey("textAlign")) {
            alignment = when (props.getString("textAlign")) {
                "center" -> Layout.Alignment.ALIGN_CENTER
                "right" -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }
        }
        if (props.hasKey("lineHeight")) {
            // StaticLayout 的 lineSpacing 是"额外行距"，按字号折一个近似值
            val target = PixelUtil.toPixelFromSP(props.getDouble("lineHeight"))
            val base = if (fontSizePx > 0f) fontSizePx else PixelUtil.toPixelFromSP(14.0)
            lineSpacingExtraPx = if (target > base) target - base else 0f
        }
    }

    private fun isBold(value: Any?): Boolean {
        if (value is Number) return value.toInt() >= 600
        val s = value.toString()
        return s == "bold" || s == "700" || s == "800" || s == "900"
    }
}