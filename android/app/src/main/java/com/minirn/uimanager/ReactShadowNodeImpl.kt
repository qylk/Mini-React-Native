package com.minirn.uimanager

import com.facebook.yoga.YogaNode
import com.facebook.yoga.YogaNodeFactory

/**
 * 对应 RN 的 com.facebook.react.uimanager.ReactShadowNodeImpl
 *
 * 布局树（shadow tree）的节点：只管"位置和尺寸"，一个像素都不画。
 * 它同时牵着 Yoga 节点和上下级关系，是 Yoga 布局和 Android View 树之间的桥梁。
 *
 * 一个关键点（也是本项目最早踩的坑）：JS 改结构时，
 * 影子节点列表、Yoga 子树、Android View 树这三棵树必须一起改，否则布局算不出来。
 */
open class ReactShadowNodeImpl {

    /** JS 分配的 tag，View 那边也用 view.id = tag 记着（RN 同样用 View.getId() 当 reactTag） */
    var reactTag: Int = -1

    /** 属于哪个根（RN 用它支持多 root / 多 Surface） */
    var rootTag: Int = -1

    /** 组件名：RCTView / RCTText / RCTRootView */
    var viewClassName: String = ""

    var isRootNode: Boolean = false

    /** 根节点的可用空间（RN 里是 width/heightMeasureSpec） */
    var widthMeasureSpec: Float = 0f
    var heightMeasureSpec: Float = 0f

    val yogaNode: YogaNode = YogaNodeFactory.create()

    var parent: ReactShadowNodeImpl? = null
    private val children = ArrayList<ReactShadowNodeImpl>()

    val childCount: Int get() = children.size

    fun getChildAt(index: Int): ReactShadowNodeImpl = children[index]

    fun addChildAt(child: ReactShadowNodeImpl, index: Int) {
        children.add(index, child)
        child.parent = this
        // ★ Yoga 只认自己的子树，这里必须同步
        yogaNode.addChildAt(child.yogaNode, index)
    }

    fun removeChildAt(index: Int): ReactShadowNodeImpl {
        val child = children.removeAt(index)
        child.parent = null
        yogaNode.removeChildAt(index)
        return child
    }

    /** 对应 RN 的 updateProperties：布局类属性由 LayoutShadowNode 覆盖实现 */
    open fun updateProperties(props: ReactStylesDiffMap?) {}

    /** 让 Yoga 算这一棵子树（只有根节点会被调用） */
    fun calculateLayout() {
        yogaNode.calculateLayout(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * 对应 RN 的 dispatchUpdates：把 Yoga 算出来的 frame 变成一条条
     * enqueueUpdateLayout 排进队列 —— 注意它**不直接改 View**，
     * 这样"算布局"和"改视图"彻底分开，跟 RN 一模一样。
     *
     * absoluteX/absoluteY 是 RN 用来判断布局是否真的变了（避免无谓的 mount），
     * 这里保留参数以便对照，只做累加。
     */
    open fun dispatchUpdates(absoluteX: Float, absoluteY: Float, queue: UIViewOperationQueue) {
        val x = yogaNode.layoutX
        val y = yogaNode.layoutY
        queue.enqueueUpdateLayout(
            parent?.reactTag ?: -1,
            reactTag,
            Math.round(x),
            Math.round(y),
            Math.round(yogaNode.layoutWidth),
            Math.round(yogaNode.layoutHeight)
        )
        for (child in children) {
            child.dispatchUpdates(absoluteX + x, absoluteY + y, queue)
        }
    }
}