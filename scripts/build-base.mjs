/**
 * 只打基础包 —— 不碰 app，不看业务的依赖。
 *
 * 入口就是下面这张白名单：从这几个包出发，esbuild 自己算出它们的闭包，
 * 闭包里有谁，基础包里就有谁。业务代码将来引用哪些基础模块，
 * 都只能落在这些 id 上。
 *
 * 产物：
 *   android/app/src/main/assets/loader.android.bundle.js   基础包（随 APK 下发，只打一次）
 *   build/base.manifest.json                              这次打进去的模块清单（留档，排查用）
 *
 * 用法：
 *   node scripts/build-base.mjs
 *   node scripts/build-base.mjs --minify
 */
import fs from 'node:fs';
import path from 'node:path';
import {
  root, BASE_ASSET, BASE_ENTRIES, MANIFEST, kb, requireIdsOf, resolveEntries,
  collectClosure, wrapModule, MODULE_RUNTIME, writeAsset,
} from './lib/module-pack.mjs';

const minify = process.argv.includes('--minify');
const APP_REGISTRY_ID = 'packages/mini-rn/AppRegistry.js';

/* ------------------------------------------------------------------ *
 * 第一步：从白名单入口算闭包（扫图 → 逐模块转 CJS → 按产物重算集合）
 * ------------------------------------------------------------------ */
const { entryIds, modules, codeById } = await collectClosure(resolveEntries(BASE_ENTRIES), {
  outdir: 'build/base-modules',
  minify,
  pluginName: 'mini-rn-build-base',
});

/* ------------------------------------------------------------------ *
 * 第二步：拼包
 * ------------------------------------------------------------------ */
if (!modules.includes(APP_REGISTRY_ID)) {
  throw new Error(`基础包里没有 ${APP_REGISTRY_ID}，宿主的启动脚本拿不到 AppRegistry`);
}

const polyfills = fs.readFileSync(path.join(root, 'packages/mini-rn/polyfills.js'), 'utf8');
const baseCode =
  `/* MiniRN 公共依赖包 —— built by scripts/build-base.mjs */\n` +
  `/* 入口：${BASE_ENTRIES.join(' / ')} */\n` +
  polyfills + '\n' +
  MODULE_RUNTIME +
  modules.map((id) => wrapModule(id, codeById.get(id))).join('') +
  // 宿主的启动脚本按全局名调 AppRegistry.runApplication，这里让它在这一步就绪
  `globalThis.AppRegistry = metroRequire(${JSON.stringify(APP_REGISTRY_ID)});\n`;

/* 自检：包内每个 require 都必须能在包内找到 */
const external = requireIdsOf(baseCode).filter((id) => !modules.includes(id));
if (external.length) throw new Error('基础包自洽性检查失败，缺这些模块：\n' + external.join('\n'));

/* ------------------------------------------------------------------ *
 * 写盘（manifest 只是留档，业务包的构建不依赖它）
 * ------------------------------------------------------------------ */
const outfile = writeAsset(BASE_ASSET, baseCode);
fs.mkdirSync(path.dirname(MANIFEST), { recursive: true });
fs.writeFileSync(MANIFEST, JSON.stringify({
  builtAt: new Date().toISOString(),
  entries: entryIds,
  modules,
}, null, 2) + '\n');

console.log(`基础包完成${minify ? '（已压缩）' : ''}`);
console.log(`  ${BASE_ASSET}  ${kb(fs.statSync(outfile).size)} KB  ${modules.length} 个模块`);
console.log('  build/base.manifest.json  这次打进基础包的模块清单（留档）');
console.log('  入口：' + entryIds.join(', '));
