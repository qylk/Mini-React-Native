package com.minirn.uimanager

/**
 * 对应 RN 的 com.facebook.react.uimanager.ViewAtIndex
 * manageChildren 里"把哪个子视图放到第几个位置"。
 */
class ViewAtIndex(val viewTag: Int, val index: Int)