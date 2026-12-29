package com.minirn.uimanager

import android.util.Log
import android.view.View

/**
 * 对应 RN 的 com.facebook.react.uimanager.UIImplementation
 *
 * 它是"JS 命令"和"视图操作"之间的中间层：
 *   收到 createView/updateView/manageChildren 时，只改**影子树**（ReactShadowNode）
 *   并且把对应的视图操作塞进 UIViewOperationQueue；
 *   到 dispatchViewUpdates 才让 Yoga 算一遍布局，再由队列去改真实 View。
 *
 * 一句话：这一层碰数据，不碰像素。
 */
class UIImplementation(
    private val viewManagerRegistry: ViewManagerRegistry,
    private val operationsQueue: UIViewOperationQueue
) {

    companion object {
        const val TAG = "MiniRN"
        const val LOG_LAYOUT = true
    }

    private val shadowNodeRegistry = ShadowNodeRegistry()

    /* ---------------- 根视图 ---------------- */

    fun registerRootView(rootView: View, tag: Int) {
        val rootNode = ReactShadowNodeImpl()
        rootNode.reactTag = tag
        rootNode.viewClassName = "RCTRootView"
        rootNode.isRootNode = true
        // 用根视图当前尺寸兜底：即使 onSizeChanged 还没来，也能先算一次
        rootNode.widthMeasureSpec = rootView.width.toFloat()
        rootNode.heightMeasureSpec = rootView.height.toFloat()
        shadowNodeRegistry.addRootNode(rootNode)
        operationsQueue.addRootView(tag, rootView)
    }

    /** 根视图尺寸变化时更新"可用空间"（RN: UIImplementation.updateRootView） */
    fun updateRootView(tag: Int, width: Int, height: Int) {
        val rootNode = shadowNodeRegistry.getNode(tag) ?: return
        rootNode.widthMeasureSpec = width.toFloat()
        rootNode.heightMeasureSpec = height.toFloat()
    }

    /* ---------------- JS 命令的落点 ---------------- */

    fun createView(tag: Int, className: String, rootTag: Int, props: ReactStylesDiffMap?) {
        val viewManager = viewManagerRegistry.get(className)
        val shadowNode = viewManager.createShadowNodeInstance()
        shadowNode.reactTag = tag
        shadowNode.rootTag = rootTag
        shadowNode.viewClassName = className
        shadowNode.updateProperties(props)
        shadowNodeRegistry.addNode(shadowNode)
        operationsQueue.enqueueCreateView(className, tag, props)
    }

    fun updateView(tag: Int, className: String, props: ReactStylesDiffMap?) {
        val shadowNode = shadowNodeRegistry.getNode(tag) ?: return
        shadowNode.updateProperties(props)
        operationsQueue.enqueueUpdateProperties(tag, className, props ?: ReactStylesDiffMap(org.json.JSONObject()))
    }

    fun manageChildren(
        viewTag: Int,
        moveFrom: IntArray?,
        moveTo: IntArray?,
        addChildTags: IntArray?,
        addAtIndices: IntArray?,
        removeFrom: IntArray?
    ) {
        val parent = shadowNodeRegistry.getNode(viewTag) ?: return

        // 1) 删除：必须从大下标往小删，前面的删掉会让后面的下标错位
        removeFrom?.sortedArrayDescending()?.forEach { index ->
            if (index >= 0 && index < parent.childCount) parent.removeChildAt(index)
        }

        // 2) 插入：影子节点列表和 Yoga 子树在 addChildAt 里一起改
        val viewsToAdd = ArrayList<ViewAtIndex>()
        addChildTags?.forEachIndexed { i, childTag ->
            val child = shadowNodeRegistry.getNode(childTag)
            if (child != null) {
                val index = addAtIndices?.getOrNull(i) ?: parent.childCount
                parent.addChildAt(child, index)
                viewsToAdd.add(ViewAtIndex(childTag, index))
            }
        }

        // moveFrom/moveTo（重排）我们暂不支持，RN 里也是先移除再插入实现的
        if (moveFrom != null && moveFrom.isNotEmpty() && moveTo != null) {
            Log.w(TAG, "暂不支持 moveFrom/moveTo（顺序调整），已忽略")
        }

        operationsQueue.enqueueManageChildren(viewTag, removeFrom, viewsToAdd, null)
    }

    /* ---------------- 一批命令结束：算布局 -> 改视图 ---------------- */

    fun dispatchViewUpdates(batchId: Int) {
        updateViewHierarchy()
        operationsQueue.dispatchViewUpdates(batchId)
    }

    /**
     * 对应 RN 的 updateViewHierarchy：
     * 对每个根节点算一次布局，然后把 frame 变成 UpdateLayoutOperation 排进队列。
     */
    private fun updateViewHierarchy() {
        for (rootTag in shadowNodeRegistry.getRootTags()) {
            val root = shadowNodeRegistry.getNode(rootTag) ?: continue
            if (root.widthMeasureSpec <= 0f || root.heightMeasureSpec <= 0f) {
                Log.w(TAG, "根节点 $rootTag 尺寸还没准备好，跳过布局")
                continue
            }
            root.calculateLayout()
            root.dispatchUpdates(0f, 0f, operationsQueue)
            if (LOG_LAYOUT) {
                Log.i(
                    TAG,
                    "   calculateLayout(${root.widthMeasureSpec.toInt()}x${root.heightMeasureSpec.toInt()})，影子树："
                )
                dumpTree(root, "")
            }
        }
    }

    /** 把布局树打印出来 —— 学习时最直观的一个窗口 */
    private fun dumpTree(node: ReactShadowNodeImpl, indent: String) {
        for (i in 0 until node.childCount) {
            val child = node.getChildAt(i)
            val y = child.yogaNode
            Log.i(
                TAG,
                "     $indent#${child.reactTag} ${child.viewClassName} " +
                    "frame=(${Math.round(y.layoutX)},${Math.round(y.layoutY)}," +
                    "${Math.round(y.layoutWidth)}x${Math.round(y.layoutHeight)})"
            )
            dumpTree(child, "$indent  ")
        }
    }
}