/**
 * 打 JSBundle 的公共部分：扫模块图、逐模块转 CJS、模块表封装、自检工具。
 *
 * build-base.mjs（基础包）和 bundle.mjs（业务包）都从这里取，
 * 两边唯一的差别是「入口是谁」和「哪些模块归自己」：
 *   基础包 = 白名单入口的闭包，全部归自己；
 *   业务包 = app 入口的闭包，减去基础包闭包里的 id。
 *
 * 「基础包闭包」两边都是拿同一张白名单当场算（见 collectClosure），
 * 所以业务包的构建不依赖基础包的构建产物 —— 基础包只在发包机 / 发版时打一次，
 * 之后业务侧单独构建业务包，不需要 build/ 里存着任何东西。
 */
import * as esbuild from 'esbuild';
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

export const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
export const assetsDir = path.join(root, 'android/app/src/main/assets');
export const BASE_ASSET = 'loader.android.bundle.js';
export const BIZ_ASSET = 'index.android.bundle.js';
export const MANIFEST = path.join(root, 'build/base.manifest.json');

/**
 * 基础包入口（白名单）—— 唯一决定「什么算基础包」的地方。
 * 想加公共库就往这里加一行；加了之后业务包里就不能再引同名模块。
 */
export const BASE_ENTRIES = [
  'react',
  'react/jsx-runtime',
  'mini-rn', // 框架本体：会带出 react-reconciler / scheduler
];

const nodeRequire = createRequire(import.meta.url);

/** 白名单里的裸模块名 → 绝对路径（mini-rn 是 file: 依赖，符号链接） */
export function resolveEntries(names = BASE_ENTRIES) {
  return names.map((name) => {
    try {
      return nodeRequire.resolve(name);
    } catch {
      throw new Error(`基础包入口 ${name} 找不到，是不是没装这个依赖？`);
    }
  });
}

/** 按路径生成 moduleId —— 两个包必须用同一套规则，否则跨包 require 对不上 */
export const moduleIdOf = (absPath) => path.relative(root, absPath).split(path.sep).join('/');

