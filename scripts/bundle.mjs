/**
 * 把 app/index.js 打成单文件 bundle（模拟 RN 的 Metro 打包）
 * 产物：android/app/src/main/assets/index.android.bundle.js
 * 宿主启动时读这个 assets 里的文件丢给 Hermes 执行。
 */
import * as esbuild from 'esbuild';
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const outfile = path.join(root, 'android/app/src/main/assets/index.android.bundle.js');

fs.mkdirSync(path.dirname(outfile), { recursive: true });

// 引擎 polyfill 必须排在任何模块之前（scheduler 模块加载时就会检查 setTimeout）
const polyfills = fs.readFileSync(path.join(root, 'packages/mini-rn/polyfills.js'), 'utf8');

const result = await esbuild.build({
  entryPoints: [path.join(root, 'app/index.js')],
  bundle: true,
  outfile,
  format: 'iife',
  platform: 'browser',
  target: ['es2017'],
  jsx: 'automatic',
  define: {
    'process.env.NODE_ENV': '"production"',
    global: 'globalThis',
  },
  loader: { '.js': 'jsx', '.png': 'dataurl' },
  banner: { js: '/* MiniRN bundle - built by scripts/bundle.mjs */\n' + polyfills },
  metafile: true,
  logLevel: 'warning',
});

const size = fs.statSync(outfile).size;
console.log(`bundle 完成: ${path.relative(root, outfile)}  ${(size / 1024).toFixed(1)} KB`);
console.log('参与打包的模块数:', Object.keys(result.metafile.inputs).length);