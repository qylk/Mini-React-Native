/**
 * MessageQueue.js —— 对应 RN 的 Libraries/BatchedBridge/MessageQueue.js
 *
 * 桥只有两件事：
 *   JS  -> Native：把 module/method/args 攒成一批，最后整包刷出去
 *                   （RN 里是 enqueueNativeCall + flushedQueue）
 *   Native -> JS：Native 主动调用某个 JS 模块的方法
 *                   （RN 里是 __fbBatchedBridge.callFunctionReturnFlushedQueue）
 *
 * 简化点：RN 会把 module/method 换成数字 id 再序列化，我们直接传字符串；
 * 消息体是 JSON 字符串（RN 用 JSON，新架构 JSI 才省掉这一步）。
 */

const nativeFlushQueueImmediate = globalThis.nativeFlushQueueImmediate; // Native 注入
const nativeLog = globalThis.__fbLog; // Native 注入

if (typeof nativeFlushQueueImmediate !== 'function') {
  throw new Error(
    '[mini-rn] 找不到 Native 注入的 nativeFlushQueueImmediate，说明 bundle 不是被宿主加载的'
  );
}

let queue = [];
let batchId = 0;

/** 对应 RN 的 enqueueNativeCall：登记一次「JS 调 Native」 */
export function enqueueNativeCall(module, method, args) {
  queue.push([module, method, args]);
}

/** 对应 RN 的 flushedQueue：把攒下的调用一次性发给 Native */
export function flushedQueue() {
  if (queue.length === 0) return;
  const calls = queue;
  queue = [];
  nativeFlushQueueImmediate(JSON.stringify({ batchId: ++batchId, calls }));
}

export function log(...args) {
  const text = args.map((a) => (typeof a === 'string' ? a : JSON.stringify(a))).join(' ');
  if (typeof nativeLog === 'function') nativeLog(text);
  else console.log(text);
}