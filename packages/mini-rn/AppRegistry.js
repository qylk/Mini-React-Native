/**
 * AppRegistry.js —— 对应 RN 的 Libraries/ReactNative/AppRegistry.js
 *
 * RN 的启动流程：
 *   1. bundle 求值 -> AppRegistry.registerComponent(appKey, () => App)
 *   2. Native 通过桥调用 AppRegistry.runApplication(appKey, { rootTag })
 *   3. runApplication 用 rootTag 建 Fiber 根，渲染 <App />
 *
 * 第 2 步在 RN 里是 Native 侧的 ReactRootView 发起的：
 *   catalystInstance.callFunction("AppRegistry", "runApplication", args)
 * 我们也一样（见 CatalystInstanceImpl.callFunction + ReactInstanceManager）。
 */
import React from 'react';
import { render } from './ReactNative';
import { log } from './MessageQueue';

const registry = {};

export function registerComponent(appKey, provider) {
  registry[appKey] = provider;
  log('[mini-rn] registered app: ' + appKey);
}

export function runApplication(appKey, appParameters) {
  const provider = registry[appKey];
  if (!provider) {
    throw new Error('[mini-rn] 没有注册名为 ' + appKey + ' 的应用');
  }
  const rootTag = (appParameters && appParameters.rootTag) || 1;
  log('[mini-rn] runApplication ' + appKey + ' rootTag=' + rootTag);
  return render(React.createElement(provider()), rootTag);
}

export default { registerComponent, runApplication };