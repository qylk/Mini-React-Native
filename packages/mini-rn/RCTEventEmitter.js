/**
 * RCTEventEmitter.js —— 对应 RN 的 NativeModule "RCTEventEmitter"（JS 侧）
 *
 * Native 侧通过桥调用 receiveEvent(targetTag, eventName, params)，
 * 这是 RN 反向通道的唯一入口，签名也一致。
 *
 * 事件名用的是 RN 的"冒泡事件名"：topTouchStart / topTouchEnd / topTouchCancel，
 * 映射到组件的 onTouchStart / onTouchEnd / onTouchCancel。
 */
import { getHostNode } from './ReactNativeRenderer';

function propNameForEvent(eventName) {
  const base = eventName.startsWith('top') ? eventName.slice(3) : eventName;
  return 'on' + base.charAt(0).toUpperCase() + base.slice(1);
}

export const RCTEventEmitter = {
  receiveEvent(targetTag, eventName, params) {
    const propName = propNameForEvent(eventName);
    let node = getHostNode(targetTag);
    // 简化版冒泡：从命中的节点往上找第一个处理者
    while (node) {
      const handler = node.props && node.props[propName];
      if (typeof handler === 'function') {
        handler({
          ...params,
          type: eventName,
          target: targetTag,
          currentTarget: node.tag,
        });
        return;
      }
      node = node.parent;
    }
  },
};

export default RCTEventEmitter;