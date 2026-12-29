package com.minirn.uimanager

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.minirn.ReactRootView
import com.minirn.bridge.NativeModule
import org.json.JSONArray
import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.uimanager.UIManagerModule
 *
 * 这是 JS 侧 UIManager 在原生这边的落点，方法名和参数顺序与 RN 完全一致：
 *   createView(int tag, String className, int rootViewTag, ReadableMap props)
 *   updateView(int tag, String className, ReadableMap props)
 *   manageChildren(int viewTag, int[] moveFrom, int[] moveTo,
 *                  int[] addChildTags, int[] addAtIndices, int[] removeFrom)
 *
 * RN 靠 @ReactMethod 注解把方法暴露给 JS，这里用一个 when 显式分发。
 */
class UIManagerModule(
    private val uiImplementation: UIImplementation,
    private val rootView: ReactRootView
) : NativeModule {

    companion object {
        const val NAME = "UIManager"
        const val TAG = "MiniRN"
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 每批一个编号，RN 的 batchId 就是这么来的 */
    private var batchId = 0

    override fun getName(): String = NAME

    /** JS 侧的调用入口：UIManager.createView(...) 最终走到这里 */
    override fun invoke(method: String, args: JSONArray) {
        when (method) {
            "createView" -> createView(
                args.getInt(0),
                args.getString(1),
                args.optInt(2, rootView.id),
                ReactStylesDiffMap(args.optJSONObject(3) ?: JSONObject())
            )

            "updateView" -> updateView(
                args.getInt(0),
                args.getString(1),
                ReactStylesDiffMap(args.optJSONObject(2) ?: JSONObject())
            )

            "manageChildren" -> manageChildren(
                args.getInt(0),
                toIntArray(args.optJSONArray(1)),
                toIntArray(args.optJSONArray(2)),
                toIntArray(args.optJSONArray(3)),
                toIntArray(args.optJSONArray(4)),
                toIntArray(args.optJSONArray(5))
            )

            else -> Log.w(TAG, "UIManagerModule 没有方法 $method")
        }
    }

    /* ---------------- 和 RN 同名的方法 ---------------- */

    /** 把 Native 建好的根视图登记进 UIManager，返回它的 tag（RN: addRootView） */
    fun addRootView(): Int {
        val tag = rootView.id
        uiImplementation.registerRootView(rootView, tag)
        return tag
    }

    fun createView(tag: Int, className: String, rootViewTag: Int, props: ReactStylesDiffMap) {
        uiImplementation.createView(tag, className, rootViewTag, props)
    }

    fun updateView(tag: Int, className: String, props: ReactStylesDiffMap) {
        uiImplementation.updateView(tag, className, props)
    }

    fun manageChildren(
        viewTag: Int,
        moveFrom: IntArray?,
        moveTo: IntArray?,
        addChildTags: IntArray?,
        addAtIndices: IntArray?,
        removeFrom: IntArray?
    ) {
        uiImplementation.manageChildren(viewTag, moveFrom, moveTo, addChildTags, addAtIndices, removeFrom)
    }

    /** 根视图尺寸变化（对应 RN 的 ReactRootView 通知 UIManager 重新布局） */
    fun updateRootView(tag: Int, width: Int, height: Int) {
        uiImplementation.updateRootView(tag, width, height)
        // 尺寸变了要马上重算一次；用 post 避免在 onSizeChanged 里递归布局
        mainHandler.post { onBatchComplete() }
    }

    /**
     * 对应 RN 的 onBatchComplete：
     * 一批 JS 调用处理完，才是算布局、改视图的时机 —— 这是"批量"的另一半。
     */
    fun onBatchComplete() {
        val id = batchId++
        uiImplementation.dispatchViewUpdates(id)
    }

    private fun toIntArray(array: JSONArray?): IntArray? {
        if (array == null || array.length() == 0) return null
        val out = IntArray(array.length())
        for (i in 0 until array.length()) out[i] = array.getInt(i)
        return out
    }
}