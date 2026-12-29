// 对应 RN 的 react/renderer/uimanager/UIManagerBinding.h
//
// RN 里 FabricUIManager 通过 Binding 把一组方法挂到 JS 的 global.nativeFabricUIManager 上，
// ReactFabric（reconciler 的 HostConfig）就调这些方法。
// 官方实现是 JSI HostObject + 属性陷阱；这里直接把方法挂成普通函数对象，行为一样、代码少一半。
#pragma once

namespace facebook {
namespace jsi {
class Runtime;
} // namespace jsi
} // namespace facebook

namespace facebook::react {

class Scheduler;

/**
 * 在 JS global 上安装 nativeFabricUIManager。
 *
 * ReactFabric 会用到的方法（与官方同名同参）：
 *   createNode(tag, viewName, props, instanceHandle) -> node
 *   cloneNodeWithNewProps(node, props) -> node
 *   cloneNodeWithNewChildren(node) -> node
 *   cloneNodeWithNewChildrenAndProps(node, props) -> node
 *   appendChild(parentNode, childNode)
 *   completeRoot(surfaceId, rootNode)
 */
void installFabricUIManagerBinding(jsi::Runtime& runtime, Scheduler& scheduler);

} // namespace facebook::react