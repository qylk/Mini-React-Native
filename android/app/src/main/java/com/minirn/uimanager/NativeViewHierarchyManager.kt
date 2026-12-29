package com.minirn.uimanager

import android.graphics.Color
import android.util.Log
import android.view.View

/**
 * 对应 RN 的 com.facebook.react.uimanager.NativeViewHierarchyManager
 *
 * 它是唯一真正碰 Android View 树的地方：new View、addView、measure/layout。
 * RN 里这些方法都在 UI 线程上被 UIViewOperationQueue 一个个调过来。
 */
class NativeViewHierarchyManager(private val viewManagerRegistry: ViewManagerRegistry) {

    companion object {
        const val TAG = "MiniRN"
    }

    /** tag -> 视图；和影子树一一对应 */
    private val tagsToViews = HashMap<Int, View>()
    private val tagsToViewManagers = HashMap<Int, ViewManager>()
    private val rootTags = HashSet<Int>()

    fun addRootView(tag: Int, rootView: View) {
        rootTags.add(tag)
        tagsToViews[tag] = rootView
        // RN 也用 View.getId() 当作 reactTag，触摸命中时就是靠它反查
        rootView.id = tag
    }

    fun createView(tag: Int, className: String, initialProps: ReactStylesDiffMap?) {
        val viewManager = viewManagerRegistry.get(className)
        val view = viewManager.createViewInstance()
        view.id = tag
        viewManager.updateProperties(view, initialProps)
        tagsToViews[tag] = view
        tagsToViewManagers[tag] = viewManager
    }

    fun updateProperties(tag: Int, props: ReactStylesDiffMap) {
        val view = tagsToViews[tag] ?: return
        val viewManager = tagsToViewManagers[tag] ?: return
        viewManager.updateProperties(view, props)
    }

    /**
     * 改结构：先删、再插。
     * indicesToRemove 必须**从大到小**执行，否则删掉前面一个之后后面的下标全错位（RN 注释里专门写了这条）。
     */
    fun manageChildren(
        tag: Int,
        indicesToRemove: IntArray?,
        viewsToAdd: List<ViewAtIndex>?,
        tagsToDelete: IntArray?
    ) {
        val viewToManage = tagsToViews[tag] as? android.view.ViewGroup ?: return

        indicesToRemove?.sortedDescending()?.forEach { index ->
            if (index >= 0 && index < viewToManage.childCount) viewToManage.removeViewAt(index)
        }

        viewsToAdd?.forEach { viewAtIndex ->
            val child = tagsToViews[viewAtIndex.viewTag] ?: return@forEach
            val index = viewAtIndex.index.coerceIn(0, viewToManage.childCount)
            viewToManage.addView(child, index)
        }

        tagsToDelete?.forEach { tagsToViews.remove(it) }
    }

    /**
     * 把 Yoga 算出来的 frame 写进真实视图。
     *
     * 两个细节：
     *   1. 先 measure(EXACTLY) 再 layout：有些控件假设 measure 一定在 layout 之前发生
     *   2. 这里不做任何布局计算，x/y/w/h 全是 Yoga 给的
     */
    fun updateLayout(parentTag: Int, tag: Int, x: Int, y: Int, width: Int, height: Int) {
        val view = tagsToViews[tag] ?: return
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(x, y, x + width, y + height)
        view.invalidate()
    }

    fun resolveView(tag: Int): View? = tagsToViews[tag]

    fun isRootTag(tag: Int): Boolean = rootTags.contains(tag)
}