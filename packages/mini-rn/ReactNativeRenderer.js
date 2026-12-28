/**
 * ReactNativeRenderer.js —— 对应 RN 的 Libraries/Renderer/implementations/ReactNativeRenderer
 *
 * RN 的渲染器 = react-reconciler + 一份 HostConfig。
 * HostConfig 是 React 唯一认识的"平台插座"：React 每完成一次提交，
 * 就通过这里的钩子告诉我们"新增了哪个节点 / 哪个属性变了 / 子节点换位置了"，
 * 我们把它翻译成 UIManager 的三个方法（RN 里这层叫 ReactNativeAttributePayload）。
 *
 * 关键对齐点：style 在这一层就被拍平进 props（RN 也是这么做的），
 * 所以过桥之后 Native 看到的是 { flex: 1, backgroundColor: '#3B6BFF' } 这样的平铺键值，
 * 而不是嵌套的 style 对象。
 */
import ReactReconciler from 'react-reconciler';
import { UIManager } from './UIManager';
import StyleSheet from './StyleSheet';
import { flushedQueue } from './MessageQueue';

const EMPTY_CONTEXT = {};

/** tag 由 JS 分配：1 是 Native 创建的根视图，JS 从 2 开始（和 RN 一样） */
let nextReactTag = 2;
export function allocateTag() {
  return nextReactTag++;
}

/** tag -> host 节点（JS 侧的"影子"），事件回来时靠它找到回调 */
const nodes = new Map();

/** 当前渲染的根 tag（RN 的渲染器也是从 render(element, rootTag) 里拿到的） */
let currentRootTag = 1;
export function getHostNode(tag) {
  return nodes.get(tag);
}

/**
 * 对应 RN 的 ReactNativeAttributePayload.create：
 * 拍平 style、丢掉函数（onTouchEnd 这类只能留在 JS 里）、丢掉 null。
 */
function createPayload(props) {
  const payload = {};
  const style = StyleSheet.flatten(props && props.style);
  for (const key in style) {
    const value = style[key];
    if (value !== undefined && value !== null) payload[key] = value;
  }
  for (const key in props) {
    if (key === 'style' || key === 'children') continue;
    const value = props[key];
    if (typeof value === 'function' || value === undefined || value === null) continue;
    payload[key] = value;
  }
  return payload;
}

/** 对应 RN 的 ReactNativeAttributePayload.diff：只把变化过的键发给 Native */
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

/* ---------------- 改结构：三棵树必须一起改 ---------------- */

function appendChildImpl(parent, child) {
  const index = parent.children.length;
  parent.children.push(child);
  child.parent = parent;
  UIManager.manageChildren(parent.tag, [], [], [child.tag], [index], []);
}

function insertBeforeImpl(parent, child, before) {
  const index = parent.children.indexOf(before);
  parent.children.splice(index, 0, child);
  child.parent = parent;
  UIManager.manageChildren(parent.tag, [], [], [child.tag], [index], []);
}

function removeChildImpl(parent, child) {
  const index = parent.children.indexOf(child);
  if (index < 0) return;
  parent.children.splice(index, 1);
  child.parent = null;
  UIManager.manageChildren(parent.tag, [], [], [], [], [index]);
}

const hostConfig = {
  isPrimaryRenderer: true,
  supportsMutation: true,
  supportsPersistence: false,
  supportsHydration: false,
  noTimeout: -1,

  // react-reconciler 0.29 必须提供微任务调度，缺了会崩在 "ab is not a function"
  scheduleMicrotask: (cb) => {
    Promise.resolve().then(cb);
  },

  getRootHostContext: () => EMPTY_CONTEXT,
  getChildHostContext: () => EMPTY_CONTEXT,
  getPublicInstance: (instance) => instance,

  /* ---------------- 建节点 ---------------- */

  createInstance(type, props) {
    const tag = allocateTag();
    const node = { tag, type, props, children: [], parent: null };
    nodes.set(tag, node);
    // 初始属性随 createView 一起过去（RN 的 createView 也带 initialProps）
    UIManager.createView(tag, type, currentRootTag, createPayload(props));
    return node;
  },

  createTextInstance(text) {
    // 我们的 <Text> 在组件层已经拍平了，这里只是兜底（裸字符串 children）
    const tag = allocateTag();
    const node = { tag, type: 'RCTText', props: { text: String(text) }, children: [], parent: null };
    nodes.set(tag, node);
    UIManager.createView(tag, 'RCTText', currentRootTag, { text: String(text) });
    return node;
  },

  finalizeInitialChildren: () => false,
  shouldSetTextContent: () => false,

  /* ---------------- 改结构 ---------------- */

  appendInitialChild: appendChildImpl,
  appendChild: appendChildImpl,
  appendChildToContainer: appendChildImpl,
  insertBefore: insertBeforeImpl,
  insertInContainerBefore: insertBeforeImpl,
  removeChild: removeChildImpl,
  removeChildFromContainer: removeChildImpl,

  /* ---------------- 改属性 ---------------- */

  prepareUpdate(node, _type, oldProps, newProps) {
    // 事件回调这类 JS 专有 props 只留在 JS 的 host 节点上，永远不过桥
    node.props = newProps;
    return diffPayload(oldProps, newProps);
  },

  commitUpdate(node, updatePayload, _type, _oldProps, _newProps) {
    if (updatePayload) UIManager.updateView(node.tag, node.type, updatePayload);
  },

  commitTextUpdate(node, _oldText, newText) {
    node.props = { ...node.props, text: newText };
    UIManager.updateView(node.tag, node.type, { text: String(newText) });
  },

  /* ---------------- 提交 ---------------- */

  prepareForCommit: () => null,
  // 一次 commit 的所有命令在这里整包过桥 —— 这就是"批量"发生的地方
  resetAfterCommit: () => flushedQueue(),

  clearContainer(container) {
    const count = container.children.length;
    if (count === 0) return;
    container.children.length = 0;
    UIManager.manageChildren(container.tag, [], [], [], [], [...Array(count).keys()]);
  },

  detachDeletedInstance(node) {
    nodes.delete(node.tag);
  },

  hideInstance() {},
  unhideInstance() {},
  hideTextInstance() {},
  unhideTextInstance() {},
  getCurrentEventPriority: () => 2, // DefaultEventPriority
};

const reconciler = ReactReconciler(hostConfig);

/** 根容器：rootTag 是 Native 已经建好的根视图编号 */
export function createRootContainer(rootTag) {
  const container = { tag: rootTag, type: 'RCTRootView', props: {}, children: [], parent: null };
  nodes.set(rootTag, container);
  return container;
}

export function render(element, container) {
  currentRootTag = container.tag;
  const fiberRoot = reconciler.createContainer(
    container,
    0, // LegacyRoot：同步渲染，和 RN 老架构一致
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