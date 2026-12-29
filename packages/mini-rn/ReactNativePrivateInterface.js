/**
 * ReactNativePrivateInterface.js —— 对应 RN 的 Libraries/ReactNative/ReactNativePrivateInterface.js
 *
 * 这个模块在 RN 里的作用是「把 C++ 注入到 JS global 上的那批私有对象转出去」，
 * 其中最重要的就是 nativeFabricUIManager —— 它是 UIManagerBinding 装到 global 上的
 * JSI 对象，方法直接进 C++（不是桥，不走 JSON）。
 *
 * 这里也做同一件事，只是顺手做了个存在性检查，方便定位"bundle 被老宿主加载了"这类问题。
 */

export function getFabricUIManager() {
  const uiManager = globalThis.nativeFabricUIManager;
  if (!uiManager) {
    throw new Error(
      '[mini-rn] 找不到 nativeFabricUIManager：bundle 不是被 Fabric 宿主加载的'
    );
  }
  return uiManager;
}