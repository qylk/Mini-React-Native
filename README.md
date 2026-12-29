# MiniRN 的 JSBundle 拆包：让业务代码可以单独下发

> **先说定位**：这个项目**只是为了了解 JSBundle 拆包的原理和做法** —— 为什么能拆、按什么规则切、
> 两个包怎么在运行时接上。它是一个动手实验用的最小工程，**不是可用的框架**，也没打算对齐 React Native
> 的完整能力：渲染部分被压到刚够跑起来的程度（一个色块 + 一行文字），热更新的整条链路也没做。
> 所以下面的代码、体积数字和坑，都只服务"讲清拆包"这一个目的。
>
> **也不代表这套拆包方案已经完善**：它只证明"能拆、能各自独立构建、两个包能跑通"。真要上生产，至少还缺这几块：
>
> - **基础包没有版本号，也没有契约校验**。业务包默认基础包的模块集合与 id 不变；一旦 `mini-rn` 的 import
>   关系变了、或者 react 升级了，旧业务包可能 `require` 到基础包里已不存在的 id，目前只会在运行时抛
>   "模块未注册"，没有构建期或启动期的检查。id 用路径还带来一个副作用：重命名文件就等于换 id。
> - **没有下发通道**：下载、完整性校验（hash / 签名）、失败回滚、灰度，全都没有，宿主仍从 assets 读文件。

这个仓库是一个从零实现的 React Native 简化版（Fabric / 新架构），本文只讲它里面的一件事：
**把 JS 拆成「基础包 + 业务包」** —— 基础包随 APK 下发一次就冻结，业务包可以单独打、单独更新。

拆包的动机是热更新；热更新对打包提出三条硬要求，本文按这三条顺序讲原理，配的是仓库里真实跑着的代码：

| 要求 | 为什么 | 在哪实现 |
|---|---|---|
| 模块 id 跨构建稳定 | 否则"上周的基础包 + 今天的业务包"对不上 | 用相对项目根的**路径**当 id（第 4 节） |
| 两个包能互相找到模块 | 业务包里的 `require("react")` 得命中基础包 | `define` / `metroRequire` + `globalThis`（第 2、7 节） |
| 业务包不许重复带基础包代码 | 否则体积又回去了，还会存在两份 React | 同一张白名单当场算闭包、差集排除（第 6 节） |

## 1. 为什么要拆

拆包之前是一个 iife 单包：`app/index.js` 用到的所有东西（React、react-reconciler、scheduler、mini-rn、
业务代码）被 esbuild 打成一个 `index.android.bundle.js`，放进 APK 的 assets。

问题很直接：

- **改一行业务代码，就得重新发版、重新装 APK**。bundle 是 assets 里的静态文件，APK 不更新它就不会变。
- **要热更新也只能整包下发**。而包里九成以上的字节是 react / react-reconciler / scheduler / mini-rn
  （195.1 KB / 210.1 KB）—— 这些代码在业务迭代期间几乎不动，每次都跟着下载一遍是纯浪费。
- **热更新后的首次加载要等下载**。业务包是发版后现下载的，包越大，用户第一次打开等到画面的时间越长：
  下载、读出、交给 QuickJS 解析、执行，这四步都跟字节数成正比。拆开之后，那 195 KB 的 React 运行时
  是随 APK 装在本地、启动时直接读 assets，**不进热更新的下载链路**；真正要下发的只有业务包（3.6 KB，
  minify 后 1.6 KB），下载量和解析量都降了一个量级。

| | 单包（拆包前实测） | 拆成两个包 |
|---|---|---|
| 体积 | 210.1 KB / 19 个模块 | 基础包 195.1 KB / 18 个模块 + 业务包 3.6 KB / 1 个模块 |
| `--minify` | — | 119.1 KB + 1.6 KB |
| 热更新要下载的量 | 210.1 KB | 3.6 KB（约 1/58；minify 后 1.6 KB） |
| 业务改一行 | 重打整包（210 KB） | 只重打业务包（3.6 KB） |
| 更新范围 | 全部 | 只有业务代码 |
| 谁随 APK 走 | 全部 | 只有基础包 |

注意这不是"白赚"：基础包在启动时照样要执行一次（只是从本地 assets 读，两次 `evaluateJavaScript`），
拆包不会减少冷启动的总工作量；省掉的是**热更新那一次**的下载、读取与解析。

所以目标是：**基础包跟着 APK 冻结，业务包是一个可以独立替换的小文件。**
（宿主目前仍是从 assets 读这两个文件，下发通道见第 7 节；本文讲的是打包侧的原理。）

## 2. 拆包为什么可能：模块靠 id 互相找，而不是靠"在同一份代码里"

