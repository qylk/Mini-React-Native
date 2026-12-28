/**
 * 不启动模拟器，直接在 Node 里跑打包好的 bundle —— 用来看 JS 侧到底发出了什么命令。
 *
 * 用法：node scripts/preview-js.mjs
 * 作用：喂一个假的 Native（只打印 nativeFlushQueueImmediate 收到的批次），
 *      于是整条 React -> HostConfig -> UIManager -> MessageQueue 的链路都能在桌面上观察。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const bundlePath = path.join(root, 'android/app/src/main/assets/index.android.bundle.js');

if (!fs.existsSync(bundlePath)) {
  console.error('还没有 bundle，先执行：node scripts/bundle.mjs');
  process.exit(1);
}

/* ---------------- 假的 Native ---------------- */
// 注意：bundle 里的 polyfills 会把 console.log 接到 __fbLog 上，
// 所以这里必须用"打包前"的真实 console，否则 __fbLog -> console.log -> __fbLog 会无限递归
const nodeLog = console.log.bind(console);
globalThis.__fbLog = (s) => nodeLog('[native] ' + s);

globalThis.nativeFlushQueueImmediate = (json) => {
  const { batchId, calls } = JSON.parse(json);
  console.log(`\n=== batch ${batchId}：${calls.length} 次调用过桥 ===`);
  for (const [module, method, args] of calls) {
    console.log(`  ${module}.${method}(${args.map((a) => JSON.stringify(a)).join(', ')})`);
  }
};

/* ---------------- 执行 bundle ---------------- */
new Function(fs.readFileSync(bundlePath, 'utf8'))();

/* ---------------- 模拟 Native 调 AppRegistry.runApplication ---------------- */
console.log('\n--- Native 调 AppRegistry.runApplication("MiniRNApp", {rootTag:1}) ---');
globalThis.__fbBatchedBridge.callFunctionReturnFlushedQueue(
  'AppRegistry',
  'runApplication',
  JSON.stringify(['MiniRNApp', { rootTag: 1 }])
);