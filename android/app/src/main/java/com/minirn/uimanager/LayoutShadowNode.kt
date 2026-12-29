package com.minirn.uimanager

import com.facebook.yoga.YogaAlign
import com.facebook.yoga.YogaEdge
import com.facebook.yoga.YogaFlexDirection
import com.facebook.yoga.YogaJustify
import com.facebook.yoga.YogaPositionType
import com.facebook.yoga.YogaWrap

/**
 * 对应 RN 的 com.facebook.react.uimanager.LayoutShadowNode
 *
 * 它负责把"样式"翻译成 Yoga 的属性。方法名和 RN 保持一致（setWidth / setMargin / setFlex ...），
 * 因为 RN 就是靠这些同名的 setter + 反射把 props 灌进来的；
 * 这里改成显式 when 分发，行为一样但更好读。
 *
 * 单位：进来的数字是 dp，出去给 Yoga 的是 px。
 */
open class LayoutShadowNode : ReactShadowNodeImpl() {

    override fun updateProperties(props: ReactStylesDiffMap?) {
        if (props == null) return
        for (key in props.keys()) {
            val value = props.getDynamic(key) ?: continue
            when (key) {
                /* ---------- flex 布局 ---------- */
                "flex" -> setFlex(number(value))
                "flexGrow" -> yogaNode.setFlexGrow(number(value))
                "flexShrink" -> yogaNode.setFlexShrink(number(value))
                "flexBasis" -> setFlexBasis(value)
                "flexDirection" -> setFlexDirection(flexDirectionOf(value))
                "flexWrap" -> setWrap(wrapOf(value))
                "justifyContent" -> setJustifyContent(justifyOf(value))
                "alignItems" -> setAlignItems(alignOf(value))
                "alignSelf" -> setAlignSelf(alignOf(value))
                "alignContent" -> setAlignContent(alignOf(value))

                /* ---------- 尺寸 ---------- */
                "width" -> setWidth(value)
                "height" -> setHeight(value)
                "minWidth" -> setMinWidth(value)
                "maxWidth" -> setMaxWidth(value)
                "minHeight" -> setMinHeight(value)
                "maxHeight" -> setMaxHeight(value)

                /* ---------- 内外边距 / 边框 ---------- */
                "margin" -> setMargin(YogaEdge.ALL, value)
                "marginHorizontal" -> setMargin(YogaEdge.HORIZONTAL, value)
                "marginVertical" -> setMargin(YogaEdge.VERTICAL, value)
                "marginTop" -> setMargin(YogaEdge.TOP, value)
                "marginRight" -> setMargin(YogaEdge.RIGHT, value)
                "marginBottom" -> setMargin(YogaEdge.BOTTOM, value)
                "marginLeft" -> setMargin(YogaEdge.LEFT, value)

                "padding" -> setPadding(YogaEdge.ALL, value)
                "paddingHorizontal" -> setPadding(YogaEdge.HORIZONTAL, value)
                "paddingVertical" -> setPadding(YogaEdge.VERTICAL, value)
                "paddingTop" -> setPadding(YogaEdge.TOP, value)
                "paddingRight" -> setPadding(YogaEdge.RIGHT, value)
                "paddingBottom" -> setPadding(YogaEdge.BOTTOM, value)
                "paddingLeft" -> setPadding(YogaEdge.LEFT, value)

                "borderWidth" -> setBorder(YogaEdge.ALL, value)

                /* ---------- 定位 ---------- */
                "position" -> setPositionType(
                    if (value.toString() == "absolute") YogaPositionType.ABSOLUTE else YogaPositionType.RELATIVE
                )
                "top" -> setPosition(YogaEdge.TOP, value)
                "right" -> setPosition(YogaEdge.RIGHT, value)
                "bottom" -> setPosition(YogaEdge.BOTTOM, value)
                "left" -> setPosition(YogaEdge.LEFT, value)

                // 其余键（backgroundColor / fontSize / text …）归 ViewManager / 文本影子节点管
                else -> {}
            }
        }
    }

    /* ---------------- 和 RN 同名的 setter ---------------- */

    open fun setWidth(value: Any?) = applyDimension(
        value,
        { yogaNode.setWidth(it) },
        { yogaNode.setWidthPercent(it) },
        { yogaNode.setWidthAuto() }
    )

    open fun setHeight(value: Any?) = applyDimension(
        value,
        { yogaNode.setHeight(it) },
        { yogaNode.setHeightPercent(it) },
        { yogaNode.setHeightAuto() }
    )

    open fun setMinWidth(value: Any?) = applyDimension(
        value, { yogaNode.setMinWidth(it) }, { yogaNode.setMinWidthPercent(it) }
    )

    open fun setMaxWidth(value: Any?) = applyDimension(
        value, { yogaNode.setMaxWidth(it) }, { yogaNode.setMaxWidthPercent(it) }
    )

    open fun setMinHeight(value: Any?) = applyDimension(
        value, { yogaNode.setMinHeight(it) }, { yogaNode.setMinHeightPercent(it) }
    )