单包之所以拆不开，是因为 iife 里模块之间是**闭包**关系：A 引用 B，靠的是"B 的函数就声明在我外层作用域里"，
不是在表里查 id。谁也不能单独搬走。

拆包的前提是把模块变成"可搬运的东西"：一张**注册表** + 一串 **id**。产物形态是这样（真实格式，简化了内容）：

```js
define(function (module, exports, require) {          // 登记一个模块，不执行
  var import_mini_rn = require("packages/mini-rn/index.js");
  // ...
}, "app/index.js", ["packages/mini-rn/index.js"]);

metroRequire("app/index.js");                          // 按 id 取，第一次取时才执行
```

三样东西，缺一不可：

| 名字 | 作用 |
|---|---|
| `define(factory, moduleId, dependencyMap)` | 把工厂函数存进表里，**只登记不执行** |
| `metroRequire(moduleId)` | 按 id 查表，首次访问才执行工厂（懒执行 + 缓存） |
| `moduleId` | 模块的唯一标识，本项目用**相对项目根的路径** |

运行时就是二十行（`scripts/lib/module-pack.mjs` 里的 `MODULE_RUNTIME`）：

```js
var __modules = {};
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
```

只要两个包**共用同一套 id 和同一张表**，一个模块住在哪个包里就无所谓了 —— 这就是拆包成立的全部理由。

## 3. 模块体是怎么来的：ESM/JSX → CJS

我们的源码是 ESM + JSX：

```js
import React, { useState } from 'react';
import { AppRegistry, View, Text } from 'mini-rn';
```

`define` 的工厂签名是 `function (module, exports, require)`，这是 CommonJS 的模块包装形状，
所以先得把每个模块翻译成 CJS。做法是**把每个模块都当成一个 entry**，把它 import 的**一切**标成 `external`，
并且把 external 的 path 直接写成目标模块的 id（`scripts/lib/module-pack.mjs`）：

```js
build.onResolve({ filter: /.*/ }, (args) => {
  if (args.kind === 'entry-point') return null;
  const id = resolveToKnownModule(path.resolve(root, args.importer), args.path);
  if (!id) return { errors: [{ text: `解析不到模块 "${args.path}"（来自 ${args.importer}）` }] };
  return { path: id, external: true };      // ← path 就是 moduleId
});
```

于是 esbuild 只负责语法转换（ESM→CJS、JSX、`process.env.NODE_ENV` 折叠），产物里的 `require` 自动带上了 id。
`app/index.js` 打出来是这样（`index.android.bundle.js` 里的真实片段）：

```js
define(function (module, exports, require) {// 这里require其实就是metroRequire
    var import_jsx_runtime = require("node_modules/react/jsx-runtime.js");
    var import_react = __toESM(require("node_modules/react/index.js"));
    var import_mini_rn = require("packages/mini-rn/index.js");
    
    function App() {
      const [backgroundColor, setBackgroundColor] = (0, import_react.useState)("#3B6BFF");
      return (0, import_jsx_runtime.jsx)(import_mini_rn.View, { ... });
    }
}, "app/index.js", ["node_modules/react/jsx-runtime.js", "node_modules/react/index.js", "packages/mini-rn/index.js"]);
metroRequire("app/index.js");
```

注意 `require("node_modules/react/index.js")` 这一句：**依赖从哪来，从编译期的静态关系变成了运行期的查表**。
只有这个形态成立，才有"这个模块可以住在另一个包里"的可能。

## 4. 切分线（一）：id 必须跨构建稳定 —— 所以用路径，不用序号

Metro 默认的 moduleId 是连续自增的 `0, 1, 2...`。单包没问题，拆包是灾难：

- 业务包在基础包**之后**单独构建，两边的计数器互不相干；
- 更致命的是**不稳定**：任何一个模块增删，后面所有 id 平移。于是"上周发出去的基础包"和
  "今天构建的业务包"里的 `require(13)` 指向的根本不是同一个东西。

所以两个包统一用**相对项目根的路径**当 id：

```
node_modules/react/index.js
node_modules/react-reconciler/cjs/react-reconciler.production.min.js
packages/mini-rn/StyleSheet.js
app/index.js
```

路径不变 → id 不变 → 基础包和业务包可以各自独立发版本。代价是 id 变长（整包体积里占几个百分点），
换来的是版本解耦。

## 5. 切分线（二）：怎么决定"哪些模块归基础包"

判据只有一处：`scripts/lib/module-pack.mjs` 里的白名单 + `collectClosure()`。

```js
export const BASE_ENTRIES = [
  'react',
  'react/jsx-runtime',
  'mini-rn',          // 框架本体，会带出 react-reconciler / scheduler
];
```

