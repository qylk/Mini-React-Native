package com.minirn.uimanager

/**
 * 对应 RN 的 com.facebook.react.uimanager.ShadowNodeRegistry
 *
 * 影子节点的中央登记处：tag -> 节点，另外记住有哪些根节点。
 * 布局时就是"遍历所有根，各自算一遍"。
 */
class ShadowNodeRegistry {

    private val nodes = LinkedHashMap<Int, ReactShadowNodeImpl>()
    private val rootTags = ArrayList<Int>()

    fun addNode(node: ReactShadowNodeImpl) {
        nodes[node.reactTag] = node
    }

    fun addRootNode(node: ReactShadowNodeImpl) {
        nodes[node.reactTag] = node
        rootTags.add(node.reactTag)
    }

    fun getNode(tag: Int): ReactShadowNodeImpl? = nodes[tag]

    fun removeNode(tag: Int) {
        nodes.remove(tag)
        rootTags.remove(tag)
    }

    fun getRootTags(): List<Int> = rootTags
}