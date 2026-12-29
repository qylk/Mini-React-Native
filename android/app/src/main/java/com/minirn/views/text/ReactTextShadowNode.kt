package com.minirn.views.text

import android.util.Log
import com.facebook.yoga.YogaMeasureFunction
import com.facebook.yoga.YogaMeasureMode
import com.facebook.yoga.YogaMeasureOutput
import com.minirn.uimanager.LayoutShadowNode
import com.minirn.uimanager.ReactStylesDiffMap
import kotlin.math.ceil
import kotlin.math.max

/**
 * 对应 RN 的 com.facebook.react.views.text.ReactTextShadowNode
 *
 * 文本影子节点有个特殊职责：它必须给 Yoga 一个 measure 函数。
 * 因为 Yoga 是纯布局引擎，它不知道"Hello MiniRN"这几个字母有多宽 ——
 * 只能回调给平台，让平台真的去量一次。
 */
class ReactTextShadowNode : LayoutShadowNode() {

    companion object {
        const val TAG = "MiniRN"
        const val LOG_MEASURE = true
    }

    var text: String = ""
    val textAttributes = TextAttributeProps()

    init {
        yogaNode.setMeasureFunction(YogaMeasureFunction { _, width, widthMode, _, _ ->
            measure(width, widthMode)
        })
    }

    override fun updateProperties(props: ReactStylesDiffMap?) {
        // 先让父类吃掉布局类属性（flex / margin / width …）
        super.updateProperties(props)

        if (props != null) {
            if (props.hasKey("text")) text = props.getString("text") ?: ""
            textAttributes.apply(props)
        }

        // 文本节点必须手动标脏：它的“内容”变了，Yoga 自己看不出来。
        // 注意：只有挂了 measure 函数的叶子节点才能 dirty()，普通容器调它会直接抛异常。
        yogaNode.dirty()
    }

    /** Yoga 回调进来：给我可用宽度，还回真实尺寸 */
    private fun measure(availableWidth: Float, widthMode: YogaMeasureMode): Long {
        val content = if (text.isEmpty()) " " else text

        if (widthMode == YogaMeasureMode.UNDEFINED || availableWidth <= 0f) {
            val paint = TextLayoutManager.createTextPaint(textAttributes)
            val metrics = paint.fontMetrics
            val width = ceil(paint.measureText(content).toDouble()).toInt()
            val height = ceil((metrics.descent - metrics.ascent).toDouble()).toInt()
            if (LOG_MEASURE) Log.i(TAG, "   measureText(\"$content\") -> ${width}x$height (intrinsic)")
            return YogaMeasureOutput.make(width, height)
        }

        val layout = TextLayoutManager.buildLayout(content, textAttributes, availableWidth.toInt())
        var widestLine = 0f
        for (i in 0 until layout.lineCount) {
            widestLine = max(widestLine, layout.getLineWidth(i))
        }
        val width = if (widthMode == YogaMeasureMode.EXACTLY) availableWidth else widestLine
        if (LOG_MEASURE) {
            Log.i(
                TAG,
                "   measureText(\"$content\") -> ${ceil(width.toDouble()).toInt()}x${layout.height} " +
                    "(avail=$availableWidth, mode=$widthMode)"
            )
        }
        return YogaMeasureOutput.make(ceil(width.toDouble()).toInt(), layout.height)
    }
}