/**
 * StyleSheet.js —— 对应 RN 的 StyleSheet
 *
 * RN 里 StyleSheet.create 其实几乎什么都不做（开发模式下 freeze 一下），
 * 真正的「样式解析 / 展开 / 归一化」发生在 JS 侧提交给 UIManager 之前，
 * 以及 Native 侧把样式映射成 Yoga 的 Style + 平台视图属性的时候。
 *
 * 这里也一样：create 只是登记，flatten 负责把 [style, [style], style] 这种嵌套数组拍平。
 */

const registry = new Map();
let nextId = 1;

function create(styles) {
  const result = {};
  for (const key in styles) {
    const sheet = { ...styles[key], __sheetId: nextId++ };
    registry.set(sheet.__sheetId, key);
    result[key] = sheet;
  }
  return result;
}

/**
 * RN 的 style 允许是对象，也允许是 [a, b && c, [d]] 这样的数组，后面的覆盖前面的。
 * 这里做同样的展开。
 */
function flatten(style) {
  if (!style) return {};
  if (Array.isArray(style)) {
    const out = {};
    for (const item of style) {
      Object.assign(out, flatten(item));
    }
    return out;
  }
  return style;
}

/** 只保留可以被 Native 理解的样式键，并丢掉 undefined */
function normalize(style) {
  const flat = flatten(style);
  const out = {};
  for (const key in flat) {
    if (key === '__sheetId') continue;
    const v = flat[key];
    if (v === undefined || v === null) continue;
    out[key] = v;
  }
  return out;
}

export default { create, flatten, normalize };