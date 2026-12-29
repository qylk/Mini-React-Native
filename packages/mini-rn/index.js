/**
 * mini-rn —— 一个从零实现的 React Native 简化框架（Fabric / 新架构版，JS 侧入口）
 *
 * 对外 API 与 RN 同名同形状：AppRegistry / StyleSheet / View / Text。
 * 文件名也尽量对齐 RN 的 Libraries/ 目录：
 *   ReactFabric                  ≈ Libraries/Renderer/implementations/ReactFabric
 *   ReactNative                  ≈ Libraries/Renderer/shims/ReactNative
 *   ReactNativePrivateInterface  ≈ Libraries/ReactNative/ReactNativePrivateInterface
 *   ReactFabricEventEmitter      ≈ ReactFabricEventEmitter
 *   StyleSheet                   ≈ Libraries/StyleSheet/StyleSheet
 *
 * 和 Paper 版的差别：没有 MessageQueue、没有 UIManager、没有 __fbBatchedBridge ——
 * JS 直接调 C++（JSI），提交点是 completeRoot。
 */
export { default as AppRegistry } from './AppRegistry';
export { default as StyleSheet } from './StyleSheet';
export { View } from './components/View';
export { Text } from './components/Text';
export { requireNativeComponent } from './requireNativeComponent';