白名单是**入口**，不是清单：从这几个入口出发，esbuild 自己算闭包，闭包里有什么，基础包里就有什么。
实测 18 个模块：

| 包 | 模块数 | 怎么进来的 |
|---|---|---|
| react | 4 | 白名单入口本身（`react` + `react/jsx-runtime`） |
| react-reconciler | 2 | `mini-rn/ReactFabric.js` 里 `import ReactReconciler from 'react-reconciler'` |
| scheduler | 2 | `react-reconciler` 的产物里 `require("scheduler")` |
| mini-rn | 10 | 白名单入口本身 |

`collectClosure()` 做三件事：扫图 → 逐模块转 CJS → 从入口按产物里**真实出现的 `require`** 走一遍
（以最终产物为准，而不是以"解析到了哪些文件"为准）：

```js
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
```

**为什么不用"含 `node_modules/` 就进基础包"**：业务自己引的三方库（图表、日期、埋点）同样住在
`node_modules` 里，它们跟着业务迭代。塞进基础包，基础包就会随业务一起长胖，"基础包冻结"这件事也就没意义了。
**新增一个要全公司共享的库，才往 `BASE_ENTRIES` 里加一行。**

基础包还有一条自检：包内每个 `require` 的目标都必须能在包内找到（否则它单独执行就会"模块未注册"）。

## 6. 切分线（三）：业务包怎么排除基础包 —— 同一张白名单，不读基础包的产物

业务包的构建逻辑（`scripts/bundle.mjs`）第一步，就是拿**同一张白名单**把基础包的集合再算一遍：

```js
const { modules: baseModuleList } = await collectClosure(resolveEntries(BASE_ENTRIES), {
  outdir: 'build/base-closure',
  pluginName: 'mini-rn-base-closure',
});
const baseModules = new Set(baseModuleList);      // 这些，业务包一个都不要
```

然后从 `app/index.js` 走一遍，**碰到基础包的模块就停** —— 它的依赖由基础包自己保证，业务包不用管：

```js
const bizIds = new Set();
const queue = [ENTRY];                              // 'app/index.js'
while (queue.length) {
  const id = queue.shift();
  if (bizIds.has(id) || baseModules.has(id)) continue;   // ← 基础包的模块到此为止
  const code = codeById.get(id);
  if (code == null) throw new Error(`模块 ${id} 被引用了，但既不在基础包闭包里、也没打进业务图`);
  bizIds.add(id);
  for (const dep of requireIdsOf(code)) queue.push(dep);
}
```

打包时跑两道自检，不通过就中断：

1. 业务包里不得出现任何一个基础包的 id（重复定义 = 白打包）；
2. 业务包里每个 `require` 的目标，要么在业务包里，要么在基础包的模块集合里 —— 否则运行时必然"模块未注册"。
   这种情况要么把它加进 `BASE_ENTRIES`，要么把它装成业务依赖。

## 7. 运行时：两个包怎么接上

基础包 = `polyfills + 模块表 + 18 × define + 把 AppRegistry 挂到全局`；
业务包 = `守卫 + define(业务模块) + metroRequire("app/index.js")`。

业务包开头那道守卫是故意的：

```js
if (typeof metroRequire !== 'function') {
  throw new Error('业务包必须先加载公共依赖包（loader.android.bundle.js）');
}
```

因为两个包是两次独立的 `evaluateJavaScript`，脚本作用域不共享，只能靠 `globalThis` 传递注册表
（`globalThis.define` / `globalThis.metroRequire`）—— 谁先加载谁建表，顺序反了就直接抛错，而不是白屏。

宿主按顺序执行（`ReactHost.kt`）：

```kotlin
fun start(moduleName: String, assetNames: List<String>) {
    appKey = moduleName
    jsHandler.post {
        runtimeHandle = FabricJni.nativeCreateRuntime()
        // ...
        for (assetName in assetNames) {
            val script = readAssetOrNull(assetName)
            if (script == null) { Log.i(TAG, "跳过不存在的包 $assetName"); continue }
            FabricJni.nativeEvaluate(runtimeHandle, script, assetName)   // 同一个 runtime，连续求值
        }
        // ...
    }
}
```

`MainActivity` 只是把两个文件名传进去：

```kotlin
reactHost.start(
    moduleName = "MiniRNApp",
    assetNames = listOf("loader.android.bundle.js", "index.android.bundle.js"),
)
```

两次 `evaluateJavaScript` 在同一个 QuickJS runtime 里执行，天然共享 `globalThis`，所以"增量加载"不需要任何
额外接口 —— 官方 RN 得专门暴露出 `executeSourceCode` / `loadScriptFromFile` 才行。

