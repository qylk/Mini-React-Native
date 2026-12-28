/**
 * ReactNative.js —— 对应 RN 的 Libraries/Renderer/shims/ReactNative.js
 *
 * 对外只暴露一个 render(element, rootTag)，AppRegistry 就是调它。
 */
import { createRootContainer, render as renderWithReconciler } from './ReactNativeRenderer';

/** 把 React 元素挂到 Native 已经创建好的根视图上 */
export function render(element, rootTag) {
  const container = createRootContainer(rootTag);
  return renderWithReconciler(element, container);
}

export default { render };