package com.minirn.views.text

import android.content.Context
import android.view.View
import com.minirn.uimanager.ReactShadowNodeImpl
import com.minirn.uimanager.ReactStylesDiffMap
import com.minirn.uimanager.ViewManager

/**
 * 对应 RN 的 com.facebook.react.views.text.ReactTextViewManager
 *
 * 组件名 "RCTText"：JS 里 <Text> 最终 createView(tag, "RCTText", ...) 就是找它。
 */
class ReactTextViewManager(private val context: Context) : ViewManager() {

    companion object {
        const val REACT_CLASS = "RCTText"
    }

    override fun getName(): String = REACT_CLASS

    override fun createViewInstance(): View = ReactTextView(context)

    override fun createShadowNodeInstance(): ReactShadowNodeImpl = ReactTextShadowNode()

    override fun updateProperties(view: View, props: ReactStylesDiffMap?) {
        if (props == null) return
        val v = view as ReactTextView
        if (props.hasKey("text")) v.text = props.getString("text") ?: ""
        v.textAttributes.apply(props)
        v.invalidate()
    }
}