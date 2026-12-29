/**
 * ReactFabric.js —— 对应 RN 的 Libraries/Renderer/implementations/ReactFabric-prod.js
 *
 * RN 的渲染器 = react-reconciler + 一份 HostConfig。新架构（Fabric）的 HostConfig
 * 和 Paper 最大的差别在这里：
 *
 *   Paper：  createView / updateView / manageChildren -> 攒成一批 JSON 过桥
 *   Fabric： createNode / cloneNodeWithNewProps / appendChild -> 直接调 JSI 对象进 C++
 *
 * 语法上的差别只有一句：**所有调用都是同步的**，返回值就是 C++ 里的 ShadowNode 包装。
 * 真正的"批量"发生在 C++ 侧：一次 commit 结束调一次 completeRoot，C++ 才布局 + 挂载。
 *
 * 另外这里的 style 还是和 RN 一样，在 JS 侧就拍平成 props 的平铺键值
 * （RN 里叫 ReactNativeAttributePayload），所以 C++ 拿到的直接是 { flex, backgroundColor }。
 */
import ReactReconciler from 'react-reconciler';
import StyleSheet from './StyleSheet';
import { getFabricUIManager } from './ReactNativePrivateInterface';
import { registerNode, unregisterNode } from './ReactFabricEventEmitter';

const EMPTY_CONTEXT = {};

/** tag 由 JS 分配：1 是 Native 的 Surface 容器，JS 从 2 开始（和 RN 一样） */
let nextReactTag = 2;

/** 对应 RN 的 ReactNativeAttributePayload.create */
function createPayload(props) {
  const payload = {};
  const style = StyleSheet.flatten(props && props.style);
  for (const key in style) {
    const value = style[key];
    if (value !== undefined && value !== null) payload[key] = value;
  }
  for (const key in props) {
    // children / style 不走 props；函数（onTouchEnd）只留在 JS 侧
    if (key === 'style' || key === 'children') continue;
    const value = props[key];
    if (typeof value === 'function' || value === undefined || value === null) continue;
    payload[key] = value;
  }
  return payload;
}

/** 对应 RN 的 ReactNativeAttributePayload.diff：只下发变化的键 */
function diffPayload(oldProps, newProps) {
  const prev = createPayload(oldProps);
  const next = createPayload(newProps);
  let diff = null;
  for (const key in next) {
    if (prev[key] !== next[key]) {
      if (!diff) diff = {};
      diff[key] = next[key];
    }
  }
  for (const key in prev) {
    if (!(key in next)) {
      if (!diff) diff = {};
      diff[key] = null;
    }
  }
  return diff;
}

const hostConfig = {
  isPrimaryRenderer: true,
  supportsMutation: true,
  supportsPersistence: false,
  supportsHydration: false,
  noTimeout: -1,

  scheduleMicrotask: (cb) => {
    Promise.resolve().then(cb);
  },

  getRootHostContext: () => EMPTY_CONTEXT,
  getChildHostContext: () => EMPTY_CONTEXT,
  getPublicInstance: (instance) => instance,

  /* ---------------- 建节点：直接落到 C++ 的 ShadowNode ---------------- */

  createInstance(type, props) {
    const tag = nextReactTag++;
    const node = getFabricUIManager().createNode(tag, type, createPayload(props), null);
    const instance = { tag, type, props, node, parent: null };
    registerNode(instance);
    return instance;
  },

  createTextInstance(text) {
    // <Text> 在组件层已经把子节点拍平成 text 属性了，这里只是兜底裸字符串
    const tag = nextReactTag++;
    const props = { text: String(text) };
    const node = getFabricUIManager().createNode(tag, 'RCTText', props, null);
    const instance = { tag, type: 'RCTText', props, node, parent: null };
    registerNode(instance);
    return instance;
  },

  finalizeInitialChildren: () => false,
  shouldSetTextContent: () => false,

  /* ---------------- 改结构：也是直接改 C++ 的 ShadowNode ---------------- */

  appendInitialChild(parentInstance, child) {
    getFabricUIManager().appendChild(parentInstance.node, child.node);
    child.parent = parentInstance;
  },

  appendChild(parentInstance, child) {
    getFabricUIManager().appendChild(parentInstance.node, child.node);
    child.parent = parentInstance;
  },

  insertBefore(parentInstance, child, beforeChild) {
    getFabricUIManager().insertBefore(parentInstance.node, child.node, beforeChild.node);
    child.parent = parentInstance;
  },

  removeChild(parentInstance, child) {
    getFabricUIManager().removeChild(parentInstance.node, child.node);
    child.parent = null;
  },

  /* ---------------- 容器（Surface） ---------------- */

  appendChildToContainer(container, child) {
    container.child = child;
    child.parent = container;
  },

  insertInContainerBefore(container, child, beforeChild) {
    container.child = child;
    child.parent = container;
  },

  removeChildFromContainer(container, child) {
    if (container.child === child) container.child = null;
    child.parent = null;
  },

  clearContainer(container) {
    container.child = null;
  },

  /* ---------------- 改属性 ---------------- */

  prepareUpdate(_instance, _type, oldProps, newProps) {
    return diffPayload(oldProps, newProps);
  },

  commitUpdate(instance, updatePayload, _type, _oldProps, newProps) {
    instance.props = newProps;
    if (!updatePayload) return;
    // 不可变节点：C++ 返回 clone 后的新节点（子节点沿用旧的）
    instance.node = getFabricUIManager().cloneNodeWithNewProps(instance.node, updatePayload);
  },

  commitTextUpdate(instance, _oldText, newText) {
    instance.props = { ...instance.props, text: String(newText) };
    instance.node = getFabricUIManager().cloneNodeWithNewProps(instance.node, {
      text: String(newText),
    });
  },

  /* ---------------- 提交 ---------------- */

  prepareForCommit: () => null,

  /**
   * 一次 render 结束 —— 这就是 Fabric 的 commit 点。
   * 对应 RN 里 ReactFabric 的 commitRoot：把根节点交给 C++，C++ 做 Yoga 布局 + diff + 挂载。
   */
  resetAfterCommit(container) {
    if (container.child) {
      getFabricUIManager().completeRoot(container.tag, container.child.node);
    }
  },

  detachDeletedInstance(instance) {
    unregisterNode(instance.tag);
  },

  hideInstance() {},
  unhideInstance() {},
  hideTextInstance() {},
  unhideTextInstance() {},
  getCurrentEventPriority: () => 2, // DefaultEventPriority
};

const reconciler = ReactReconciler(hostConfig);

/** 根容器：rootTag 是 Native 侧 Surface 的编号（固定 1），JS 只记一个 child 指针 */
export function createRootContainer(rootTag) {
  return { tag: rootTag, type: 'RCTSurfaceRoot', child: null, parent: null };
}

export function render(element, container) {
  const fiberRoot = reconciler.createContainer(
    container,
    0, // LegacyRoot：同步渲染
    null,
    false,
    null,
    'mini-rn',
    () => {},
    null
  );
  reconciler.updateContainer(element, fiberRoot, null, null);
  return fiberRoot;
}