## 8. 怎么用

```bash
npm run js:base     # 打基础包 loader.android.bundle.js（随 APK，一次就够）
npm run js          # 打业务包 index.android.bundle.js（日常只跑这个）
npm run preview     # 不用模拟器：按宿主顺序跑两个包，打印提交出来的视图树
npm run apk         # 编译安装
npm run build       # js:base → js → apk
```

| 命令 | 产物 | 说明 |
|---|---|---|
| `npm run js:base` | `loader.android.bundle.js`（195.1 KB / 18 模块） | 白名单入口算闭包，完全不看 app；`--minify` → 119.1 KB |
| `npm run js` | `index.android.bundle.js`（3.6 KB / 1 模块） | 同一张白名单算出的基础包集合全部排除，只留跨包 `require`；`--minify` → 1.6 KB |
| `npm run preview` | — | 假 `nativeFabricUIManager` 接住调用，输出 `createNode` / `appendChild` / `completeRoot` |

`npm run preview` 的真实输出（与拆包前的单包完全一致）：

```
--- 执行 loader.android.bundle.js ---
[js] --- 执行 index.android.bundle.js ---
[js] [mini-rn] registered app: MiniRNApp
--- Native 调 AppRegistry.runApplication("MiniRNApp", {rootTag:1}) ---
[js] [mini-rn] runApplication MiniRNApp rootTag=1
[js] createNode(#2, "RCTText", {"color":"#FFFFFF","fontSize":24,"fontWeight":"700","text":"Hello MiniRN"})
[js] createNode(#3, "RCTView", {"flex":1,"alignItems":"center","justifyContent":"center","backgroundColor":"#3B6BFF"})
[js] appendChild(#3 ← #2)
[js] completeRoot(surfaceId=1)，这次提交的树：
[js]   #3 RCTView {"flex":1,...}
[js]     #2 RCTText {"color":"#FFFFFF",...}
```

第一行没有 `[js]` 前缀、第二行有：因为基础包里的 polyfills 在第一步就把 `console.log` 接了管，
之后所有日志都走 `__fbLog`（真机上它写 logcat）。

## 9. 踩过的坑

1. **作用域不共享**：两个包是两次 `evaluateJavaScript`，基础包里的 `function metroRequire(){}` 只在脚本作用域内。
   不显式挂 `globalThis`，业务包就找不到它（在 Node 里用 `new Function` 复现最明显）。
2. **`"type": "module"` 的包会被套上 Node 的互操作语义**：`packages/mini-rn` 是 `"type": "module"`，
   esbuild 会生成 `__toESM(require(x), 1)`，那个 `1` 让 `default` 变成整个命名空间，于是
   `StyleSheet.default.flatten is not a function`。`wrapModule()` 里统一去掉这个标记，回到 Metro 的语义。
3. **别用 esbuild 自己的 resolver 递归**：`build.resolve(..., { pluginName })` 在 esbuild 0.21.5 里会无限递归卡死
   （实测挂起）。改成自写 resolver：候选路径必须命中第一步扫出来的模块集，再用 `fs.realpathSync` 对齐符号链接
   （`mini-rn` 是 `file:` 依赖）。
4. **多入口必须给 `outdir`**：`EntryPoint` 只有一个时可以不写，多入口不给就报
   "Must use outdir when there are multiple input files"（全程 `write: false`，所以只是借它算产物）。
5. **polyfill 只能写在基础包里**：业务包里再注入一遍会把 `console` / 定时器覆盖掉。
6. **别把"扫到的图"当成"会执行的模块"**：图回答"解析到了哪些文件"，产物回答"真的 `require` 谁"。
   esbuild 在解析阶段就折叠了 `process.env.NODE_ENV`，死分支的 `require('./cjs/react.development.js')`
   从来没进过图（反证：不传 `define` 时图里会多出 4 个 `*.development.js`，生产版反而消失）。
   所以闭包以产物为准，走到图里没有的 id 直接报错。

## 10. 想继续看

- `docs/ARCHITECTURE.md`：这个 MiniRN 的渲染链路 —— 一次 `setState` 怎么变成屏幕上的像素、
  JS 怎么通过 JSI 直连 C++、Yoga 在哪算布局、文本为什么要跨一次 JNI，以及与官方 Fabric / Paper 的逐项对照。
  （拆包只在本文讲，架构文档里不涉及。）

代码只有三处：

```
scripts/lib/module-pack.mjs     白名单、扫图、闭包、模块表、自检（两个脚本共用）
scripts/build-base.mjs          打基础包：白名单入口 → 闭包 → 模块表
scripts/bundle.mjs              打业务包：同一张白名单算出基础包集合并排除
```
