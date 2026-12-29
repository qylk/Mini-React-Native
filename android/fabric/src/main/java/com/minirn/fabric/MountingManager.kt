package com.minirn.fabric

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import com.minirn.uimanager.ReactStylesDiffMap
import com.minirn.uimanager.ViewManagerRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * 对应 RN 的 com.facebook.react.fabric.mounting.MountingManager（含 SurfaceMountingManager）。
 *
 * 它只干一件事：把 C++ 算出来的 MountingTransaction 落到真实 View 上。
 * 注意它必须跑在 UI 线程 —— C++ 在 JS 线程 commit，跨线程投递到主线程执行。
 */
class MountingManager(private val viewManagerRegistry: ViewManagerRegistry) {

    companion object {
        const val TAG = "MiniRN.Fabric"
        const val ROOT_TAG = 1
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** surfaceId -> 根视图 */
    private val surfaces = HashMap<Int, ReactSurfaceView>()

    /** reactTag -> 真实 View；根视图的 tag 固定是 1（和 RN 一致） */
    private val tagToView = HashMap<Int, View>()

    fun registerSurface(surfaceId: Int, rootView: ReactSurfaceView) {
        surfaces[surfaceId] = rootView
        rootView.id = ROOT_TAG
        tagToView[ROOT_TAG] = rootView
    }

    fun unregisterSurface(surfaceId: Int) {
        surfaces.remove(surfaceId)
        tagToView.remove(ROOT_TAG)
    }

    /**
     * C++ 在 JS 线程调用，投递到主线程执行。
     * 对应 RN 里的 FabricMountingManager 通过 JNI 回调 Java 的 MountingManager。
     */
    fun enqueueMountingTransaction(json: String) {
        mainHandler.post { applyTransaction(json) }
    }

    /** 对应 RN 的 MountingManager::mount / SurfaceMountingManager 里逐个执行 mutation */
    fun applyTransaction(json: String) {
        try {
            val transaction = JSONObject(json)
            val mutations = transaction.optJSONArray("mutations") ?: JSONArray()
            for (i in 0 until mutations.length()) {
                applyMutation(mutations.getJSONObject(i))
            }
        } catch (t: Throwable) {
            Log.e(TAG, "应用挂载事务失败: $json", t)
        }
    }

    private fun applyMutation(mutation: JSONObject) {
        when (mutation.getString("op")) {
            "create" -> {
                val tag = mutation.getInt("tag")
                val name = mutation.getString("name")
                val manager = viewManagerRegistry.get(name)
                val view = manager.createViewInstance()
                view.id = tag
                manager.updateProperties(view, ReactStylesDiffMap(mutation.optJSONObject("props") ?: JSONObject()))
                tagToView[tag] = view
            }
            "insert" -> {
                val parent = tagToView[mutation.getInt("parent")] as? ViewGroup
                val child = tagToView[mutation.getInt("child")]
                if (parent != null && child != null) {
                    // 同一个子 View 可能要换位置：先摘下来，否则 addView 会抛 "already has a parent"
                    (child.parent as? ViewGroup)?.removeView(child)
                    val index = mutation.optInt("index", -1)
                    if (index < 0 || index > parent.childCount) {
                        parent.addView(child)
                    } else {
                        parent.addView(child, index)
                    }
                }
            }
            "remove" -> {
                val parent = tagToView[mutation.getInt("parent")] as? ViewGroup
                val child = tagToView[mutation.getInt("child")]
                if (parent != null && child != null) {
                    parent.removeView(child)
                }
            }
            "props" -> {
                val tag = mutation.getInt("tag")
                val view = tagToView[tag] ?: return
                val manager = viewManagerRegistry.get(mutation.getString("name"))
                manager.updateProperties(view, ReactStylesDiffMap(mutation.optJSONObject("props") ?: JSONObject()))
            }
            "layout" -> {
                val view = tagToView[mutation.getInt("tag")] ?: return
                val frame = mutation.getJSONArray("frame")
                val x = frame.getDouble(0).toInt()
                val y = frame.getDouble(1).toInt()
                val width = frame.getDouble(2).toInt()
                val height = frame.getDouble(3).toInt()
                // 和 RN 的 updateLayout 一样：先 measure(EXACTLY) 再 layout
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                )
                view.layout(x, y, x + width, y + height)
            }
            "delete" -> {
                val tag = mutation.getInt("tag")
                val view = tagToView.remove(tag) ?: return
                (view.parent as? ViewGroup)?.removeView(view)
            }
        }
    }

    /**
     * 触摸命中最深的、带 tag 的子 View —— 对应 RN 的 TouchTargetHelper。
     * 返回命中的 reactTag。
     */
    fun findTargetTagForTouch(x: Float, y: Float): Int {
        val root = tagToView[ROOT_TAG] ?: return 0
        return findDeepestTag(root, x, y) ?: 0
    }

    private fun findDeepestTag(view: View, x: Float, y: Float): Int? {
        if (view !is ViewGroup) {
            return if (view.visibility == View.VISIBLE) view.id.takeIf { it > 0 } else null
        }
        val bounds = Rect()
        view.getHitRect(bounds)
        if (!bounds.contains(x.toInt(), y.toInt())) return null

        // 从后往前：后添加的 View 画在上面，优先命中
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            val hit = findDeepestTag(child, x, y)
            if (hit != null) return hit
        }
        return view.id.takeIf { it > 0 }
    }
}
