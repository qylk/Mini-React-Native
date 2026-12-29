package com.minirn.uimanager

import android.util.Log
import android.view.View

/**
 * 对应 RN 的 com.facebook.react.uimanager.UIViewOperationQueue
 *
 * 这是一个"待执行的视图操作"队列：
 *   算影子树的时候，只往队列里塞 CreateViewOperation / UpdatePropertiesOperation /
 *   ManageChildrenOperation / UpdateLayoutOperation，一个 View 都不碰；
 *   批次结束时 dispatchViewUpdates() 才按顺序全跑一遍。
 *
 * 这就是 RN 里"JS 线程改数据、UI 线程改视图"的分界线。
 */
class UIViewOperationQueue(private val nativeViewHierarchyManager: NativeViewHierarchyManager) {

    companion object {
        const val TAG = "MiniRN"
        const val LOG_OPS = true
    }

    private val operations = ArrayList<UIOperation>()

    /** 每个操作都是可执行的一小步 */
    interface UIOperation {
        fun execute()
    }

    fun addRootView(tag: Int, rootView: View) {
        nativeViewHierarchyManager.addRootView(tag, rootView)
    }

    fun enqueueCreateView(className: String, viewReactTag: Int, initialProps: ReactStylesDiffMap?) {
        operations.add(CreateViewOperation(className, viewReactTag, initialProps))
    }

    fun enqueueUpdateProperties(reactTag: Int, className: String, props: ReactStylesDiffMap) {
        operations.add(UpdatePropertiesOperation(reactTag, className, props))
    }

    fun enqueueManageChildren(
        reactTag: Int,
        indicesToRemove: IntArray?,
        viewsToAdd: List<ViewAtIndex>?,
        tagsToDelete: IntArray?
    ) {
        operations.add(ManageChildrenOperation(reactTag, indicesToRemove, viewsToAdd, tagsToDelete))
    }

    fun enqueueUpdateLayout(parentTag: Int, reactTag: Int, x: Int, y: Int, width: Int, height: Int) {
        operations.add(UpdateLayoutOperation(parentTag, reactTag, x, y, width, height))
    }

    fun isEmpty(): Boolean = operations.isEmpty()

    /** 对应 RN 的 dispatchViewUpdates：一次性执行完，清空队列 */
    fun dispatchViewUpdates(batchId: Int) {
        if (operations.isEmpty()) return
        if (LOG_OPS) Log.i(TAG, "   dispatchViewUpdates(batchId=$batchId)：${operations.size} 个视图操作")
        for (operation in operations) {
            try {
                operation.execute()
            } catch (t: Throwable) {
                Log.e(TAG, "视图操作失败: ${operation.javaClass.simpleName}", t)
            }
        }
        operations.clear()
    }

    /* ---------------- 四种操作 ---------------- */

    private inner class CreateViewOperation(
        private val className: String,
        private val viewReactTag: Int,
        private val initialProps: ReactStylesDiffMap?
    ) : UIOperation {
        override fun execute() {
            nativeViewHierarchyManager.createView(viewReactTag, className, initialProps)
            if (LOG_OPS) Log.i(TAG, "     + createView(tag=$viewReactTag, className=$className)")
        }
    }

    private inner class UpdatePropertiesOperation(
        private val reactTag: Int,
        private val className: String,
        private val props: ReactStylesDiffMap
    ) : UIOperation {
        override fun execute() {
            nativeViewHierarchyManager.updateProperties(reactTag, props)
            if (LOG_OPS) Log.i(TAG, "     ~ updateProperties(tag=$reactTag, className=$className)")
        }
    }

    private inner class ManageChildrenOperation(
        private val reactTag: Int,
        private val indicesToRemove: IntArray?,
        private val viewsToAdd: List<ViewAtIndex>?,
        private val tagsToDelete: IntArray?
    ) : UIOperation {
        override fun execute() {
            nativeViewHierarchyManager.manageChildren(reactTag, indicesToRemove, viewsToAdd, tagsToDelete)
            if (LOG_OPS) {
                Log.i(
                    TAG,
                    "     ± manageChildren(tag=$reactTag, remove=${indicesToRemove?.toList()}, " +
                        "add=${viewsToAdd?.map { "${it.viewTag}@${it.index}" }})"
                )
            }
        }
    }

    private inner class UpdateLayoutOperation(
        private val parentTag: Int,
        private val reactTag: Int,
        private val x: Int,
        private val y: Int,
        private val width: Int,
        private val height: Int
    ) : UIOperation {
        override fun execute() {
            nativeViewHierarchyManager.updateLayout(parentTag, reactTag, x, y, width, height)
            if (LOG_OPS) {
                Log.i(TAG, "     > updateLayout(tag=$reactTag, frame=($x,$y,${width}x$height))")
            }
        }
    }
}