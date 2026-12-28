/**
 * mini-rn —— 一个从零实现的 React Native 简化框架（JS 侧入口）
 *
 * 对外 API 与 RN 同名同形状：AppRegistry / StyleSheet / View / Text / UIManager。
 * 文件名也尽量对齐 RN 的 Libraries/ 目录：
 *   MessageQueue        ≈ Libraries/BatchedBridge/MessageQueue
 *   ReactNativeRenderer ≈ Libraries/Renderer/implementations/ReactNativeRenderer
 *   ReactNative         ≈ Libraries/Renderer/shims/ReactNative
 *   UIManager           ≈ Libraries/ReactNative/UIManager
 *   RCTEventEmitter     ≈ NativeModule "RCTEventEmitter" 的 JS 侧
 */
export { default as AppRegistry } from './AppRegistry';
export { default as StyleSheet } from './StyleSheet';
export { View } from './components/View';
export { Text } from './components/Text';
export { UIManager } from './UIManager';
export { requireNativeComponent } from './requireNativeComponent';
export { RCTEventEmitter } from './RCTEventEmitter';

import AppRegistry from './AppRegistry';
import { RCTEventEmitter } from './RCTEventEmitter';
import { flushedQueue } from './MessageQueue';

/** 能被 Native 调用的 JS 模块表（RN 里是 messageQueue 的 module registry） */
const JS_MODULES = { AppRegistry, RCTEventEmitter };

/**
 * Native -> JS 的唯一入口，名字和 RN 完全一致：
 *   __fbBatchedBridge.callFunctionReturnFlushedQueue(module, method, args)
 * 语义也一样：调用完顺手把 JS 攒下的命令刷回 Native。
 */
globalThis.__fbBatchedBridge = {
  callFunctionReturnFlushedQueue(moduleName, methodName, argsJson) {
    const module = JS_MODULES[moduleName];
    if (!module) throw new Error('[mini-rn] 未知的 JS 模块: ' + moduleName);
    const fn = module[methodName];
    if (typeof fn !== 'function') {
      throw new Error('[mini-rn] 模块 ' + moduleName + ' 没有方法 ' + methodName);
    }
    const args = argsJson ? JSON.parse(argsJson) : [];
    const result = fn.apply(module, args);
    flushedQueue();
    return result;
  },
};