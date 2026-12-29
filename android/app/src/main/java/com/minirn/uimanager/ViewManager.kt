package com.minirn.uimanager

import android.view.View

/**
 * 对应 RN 的 com.facebook.react.uimanager.ViewManager
 *
 * 一个 ViewManager 管一种组件，负责三件事：
 *   1. 起名字（"RCTView" / "RCTText"），JS 的 createView 就按这个名字找过来
 *   2. 造视图（createViewInstance）
 *   3. 把 props 灌进视图（updateProperties）
 *
 * 简化点：RN 用泛型 <T extends View, C extends ReactShadowNode> 把类型锁死；
 * 这里去掉泛型，各 Manager 自己在 updateProperties 里做一次 cast，
 * 代码少一层尖括号，更容易顺着读。
 */
abstract class ViewManager {

    /** 组件名，对应 RN 的 REACT_CLASS / getName() */
    abstract fun getName(): String

    /** 建真实视图（由 NativeViewHierarchyManager 在 UI 线程调用） */
    abstract fun createViewInstance(): View

    /** 建对应的影子节点（由 UIImplementation 在 JS 批次里调用） */
    abstract fun createShadowNodeInstance(): ReactShadowNodeImpl

    /** 把一份 props 应用到视图上，对应 RN 的 updateProperties */
    abstract fun updateProperties(view: View, props: ReactStylesDiffMap?)
}

/**
 * 对应 RN 的 com.facebook.react.uimanager.ViewManagerRegistry
 * 组件名 -> ViewManager 的查找表。JS 传来的 className 就在这里被解析成某个 Manager。
 */
class ViewManagerRegistry(managers: List<ViewManager>) {

    private val byName = HashMap<String, ViewManager>()

    init {
        for (manager in managers) byName[manager.getName()] = manager
    }

    fun get(className: String): ViewManager =
        byName[className] ?: throw IllegalArgumentException("不支持的组件类型: $className")
}