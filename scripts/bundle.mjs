/**
 * 默认打包：只打业务包，不携带基础包里的任何代码。
 *
 * 基础包（react / react-reconciler / scheduler / mini-rn）随 APK 下发，只打一次；
 * 之后业务侧只打这个包。哪些模块归基础包，由 `BASE_ENTRIES` 那张白名单当场算出来
 * （和 scripts/build-base.mjs 用的是同一个 collectClosure），
 * 不读基础包的构建产物 —— 业务包的构建不依赖 build/ 里有没有东西。
 *
 * 用法：
 *   node scripts/bundle.mjs            # 不压缩
 *   node scripts/bundle.mjs --minify   # 压缩
 */
import fs from 'node:fs';
import path from 'node:path';
import {
  root, BASE_ASSET, BIZ_ASSET, BASE_ENTRIES, kb, requireIdsOf, resolveEntries,
  collectClosure, scanModuleGraph, convertModulesToCjs, wrapModule, writeAsset,
} from './lib/module-pack.mjs';

const ENTRY = 'app/index.js';
const minify = process.argv.includes('--minify');

/* ------------------------------------------------------------------ *
 * 第零步：按白名单算出基础包的模块集合 —— 这些业务包一个都不要
 * ------------------------------------------------------------------ */
const { modules: baseModuleList } = await collectClosure(resolveEntries(BASE_ENTRIES), {
  outdir: 'build/base-closure',
  pluginName: 'mini-rn-base-closure',
});
const baseModules = new Set(baseModuleList);

/* ------------------------------------------------------------------ *
 * 第一步：扫业务入口的模块图（只看业务用到什么）
 * ------------------------------------------------------------------ */
const allModules = await scanModuleGraph([path.join(root, ENTRY)], 'build/business-graph');

/* ------------------------------------------------------------------ *
 * 第二步：每个模块单独转成 CJS，跨模块引用替换成 moduleId
 * ------------------------------------------------------------------ */
const codeById = await convertModulesToCjs(allModules, {
  outdir: 'build/business-modules',
  minify,
  pluginName: 'mini-rn-bundle-business',
});

/* ------------------------------------------------------------------ *
 * 第三步：从入口走一遍；碰到基础包的模块就停（它的依赖由基础包自己保证）
 * ------------------------------------------------------------------ */
const bizIds = new Set();
const queue = [ENTRY];
while (queue.length) {
  const id = queue.shift();
  if (bizIds.has(id) || baseModules.has(id)) continue;
  const code = codeById.get(id);
  if (code == null) throw new Error(`模块 ${id} 被引用了，但既不在基础包闭包里、也没打进业务图`);
  bizIds.add(id);
  for (const dep of requireIdsOf(code)) queue.push(dep);
}
const modules = [...bizIds].sort();

/* ------------------------------------------------------------------ *
 * 第四步：拼业务包
 * ------------------------------------------------------------------ */
const bizCode =
  `/* MiniRN 业务包 —— built by scripts/bundle.mjs */\n` +
  `if (typeof metroRequire !== 'function') {\n` +
  `  throw new Error('业务包必须先加载公共依赖包（${BASE_ASSET}）');\n` +
  `}\n` +
  modules.map((id) => wrapModule(id, codeById.get(id))).join('') +
  `metroRequire(${JSON.stringify(ENTRY)});\n`;

/* ------------------------------------------------------------------ *
 * 第五步：自检
 *   1) 不得与基础包重复定义同一个 id
 *   2) 每个 require 的目标要么在业务包里，要么在基础包的模块集合里
 * ------------------------------------------------------------------ */
const duplicate = modules.filter((id) => baseModules.has(id));
if (duplicate.length) {
  throw new Error('业务包里出现了基础包的模块（应该只在 require 里留 id）：\n' + duplicate.join('\n'));
}

const unknown = requireIdsOf(bizCode).filter((id) => !bizIds.has(id) && !baseModules.has(id));
if (unknown.length) {
  throw new Error(
    '这些模块既不在基础包里、也没打进业务包（要么补进基础包白名单，要么装成业务依赖）：\n' +
    unknown.join('\n')
  );
}

/* ------------------------------------------------------------------ *
 * 写盘
 * ------------------------------------------------------------------ */
const outfile = writeAsset(BIZ_ASSET, bizCode);
console.log(`业务包完成${minify ? '（已压缩）' : ''}  ${kb(fs.statSync(outfile).size)} KB  ${modules.length} 个模块`);
console.log(`  基础包（白名单 ${BASE_ENTRIES.join(' / ')}）：${baseModules.size} 个模块，归它；业务包不含其中任何一个`);
console.log('  业务模块：' + modules.join(', '));
