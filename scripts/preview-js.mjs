/**
 * 不启动模拟器，直接在 Node 里跑打包好的 bundle —— 用来看 JS 侧到底调了 C++ 什么。
 *
 * 用法：node scripts/preview-js.mjs
 * 作用：用一个"假的 nativeFabricUIManager"接住 ReactFabric 的调用，
 *      于是 React -> HostConfig -> nativeFabricUIManager -> completeRoot 这条链路
 *      能在桌面上整条观察（在真机上，这些调用会通过 JSI 进 C++）。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const assetsDir = path.join(root, 'android/app/src/main/assets');

// 和宿主的加载顺序保持一致：先基础包（loader），再业务包（index）。
// 基础包不存在时也能跑 —— 那是"未拆包"的旧产物形态。
const assetNames = ['loader.android.bundle.js', 'index.android.bundle.js']
  .filter((name) => fs.existsSync(path.join(assetsDir, name)));

if (!assetNames.includes('index.android.bundle.js')) {
  console.error('还没有业务包，先执行：npm run js');
  process.exit(1);
}

/* ---------------- 假 Native 的日志口 ---------------- */
// bundle 里的 polyfills 会把 console.log 接到 __fbLog 上（真实宿主里它写 logcat），
// 这里用打包前的原始 console 转一下，否则 __fbLog 不存在会把日志吞掉
const nodeLog = console.log.bind(console);
globalThis.__fbLog = (message) => nodeLog('[js] ' + message);

/* ---------------- 假的 nativeFabricUIManager ---------------- */
const indent = (n) => '  '.repeat(n);

function printTree(node, depth) {
  const props = JSON.stringify(node.props || {});
  console.log(`${indent(depth)}#${node.tag} ${node.viewName} ${props}`);
  for (const child of node.children || []) printTree(child, depth + 1);
}

globalThis.nativeFabricUIManager = {
  createNode(tag, viewName, props) {
    console.log(`createNode(#${tag}, "${viewName}", ${JSON.stringify(props)})`);
    return { tag, viewName, props: props || {}, children: [] };
  },
  cloneNodeWithNewProps(node, patch) {
    console.log(`cloneNodeWithNewProps(#${node.tag}, ${JSON.stringify(patch)})`);
    return { ...node, props: { ...node.props, ...patch } };
  },
  cloneNodeWithNewChildren(node) {
    console.log(`cloneNodeWithNewChildren(#${node.tag})`);
    return { ...node, children: [] };
  },
  cloneNodeWithNewChildrenAndProps(node, patch) {
    console.log(`cloneNodeWithNewChildrenAndProps(#${node.tag}, ${JSON.stringify(patch)})`);
    return { ...node, props: { ...node.props, ...patch }, children: [] };
  },
  appendChild(parent, child) {
    console.log(`appendChild(#${parent.tag} ← #${child.tag})`);
    parent.children = parent.children || [];
    parent.children.push(child);
  },
  insertBefore(parent, child, before) {
    console.log(`insertBefore(#${parent.tag} ← #${child.tag} before #${before.tag})`);
    parent.children = (parent.children || []).filter((c) => c.tag !== child.tag);
    const index = parent.children.findIndex((c) => c.tag === before.tag);
    parent.children.splice(index < 0 ? parent.children.length : index, 0, child);
  },
  removeChild(parent, child) {
    console.log(`removeChild(#${parent.tag} - #${child.tag})`);
    parent.children = (parent.children || []).filter((c) => c.tag !== child.tag);
  },
  completeRoot(surfaceId, rootNode) {
    console.log(`\ncompleteRoot(surfaceId=${surfaceId})，这次提交的树：`);
    printTree(rootNode, 1);
  },
};

/* ---------------- 按宿主顺序执行 bundle ---------------- */
for (const name of assetNames) {
  console.log(`--- 执行 ${name} ---`);
  new Function(fs.readFileSync(path.join(assetsDir, name), 'utf8'))();
}

/* ---------------- 模拟 Native 调 AppRegistry.runApplication ---------------- */
console.log('\n--- Native 调 AppRegistry.runApplication("MiniRNApp", {rootTag:1}) ---');
globalThis.AppRegistry.runApplication('MiniRNApp', { rootTag: 1 });