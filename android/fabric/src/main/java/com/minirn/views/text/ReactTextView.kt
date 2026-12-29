package com.minirn.views.text

import android.content.Context
import android.graphics.Canvas
import android.view.View

/**
 * 对应 RN 的 com.facebook.react.views.text.ReactTextView
 *
 * 注意它不是 ViewGroup：文本是叶子节点，内容在 JS 侧就拍平成一条字符串了。
 * 这里只负责"把这段文字画在自己身上"。
 */
class ReactTextView(context: Context) : View(context) {

    var text: String = ""
    val textAttributes = TextAttributeProps()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (text.isEmpty()) return

        val availableWidth = width - paddingLeft - paddingRight
        if (availableWidth <= 0) return

        // 和测量用的是同一个 buildLayout，保证尺寸与绘制一致
        val layout = TextLayoutManager.buildLayout(text, textAttributes, availableWidth)
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }
}