    open fun setMaxHeight(value: Any?) = applyDimension(
        value, { yogaNode.setMaxHeight(it) }, { yogaNode.setMaxHeightPercent(it) }
    )

    open fun setFlexBasis(value: Any?) = applyDimension(
        value, { yogaNode.setFlexBasis(it) }, { yogaNode.setFlexBasisPercent(it) }
    )

    open fun setFlex(value: Float) = yogaNode.setFlex(value)

    open fun setFlexDirection(direction: YogaFlexDirection) = yogaNode.setFlexDirection(direction)

    open fun setWrap(wrap: YogaWrap) = yogaNode.setWrap(wrap)

    open fun setJustifyContent(justify: YogaJustify) = yogaNode.setJustifyContent(justify)

    open fun setAlignItems(align: YogaAlign) = yogaNode.setAlignItems(align)

    open fun setAlignSelf(align: YogaAlign) = yogaNode.setAlignSelf(align)

    open fun setAlignContent(align: YogaAlign) = yogaNode.setAlignContent(align)

    open fun setPositionType(type: YogaPositionType) = yogaNode.setPositionType(type)

    open fun setPosition(edge: YogaEdge, value: Any?) = applyDimension(
        value, { yogaNode.setPosition(edge, it) }, { yogaNode.setPositionPercent(edge, it) }
    )

    open fun setMargin(edge: YogaEdge, value: Any?) {
        val auto = value is String && value == "auto"
        val percent = value is String && value.endsWith("%")
        val amount = pixelAmount(value)
        when {
            auto -> yogaNode.setMarginAuto(edge)
            percent -> yogaNode.setMarginPercent(edge, amount)
            else -> yogaNode.setMargin(edge, amount)
        }
    }

    open fun setPadding(edge: YogaEdge, value: Any?) {
        if (value is String && value.endsWith("%")) {
            yogaNode.setPaddingPercent(edge, percentAmount(value))
        } else {
            yogaNode.setPadding(edge, pixelAmount(value))
        }
    }

    open fun setBorder(edge: YogaEdge, value: Any?) = yogaNode.setBorder(edge, pixelAmount(value))

    /* ---------------- 小工具 ---------------- */

    private inline fun applyDimension(
        value: Any?,
        exact: (Float) -> Unit,
        percent: (Float) -> Unit,
        noinline auto: (() -> Unit)? = null
    ) {
        when (value) {
            is Number -> exact(PixelUtil.toPixelFromDIP(value.toDouble()))
            is String -> when {
                value == "auto" -> auto?.invoke()
                value.endsWith("%") -> percent(percentAmount(value))
                else -> value.toFloatOrNull()?.let { exact(PixelUtil.toPixelFromDIP(it.toDouble())) }
            }
            else -> {}
        }
    }

    private fun pixelAmount(value: Any?): Float = when (value) {
        is Number -> PixelUtil.toPixelFromDIP(value.toDouble())
        is String -> value.toFloatOrNull()?.let { PixelUtil.toPixelFromDIP(it.toDouble()) } ?: 0f
        else -> 0f
    }

    private fun percentAmount(value: Any?): Float =
        value.toString().removeSuffix("%").toFloatOrNull() ?: 0f

    private fun number(value: Any?): Float = when (value) {
        is Number -> value.toFloat()
        is String -> value.toFloatOrNull() ?: 0f
        else -> 0f
    }

    private fun flexDirectionOf(value: Any?): YogaFlexDirection = when (value.toString()) {
        "row" -> YogaFlexDirection.ROW
        "row-reverse" -> YogaFlexDirection.ROW_REVERSE
        "column-reverse" -> YogaFlexDirection.COLUMN_REVERSE
        else -> YogaFlexDirection.COLUMN
    }

    private fun wrapOf(value: Any?): YogaWrap = when (value.toString()) {
        "wrap" -> YogaWrap.WRAP
        "wrap-reverse" -> YogaWrap.WRAP_REVERSE
        else -> YogaWrap.NO_WRAP
    }

    private fun justifyOf(value: Any?): YogaJustify = when (value.toString()) {
        "center" -> YogaJustify.CENTER
        "flex-end" -> YogaJustify.FLEX_END
        "space-between" -> YogaJustify.SPACE_BETWEEN
        "space-around" -> YogaJustify.SPACE_AROUND
        "space-evenly" -> YogaJustify.SPACE_EVENLY
        else -> YogaJustify.FLEX_START
    }

    private fun alignOf(value: Any?): YogaAlign = when (value.toString()) {
        "center" -> YogaAlign.CENTER
        "flex-end" -> YogaAlign.FLEX_END
        "flex-start" -> YogaAlign.FLEX_START
        "baseline" -> YogaAlign.BASELINE
        "space-between" -> YogaAlign.SPACE_BETWEEN
        "space-around" -> YogaAlign.SPACE_AROUND
        "auto" -> YogaAlign.AUTO
        else -> YogaAlign.STRETCH // RN / Yoga 的默认值
    }
}