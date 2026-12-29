/**
 * ReactNative.js —— 对应 RN 的 Libraries/Renderer/shims/ReactNative.js
 *
 * 对外只暴露 render(element, rootTag)，AppRegistry 就是调它。
 * 新架构下这里换成 Fabric 的实现（RN 里也是 shims/ReactFabric）。
 */
import { createRootContainer, render as renderWithReconciler } from './ReactFabric';

export function render(element, rootTag) {
  const container = createRootContainer(rootTag);
  return renderWithReconciler(element, container);
}

export default { render };