/** 产物里出现过的 require 目标（去重、保序） */
export const requireIdsOf = (code) => [
  ...new Set([...code.matchAll(/require\("([^"]+)"\)/g)].map((m) => m[1])),
];

export const kb = (bytes) => (bytes / 1024).toFixed(1);

const sharedOptions = {
  bundle: true,
  write: false,
  metafile: true,
  platform: 'browser',
  target: ['es2017'],
  jsx: 'automatic',
  absWorkingDir: root,
  treeShaking: false,
  logLevel: 'silent',
  loader: { '.js': 'jsx', '.png': 'dataurl' },
  define: {
    'process.env.NODE_ENV': '"production"',
    global: 'globalThis',
  },
};

/* ------------------------------------------------------------------ *
 * 第一步：扫模块图
 * ------------------------------------------------------------------ */
export async function scanModuleGraph(entryPoints, graphOutdir) {
  const build = await esbuild.build({
    ...sharedOptions,
    entryPoints,
    outdir: graphOutdir, // 多入口必须给输出目录（write: false，不会落盘）
    format: 'esm',
  });
  return Object.keys(build.metafile.inputs).map((p) => moduleIdOf(path.resolve(root, p))).sort();
}

/* ------------------------------------------------------------------ *
 * 第二步：逐模块转 CJS，跨模块引用替换成 moduleId
 *   把每个模块都当 entry，把 import 的一切标成 external，path 写成目标 id。
 *   于是 esbuild 只做语法转换，require 的字符串自然就是 moduleId。
 * ------------------------------------------------------------------ */
function createResolver(allModules) {
  const idByRealPath = new Map(allModules.map((id) => [fs.realpathSync(path.join(root, id)), id]));

  const asKnownModule = (candidate) => {
    for (const c of [candidate, candidate + '.js', candidate + '.jsx', candidate + '.json',
      path.join(candidate, 'index.js'), path.join(candidate, 'index.jsx')]) {
      let real;
      try {
        real = fs.realpathSync(c);
        if (!fs.statSync(real).isFile()) continue;
      } catch {
        continue;
      }
      const id = idByRealPath.get(real);
      if (id) return id;
    }
    return null;
  };

  const asKnownPackage = (pkgDir) => {
    const direct = asKnownModule(pkgDir);
    if (direct) return direct;
    let pkg;
    try {
      pkg = JSON.parse(fs.readFileSync(path.join(pkgDir, 'package.json'), 'utf8'));
    } catch {
      return null;
    }
    for (const field of ['browser', 'module', 'main']) {
      const value = pkg[field];
      if (typeof value === 'string') {
        const hit = asKnownModule(path.join(pkgDir, value));
        if (hit) return hit;
      }
    }
    return null;
  };

  // 只在第一步扫出来的模块集里找 —— 找不到就让构建失败，不靠猜
  return (importerPath, spec) => {
    const importerDir = path.dirname(importerPath);
    if (spec.startsWith('./') || spec.startsWith('../') || path.isAbsolute(spec)) {
      return asKnownModule(path.resolve(importerDir, spec));
    }
    const parts = spec.split('/');
    const pkgName = spec.startsWith('@') ? parts.slice(0, 2).join('/') : parts[0];
    const subPath = spec.slice(pkgName.length + 1);

    let dir = importerDir;
    while (true) {
      const pkgDir = path.join(dir, 'node_modules', pkgName);
      const hit = subPath ? asKnownModule(path.join(pkgDir, subPath)) : asKnownPackage(pkgDir);
      if (hit) return hit;
      const parent = path.dirname(dir);
      if (parent === dir) break;
      dir = parent;
    }
    return null;
  };
}

/** 返回 Map<moduleId, 转成 CJS 后的代码> */
export async function convertModulesToCjs(allModules, { outdir, minify = false, pluginName }) {
  const resolveToKnownModule = createResolver(allModules);
  const toExternalId = {
    name: pluginName,
    setup(build) {
      build.onResolve({ filter: /.*/ }, (args) => {
        if (args.kind === 'entry-point') return null;
        const id = resolveToKnownModule(path.resolve(root, args.importer), args.path);
        if (!id) return { errors: [{ text: `解析不到模块 "${args.path}"（来自 ${args.importer}）` }] };
        return { path: id, external: true };
      });
    },
  };

  const build = await esbuild.build({
    ...sharedOptions,
    entryPoints: allModules.map((id) => path.join(root, id)),
    outdir,
    format: 'cjs',
    minify,
    plugins: [toExternalId],
  });

  const codeById = new Map();
  const outAbs = path.join(root, outdir);
  for (const file of build.outputFiles) {
    if (!file.path.endsWith('.js')) continue;
    codeById.set(moduleIdOf(path.relative(outAbs, file.path)), file.text);
  }
  const missing = allModules.filter((id) => !codeById.has(id));
  if (missing.length) throw new Error('这些模块没拿到转换结果：\n' + missing.join('\n'));
  return codeById;
}

/* ------------------------------------------------------------------ *
 * 闭包：从一组入口出发，以最终产物里真实出现的 require 为准
 *   基础包和业务包都用这一个函数，保证"什么算基础包"只有一个判据。
 * ------------------------------------------------------------------ */
export async function collectClosure(entryPaths, { outdir, minify = false, pluginName }) {
  const allModules = await scanModuleGraph(entryPaths, `${outdir}-graph`);
  const codeById = await convertModulesToCjs(allModules, { outdir, minify, pluginName });

  const entryIds = entryPaths.map((p) => moduleIdOf(fs.realpathSync(p)));
  const live = new Set();
  const queue = [...entryIds];
  while (queue.length) {
    const id = queue.shift();
    if (live.has(id)) continue;
    const code = codeById.get(id);
    if (code == null) throw new Error(`模块 ${id} 被引用了，但没打进图里`);
    live.add(id);
    for (const dep of requireIdsOf(code)) if (!live.has(dep)) queue.push(dep);
  }

  return { entryIds, modules: [...live].sort(), codeById };
}

/* ------------------------------------------------------------------ *
 * 模块表：两个包共用同一个注册表（靠 globalThis 传递）
 * ------------------------------------------------------------------ */
export const MODULE_RUNTIME = `var __modules = {};
function define(factory, moduleId, dependencyMap) {
  if (__modules[moduleId] != null) return;
  __modules[moduleId] = { factory: factory, dependencyMap: dependencyMap, isInitialized: false, publicModule: { exports: {} } };
}
function metroRequire(moduleId) {
  var module = __modules[moduleId];
  if (module == null) throw new Error('模块未注册: "' + moduleId + '" —— 它应该在被先加载的 bundle 里');
  if (module.isInitialized) return module.publicModule.exports;
  module.isInitialized = true;
  module.factory(module.publicModule, module.publicModule.exports, metroRequire);
  return module.publicModule.exports;
}
// 注册表挂在全局上：后加载的包靠这两个名字找到同一张模块表
globalThis.define = define;
globalThis.metroRequire = metroRequire;
`;

export function wrapModule(id, rawCode) {
  // packages/mini-rn 是 "type": "module"，esbuild 会按 Node 的 ESM 语义生成
  // __toESM(require(x), 1)（default = 整个命名空间）。统一回到 Metro 的语义。
  const code = rawCode.replace(/__toESM\(require\(("[^"]+")\), 1\)/g, '__toESM(require($1))');
  return `define(function (module, exports, require) {\n${code}\n}, ${JSON.stringify(id)}, ${JSON.stringify(requireIdsOf(code))});\n`;
}

export function writeAsset(fileName, content) {
  fs.mkdirSync(assetsDir, { recursive: true });
  const outfile = path.join(assetsDir, fileName);
  fs.writeFileSync(outfile, content);
  return outfile;
}
