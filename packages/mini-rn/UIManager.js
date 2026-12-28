/**
 * UIManager.js —— 对应 RN 的 Libraries/ReactNative/UIManager.js
 *
 * 整个 UI 树的所有改动，最后只有三个方法会过桥，签名和 RN 完全一致：
 *   createView(tag, className, rootTag, props)
 *   updateView(tag, className, props)
 *   manageChildren(tag, moveFrom, moveTo, addChildTags, addAtIndices, removeAt)
 *
 * 注意它们都不直接跨线程，只是往 MessageQueue 里塞一条调用；
 * React 一次 commit 结束（renderer 的 resetAfterCommit）才整批刷出去 —— 批量更新就从这来。
 */
import { enqueueNativeCall } from './MessageQueue';

export const UIManager = {
  createView(tag, className, rootTag, props) {
    enqueueNativeCall('UIManager', 'createView', [tag, className, rootTag, props]);
  },

  updateView(tag, className, props) {
    enqueueNativeCall('UIManager', 'updateView', [tag, className, props]);
  },

  /**
   * moveFrom/moveTo：调换顺序（我们暂不支持，传空数组）
   * addChildTags/addAtIndices：把子节点插到指定下标
   * removeAtIndices：按索引删除（Native 侧会降序执行）
   */
  manageChildren(tag, moveFrom, moveTo, addChildTags, addAtIndices, removeAtIndices) {
    const noop =
      moveFrom.length === 0 &&
      moveTo.length === 0 &&
      addChildTags.length === 0 &&
      removeAtIndices.length === 0;
    if (noop) return;
    enqueueNativeCall('UIManager', 'manageChildren', [
      tag,
      moveFrom,
      moveTo,
      addChildTags,
      addAtIndices,
      removeAtIndices,
    ]);
  },
};

export default UIManager;