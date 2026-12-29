/**
 * AppRegistry.js —— 对应 RN 的 Libraries/ReactNative/AppRegistry.js
 *
 * 启动流程（新架构）：
 *   1. bundle 求值 -> registerComponent(appKey, () => App)
 *   2. Native（ReactHost）建好 Surface 后，直接在 JS 里执行
 *      AppRegistry.runApplication(appKey, { rootTag })
 *   3. runApplication 建 Fiber 根 -> 渲染 <App /> -> HostConfig 一路调 nativeFabricUIManager
 *      -> commit 结束调 completeRoot，C++ 才布局 + 挂载
 */
import React from 'react';
import { render } from './ReactNative';

const registry = {};

function log(message) {
  console.log('[mini-rn] ' + message);
}

export function registerComponent(appKey, provider) {
  registry[appKey] = provider;
  log('registered app: ' + appKey);
}

export function runApplication(appKey, appParameters) {
  const provider = registry[appKey];
  if (!provider) {
    throw new Error('[mini-rn] 没有注册名为 ' + appKey + ' 的应用');
  }
  const rootTag = (appParameters && appParameters.rootTag) || 1;
  log('runApplication ' + appKey + ' rootTag=' + rootTag);
  return render(React.createElement(provider()), rootTag);
}

const AppRegistry = { registerComponent, runApplication };

// Native 侧是用一段脚本调 AppRegistry.runApplication 的，所以要挂到 global 上
globalThis.AppRegistry = AppRegistry;

export default AppRegistry;
