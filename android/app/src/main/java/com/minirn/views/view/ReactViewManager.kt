package com.minirn.views.view

import android.content.Context
import android.view.View
import com.minirn.uimanager.ColorPropConverter
import com.minirn.uimanager.LayoutShadowNode
import com.minirn.uimanager.PixelUtil
import com.minirn.uimanager.ReactShadowNodeImpl
import com.minirn.uimanager.ReactStylesDiffMap
import com.minirn.uimanager.ViewManager

/**
 * 对应 RN 的 com.facebook.react.views.view.ReactViewManager
 *
 * 组件名 "RCTView"：JS 里 <View> 最终 createView(tag, "RCTView", rootTag, props) 就是找它。
 *
 * 注意职责划分：布局类属性（flex/width/margin…）在 LayoutShadowNode 里就吃掉了，
 * 这里只处理"长得什么样"的属性 —— 这和 RN 的分工完全一致。
 */
class ReactViewManager(private val context: Context) : ViewManager() {

    companion object {
        const val REACT_CLASS = "RCTView"
    }

    override fun getName(): String = REACT_CLASS

    override fun createViewInstance(): View = ReactViewGroup(context)

    override fun createShadowNodeInstance(): ReactShadowNodeImpl = LayoutShadowNode()

    override fun updateProperties(view: View, props: ReactStylesDiffMap?) {
        if (props == null) return
        val v = view as ReactViewGroup

        // RN 里 backgroundColor / opacity 在 BaseViewManager，
        // borderRadius / borderWidth / borderColor 在 ReactViewManager，这里合并在一起
        if (props.hasKey("backgroundColor")) {
            v.setBackgroundColor(ColorPropConverter.getColor(props.getString("backgroundColor")))
        }
        if (props.hasKey("borderRadius")) {
            v.setBorderRadius(PixelUtil.toPixelFromDIP(props.getDouble("borderRadius")))
        }
        if (props.hasKey("borderColor")) {
            v.setBorderColor(ColorPropConverter.getColor(props.getString("borderColor")))
        }
        if (props.hasKey("borderWidth")) {
            v.setBorderWidth(PixelUtil.toPixelFromDIP(props.getDouble("borderWidth")))
        }
        if (props.hasKey("opacity")) {
            v.alpha = props.getDouble("opacity", 1.0).toFloat()
        }
    }
}