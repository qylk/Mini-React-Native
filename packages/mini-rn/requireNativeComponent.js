/**
 * requireNativeComponent.js —— 对应 RN 的 Libraries/ReactNative/requireNativeComponent.js
 *
 * RN 里 View / Text 这些"原生组件"都是这个名字生成的：
 *   const View = requireNativeComponent('RCTView');
 * 它返回的组件只是个壳，真正干活的是渲染器 HostConfig 里 type === 'RCTView' 那条路径。
 */
import React from 'react';

export function requireNativeComponent(viewName) {
  const component = (props) => React.createElement(viewName, props);
  component.displayName = viewName;
  component.nativeComponentName = viewName;
  return component;
}