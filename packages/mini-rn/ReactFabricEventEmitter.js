/**
 * ReactFabricEventEmitter.js —— 对应 RN 的 ReactFabricEventEmitter
 *
 * 新架构下事件是「反着走」的：
 *   手指 -> ReactSurfaceView.dispatchTouchEvent -> MountingManager.findTargetTagForTouch
 *        -> C++ Scheduler::dispatchEvent -> JS 的 __fabricDispatchEvent(tag, eventName, payload)
 *
 * 这一层负责最后一步：按 tag 找到 JS 里的 host 实例，取出 props 上的 onTouchEnd 之类回调，
 * 并从命中的节点往上冒泡（简化：只冒泡到第一个处理者，和 RN 的 React 事件系统结果等价）。
 */
const nodes = new Map();

export function registerNode(instance) {
  nodes.set(instance.tag, instance);
}

export function unregisterNode(tag) {
  nodes.delete(tag);
}

export function getNode(tag) {
  return nodes.get(tag);
}

/** topTouchEnd -> onTouchEnd（和 RN 的「事件名 → props 名」映射一致） */
function propNameForEvent(eventName) {
  const base = eventName.startsWith('top') ? eventName.slice(3) : eventName;
  return 'on' + base.charAt(0).toUpperCase() + base.slice(1);
}

globalThis.__fabricDispatchEvent = function (tag, eventName, payloadJson) {
  const propName = propNameForEvent(eventName);
  const params = payloadJson ? JSON.parse(payloadJson) : {};

  let node = nodes.get(tag);
  while (node) {
    const handler = node.props && node.props[propName];
    if (typeof handler === 'function') {
      handler({ ...params, type: eventName, target: tag, currentTarget: node.tag });
      return;
    }
    node = node.parent;
  }
};