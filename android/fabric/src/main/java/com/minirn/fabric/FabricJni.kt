package com.minirn.fabric

/**
 * JNI 门面 —— 对应 RN 的 com.facebook.react.fabric.FabricJni。
 *
 * 一个入口管住 C++ 那侧的全部能力：
 *   nativeCreateRuntime            → new jsi::Runtime（QuickJS）
 *   nativeSetPixelRatio            → 布局用的 density（dp → px）
 *   nativeSetMountingManager       → 把 Java 的 MountingManager 交给 C++（对应 RN 的 FabricMountingManager）
 *   nativeStartSurface             → Scheduler::startSurface（给约束、建容器 ShadowNode）
 *   nativeUpdateSurfaceConstraints → 屏幕尺寸变化，重新布局
 *   nativeDispatchEvent            → 触摸事件进 C++ 的 EventDispatcher
 *   nativeEvaluate                 → 跑 JS（bundle / 入口脚本）
 */
object FabricJni {

    init {
        System.loadLibrary("fabricjni")
    }

    external fun nativeCreateRuntime(): Long

    external fun nativeDestroyRuntime(handle: Long)

    external fun nativeSetPixelRatio(handle: Long, density: Float)

    external fun nativeSetMountingManager(handle: Long, mountingManager: MountingManager)

    external fun nativeStartSurface(handle: Long, surfaceId: Int, width: Float, height: Float)

    external fun nativeUpdateSurfaceConstraints(handle: Long, surfaceId: Int, width: Float, height: Float)

    external fun nativeDispatchEvent(handle: Long, tag: Int, eventName: String, x: Float, y: Float)

    /** 执行一段 JS，返回结果字符串（undefined 时返回空串） */
    external fun nativeEvaluate(handle: Long, code: String, sourceURL: String): String
}
