/**
 * components/Text.js —— 对应 RN 的 Libraries/Text/Text.js + TextNativeComponent.js
 *
 * RN 的文本比较特殊：原生文本节点只接受"一整段文本"，
 * 所以 RN 在 shadow node 里把 <Text> 的子节点拍平成一条 AttributedString。
 * 我们简化成在组件层就拍平成字符串，作为 text 属性发给 'RCTText'。
 */
import React from 'react';
import { requireNativeComponent } from '../requireNativeComponent';

const TextNativeComponent = requireNativeComponent('RCTText');

function flattenText(children) {
  let out = '';
  const walk = (node) => {
    if (node === null || node === undefined || typeof node === 'boolean') return;
    if (Array.isArray(node)) {
      node.forEach(walk);
      return;
    }
    if (typeof node === 'string' || typeof node === 'number') {
      out += String(node);
      return;
    }
    if (node && node.props) walk(node.props.children); // 嵌套的 <Text>
  };
  walk(children);
  return out;
}

export function Text({ children, ...rest }) {
  return React.createElement(TextNativeComponent, { ...rest, text: flattenText(children) });
}

export default Text;