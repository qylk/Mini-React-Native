# MiniRN —— 从零实现的 React Native 简化框架（Android）

**一句话**：除了布局引擎 Yoga 用官方源码，其余全部重新实现 —— 类名、方法名、调用链都对着 React Native 官方源码（0.73.x，Paper 老架构）对齐，代码是自己写的。跑在 Android 上，JS 引擎用 V8（j2v8）。

![效果](docs/screenshot.png)

## 这个项目是干什么的

React Native 的机制在真实工程里很难看清：一次点击要跨 JS 线程、UI 线程、JNI、C++ 四层，`ReactAndroid` 加上 `Libraries/` 是几十万行。这个项目把它的**主干抽出来，用两种语言重写了一遍**，目标是四个"能"：

- **能编译、能运行**：在 Android 真机/模拟器上产出真实画面，不是伪代码、不是 PPT 架构图；
- **能逐行对照**：文件名、类名、方法签名、调用顺序都对齐官方的 Paper 实现（RN 0.73.x）。看到源码里的 `UIImplementation.java`，就能在这里找到 `UIImplementation.kt`，连 `createView(int tag, String className, int rootViewTag, ReadableMap props)` 的参数顺序都一样；
- **能一口气读完**：约 **600 行 JS + 1900 行 Kotlin**，注释里逐处标注"对应 RN 的哪个类"；
- **原理不变形**：JSON 批量桥、影子树（Shadow Tree）、Yoga 布局、操作队列、事件反向回传，一个都没省。

它跑起来只做一件事：**满屏一个色块，中间一行文字，点文字随机换背景色**。功能刻意压到最小，但这一下点击要穿过整条链路——触摸命中 → JS 事件 → `setState` → props diff → `updateView` → 真实 View 换色——正好把框架主干全部走一遍。

屏幕上那个色块和 `Hello MiniRN`，全程由这段 JS 驱动：

```jsx
function App() {
  const [backgroundColor, setBackgroundColor] = useState('#3B6BFF');

  return (
    <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor }}>
      <Text
        style={{ color: '#FFFFFF', fontSize: 24, fontWeight: '700' }}
        onTouchEnd={() => setBackgroundColor(randomColor())}
      >
        Hello MiniRN
      </Text>
    </View>
  );
}
```

### 能用来做什么

1. **学习 RN 原理**：把"桥、影子树、UIManager、Yoga、事件"五件事放在一个能在半小时内读完的代码库里，而不是散落在几十万行源码中。
2. **当实验台**：想验证"干掉 JSON 桥会怎样""换一种 ShadowNode 组织方式行不行""把 Yoga 换成固定尺寸算法"这类假设，改几十行就能跑起来看结果。
3. **当讲解提纲**：第 2 节的"本项目 ↔ RN 官方"对照表，可以直接拿去讲一次技术分享或面试复盘。

### 不是什么

- **不是可用的框架**，不要拿去做产品：只有 `RCTView` / `RCTText` 两个组件，没有 responder 系统、没有动画、没有导航、没有 `moveFrom/moveTo`，样式只实现了常用子集（完整清单见第 6 节）。
- **不是 RN 的精简版源码**：代码 100% 重新写，只对齐公开的类名与调用形状；没有复制任何 RN 的 Java/JS 实现。
- **不是新架构**：这里对齐的是 Paper（老架构）。Fabric / JSI / TurboModules 那一套 C++ 影子树不在范围内，原因见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

### 三个可以亲眼验证的点

1. **首屏布局是 Yoga 算的**：日志里 `#2 RCTText frame=(354,1100,372x73)`，而 `354 = (1080-372)/2`，正是 `alignItems: 'center'` 的解。
2. **props diff 真的只过了一个键**：点击后 `UIManager.updateView([3,"RCTView",{"backgroundColor":"#3cdd47"}])`，整棵树重算，但过桥的只有背景色。
3. **事件是从原生冒到 JS 的**：`handleTouchEvent` → `TouchTargetHelper` 命中 tag=2 → `topTouchStart/topTouchEnd` → JS 里的 `onTouchEnd`。

## 30 秒跑起来

前置：JDK 17+、Android SDK（platform 34 / NDK 27 / cmake 3.22）、已启动的模拟器或真机、Node 18+。

```bash
npm install
bash run.sh          # 打包 JS → 编译 APK → 安装 → 启动
npm run logs         # 另开一个终端看桥上的流量
```

完整前置条件、分步命令、改完 JS 为什么要重装 APK，见第 4 节。

## 读代码的推荐顺序

按"一次调用的流向"读，最省力：

| 顺序 | JS 侧 | Kotlin 侧 |
|---|---|---|
| ① 消息怎么攒、怎么发 | `MessageQueue.js` | `CatalystInstanceImpl.kt` |
| ② React 怎么驱动平台 | `ReactNativeRenderer.js`（HostConfig） | — |
| ③ 命令落到谁手里 | `UIManager.js` | `UIManagerModule.kt` |
| ④ 影子树与布局 | — | `UIImplementation.kt` → `ReactShadowNodeImpl.kt` |
| ⑤ 怎么变成真实 View | — | `UIViewOperationQueue.kt` → `NativeViewHierarchyManager.kt` |
| ⑥ 事件怎么回来 | `RCTEventEmitter.js` | `ReactRootView.kt` → `JSTouchDispatcher.kt` |

想先建立整体印象，直接读 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)；想先看结果，跑 `npm run preview` 不用模拟器就能看到 JS 发了哪些命令。

---

## 1. 一次 commit 的完整旅程

左边是 JS 线程（V8），右边是 Android 主线程。**每一行都能在源码里找到同名类**。

```
JS 线程 (mqt_js)                                        UI 线程 (main)
──────────────────────────────────────────              ──────────────────────────────────────────
<App/>  React 调和（react-reconciler）
   │
   ▼  HostConfig 钩子
ReactNativeRenderer.createInstance(type "RCTText", props)
   │  allocateTag() -> 2
   ▼
UIManager.createView(2, "RCTText", 1, props)
   │  MessageQueue.enqueueNativeCall("UIManager", "createView", [...])
   ▼
resetAfterCommit() → MessageQueue.flushedQueue()
   │  JSON.stringify({batchId, calls})
   ▼
nativeFlushQueueImmediate(json)  ──── 过桥 ────►  CatalystInstanceImpl.onFlushFromJs
                                                    │ 主线程逐条执行
                                                    ▼
                                                 UIManagerModule.invoke("createView", args)
                                                    │ 方法名/参数顺序与 RN 一致
                                                    ▼
                                                 UIImplementation.createView(...)
                                                    │ ① 建影子节点（含 YogaNode）
                                                    │ ② 排一个 CreateViewOperation
                                                    ▼
                                                 onBatchComplete() → dispatchViewUpdates(batchId)
                                                    │ ③ 根节点 calculateLayout()
                                                    │ ④ 递归 dispatchUpdates → 每个节点 enqueueUpdateLayout
                                                    ▼
                                                 UIViewOperationQueue.dispatchViewUpdates
                                                    │ CreateView / UpdateProperties /
                                                    │ ManageChildren / UpdateLayout 顺序执行
                                                    ▼
                                                 NativeViewHierarchyManager
                                                    │ createViewInstance / updateProperties /
                                                    │ manageChildren / measure + layout
                                                    ▼
                                                 ReactViewGroup / ReactTextView 出现
   ◄──── RCTEventEmitter.receiveEvent(tag, "topTouchStart", {…}) ────  手指按下
         （TouchTargetHelper 命中 → JSTouchDispatcher 翻译事件名）
```

一句话记住这条链：**JS 只改"影子树 + 操作队列"，真正的布局和上屏都发生在批次结束时**。

---

## 2. 和 RN 官方源码的对应关系

| 本项目（自研） | RN 官方（Paper 老架构） | 说明 |
| --- | --- | --- |
| `MessageQueue.js` | `Libraries/BatchedBridge/MessageQueue.js` | `enqueueNativeCall` / `flushedQueue` |
| `ReactNativeRenderer.js` | `Libraries/Renderer/implementations/ReactNativeRenderer.js` | HostConfig + `ReactNativeAttributePayload` |
| `ReactNative.js` | `Libraries/Renderer/shims/ReactNative.js` | `render(element, rootTag)` |
| `UIManager.js` | `Libraries/ReactNative/UIManager.js` | 三个方法签名完全对齐 |
| `RCTEventEmitter.js` | NativeModule `RCTEventEmitter` 的 JS 侧 | `receiveEvent` |
| `CatalystInstanceImpl.kt` | `bridge/CatalystInstanceImpl.java` | 桥 + 线程调度 |
| `JavaScriptExecutor.kt` / `V8Executor.kt` | `JavaScriptExecutor` / `HermesExecutor` / `JSCExecutor` | 引擎可替换 |
| `UIManagerModule.kt` | `uimanager/UIManagerModule.java` | `createView` / `updateView` / `manageChildren` / `onBatchComplete` |
| `UIImplementation.kt` | `uimanager/UIImplementation.java` | 改影子树、排操作、`dispatchViewUpdates` |
| `UIViewOperationQueue.kt` | `uimanager/UIViewOperationQueue.java` | 四个 Operation 内部类 |
| `NativeViewHierarchyManager.kt` | `uimanager/NativeViewHierarchyManager.java` | 改真实 View |
| `ReactShadowNodeImpl.kt` | `uimanager/ReactShadowNodeImpl.java` | `calculateLayout` / `dispatchUpdates` |
| `LayoutShadowNode.kt` | `uimanager/LayoutShadowNode.java` | 同名 setter：`setWidth(Dynamic)` 等 |
| `ViewManager.kt` + `ViewManagerRegistry` | `uimanager/ViewManager.java` + `ViewManagerRegistry` | 组件注册表 |
| `ReactStylesDiffMap.kt` | `uimanager/ReactStylesDiffMap.java` | props 包装 |
| `PixelUtil.kt` / `ColorPropConverter.kt` | 同名 | dp↔px、颜色解析 |
| `ReactViewGroup.kt` / `ReactViewManager.kt` | `views/view/ReactViewGroup.java` / `ReactViewManager.java` | `RCTView` |
| `ReactTextView.kt` / `ReactTextViewManager.kt` | `views/text/ReactTextView.java` / `ReactTextViewManager.java` | `RCTText` |
| `ReactTextShadowNode.kt` | `views/text/ReactTextShadowNode.java` | 注册 `setMeasureFunction` |
| `TextLayoutManager.kt` / `TextAttributeProps.kt` | 同名 | 测量与绘制共用一套 `StaticLayout` |
| `ReactRootView.kt` | `ReactRootView.java` | 根视图，`id = 1` |
| `ReactInstanceManager.kt` | `ReactInstanceManager.java` | 总装配 |
| `MainActivity.kt` | `ReactActivity` + `ReactActivityDelegate` | 宿主 |

> `id = 1` 与"JS 从 2 开始分配 tag"也是 RN 的约定（根视图的 tag 由 Native 指定）。

---

## 3. 目录结构

```
.
├── app/index.js                        # 业务代码（色块 + 一行文字）
├── packages/mini-rn/                   # 框架的 JS 侧（≈ react-native 包里的 JS）
│   ├── index.js                        # 对外 API + __fbBatchedBridge 入口
│   ├── MessageQueue.js                 # 桥：攒命令 → flushedQueue
│   ├── UIManager.js                    # createView / updateView / manageChildren
│   ├── ReactNativeRenderer.js          # ★ HostConfig（React 的"平台插座"）
│   ├── ReactNative.js                  # render(element, rootTag)
│   ├── RCTEventEmitter.js              # 事件反向通道 + 冒泡
│   ├── requireNativeComponent.js       # requireNativeComponent('RCTView')
│   ├── AppRegistry.js / StyleSheet.js
│   ├── polyfills.js                    # console / setTimeout（裸引擎没有）
│   └── components/{View,Text}.js
├── android/
│   ├── settings.gradle                 # include ':app'、':yoga'
│   ├── app/src/main/
│   │   ├── java/com/minirn/
│   │   │   ├── MainActivity.kt             # 宿主 Activity
│   │   │   ├── ReactInstanceManager.kt     # ★ 总装配：注册表→NVHM→队列→UIImplementation→Module→Catalyst
│   │   │   ├── ReactRootView.kt            # 根视图（id=1）：尺寸变化 + 触摸入口
│   │   │   ├── bridge/                     # 桥与引擎
│   │   │   │   ├── JavaScriptExecutor.kt   # 引擎接口
│   │   │   │   ├── V8Executor.kt           # j2v8 实现
│   │   │   │   ├── JSBundleLoader.kt
│   │   │   │   ├── NativeModule.kt         # 原生模块接口
│   │   │   │   └── CatalystInstanceImpl.kt # ★ 桥：mqt_js 线程 + 主线程
│   │   │   ├── uimanager/                  # ★ 和 RN 一一对应的一层
│   │   │   │   ├── UIManagerModule.kt      # JS 命令的落点（NativeModule）
│   │   │   │   ├── UIImplementation.kt     # 影子树 + 操作队列
│   │   │   │   ├── UIViewOperationQueue.kt # 4 种 Operation
│   │   │   │   ├── NativeViewHierarchyManager.kt
│   │   │   │   ├── ReactShadowNodeImpl.kt / LayoutShadowNode.kt
│   │   │   │   ├── ViewManager.kt / ViewAtIndex.kt / ShadowNodeRegistry.kt
│   │   │   │   ├── ReactStylesDiffMap.kt / PixelUtil.kt / ColorPropConverter.kt
│   │   │   │   └── events/                 # TouchEventType / RCTEventEmitter /
│   │   │   │                               # TouchTargetHelper / JSTouchDispatcher
│   │   │   └── views/
│   │   │       ├── view/                   # ReactViewGroup + ReactViewManager  → "RCTView"
│   │   │       └── text/                   # ReactTextView / ReactTextViewManager /
│   │   │                                   # ReactTextShadowNode / TextLayoutManager /
│   │   │                                   # TextAttributeProps               → "RCTText"
│   │   └── assets/index.android.bundle.js  # esbuild 打的 bundle
│   └── yoga/                           # ★ 独立 module :yoga（官方 Yoga，全项目唯一"非自研"代码）
│       ├── build.gradle                # com.android.library：编 libyoga.so + 编译 Java 门面
│       └── src/main/
│           ├── cpp/CMakeLists.txt      # Yoga 核心 + java/jni 胶水 → libyoga.so
│           ├── cpp/third_party/yoga/   #   官方 Yoga 源码（含 java/ 门面和 java/jni 胶水）
│           └── java/com/facebook/soloader/SoLoader.java   # 替身：内部就是 System.loadLibrary
├── scripts/bundle.mjs                  # 打包（≈ Metro 的角色）
├── scripts/preview-js.mjs              # 不开模拟器也能看 JS 发了什么
├── docs/ARCHITECTURE.md                # 原理详解（建议先读这个）
└── run.sh                              # 一键：打包 → 编译 → 安装 → 启动
```

**为什么 Yoga 单独一个 module**：它有三部分（C++ 核心、`java/jni` 胶水、`com.facebook.yoga.*` Java 门面）必须同版本一起编，
所以 `android/yoga` 是一个 `com.android.library`：CMake 在里面产出 `libyoga.so`，Gradle 在里面编译 Java 门面，
`:app` 只要 `implementation project(':yoga')` 就能在 Kotlin 里直接用 `YogaNode.create()`。
好处是 `:app` 里看不到一行 Yoga 代码，改 Yoga、换 Yoga 版本、甚至换成 prebuilt 都不影响自研框架那 1900 行。

---

## 4. 怎么跑

前置：JDK 17+、Android SDK（platform 34 / build-tools 34 / NDK 27 / cmake 3.22）、已启动的模拟器或真机、Node 18+。

```bash
npm install
bash run.sh            # 打包 JS → 编译 APK → 安装 → 启动
```

分开执行：

```bash
npm run js             # 只打包 JS
npm run apk            # 只编 APK（Yoga 现场编译，第一次约 1 分钟）
npm run logs           # adb logcat -s MiniRN:V
npm run preview        # 在 Node 里跑 JS，看它发了什么命令
```

改完 JS 要 `npm run js && bash run.sh`（bundle 在 assets 里，必须重装 APK）。

---

## 5. 调试：亲眼看桥上流过什么

`adb logcat -s MiniRN:V`，一次首屏渲染的完整输出：

```
-> AppRegistry.runApplication(["MiniRNApp",{"rootTag":1}])
[JS] [mini-rn] registered app: MiniRNApp
[JS] [mini-rn] runApplication MiniRNApp rootTag=1
<- batch 1：4 次调用
   UIManager.createView([2,"RCTText",1,{"color":"#FFFFFF","fontSize":24,"fontWeight":"700","text":"Hello MiniRN"}])
   UIManager.createView([3,"RCTView",1,{"flex":1,"backgroundColor":"#3B6BFF","alignItems":"center","justifyContent":"center"}])
   UIManager.manageChildren([3,[],[],[2],[0],[]])
   UIManager.manageChildren([1,[],[],[3],[0],[]])
   measureText("Hello MiniRN") -> 372x73 (avail=1080.0, mode=AT_MOST)
   calculateLayout(1080x2274)，影子树：
     #3 RCTView frame=(0,0,1080x2274)
       #2 RCTText frame=(354,1100,372x73)
   dispatchViewUpdates(batchId=1)：7 个视图操作
     + createView(tag=2, className=RCTText)
     + createView(tag=3, className=RCTView)
     ± manageChildren(tag=3, remove=null, add=[2@0])
     ± manageChildren(tag=1, remove=null, add=[3@0])
     > updateLayout(tag=1, frame=(0,0,1080x2274))
     > updateLayout(tag=3, frame=(0,0,1080x2274))
     > updateLayout(tag=2, frame=(354,1100,372x73))
```

`354 = (1080-372)/2`、`1100 ≈ (2274-73)/2` —— 这就是 `alignItems/justifyContent: 'center'` 被 Yoga 解出来的结果。

点一下 "Hello MiniRN"（demo 里挂在 `<Text>` 上的 `onTouchEnd`），事件反向走一圈：

```
handleTouchEvent(action=0) at (540.0, 1137.0)
  targetTag=2                                  ← 命中的是最深的带 tag 的 View（Text）
  -> topTouchStart target=2 {"locationX":70.857…,"locationY":14.095…}
-> RCTEventEmitter.receiveEvent([2,"topTouchStart",{...}])
  -> topTouchEnd target=2 {…}
-> RCTEventEmitter.receiveEvent([2,"topTouchEnd",{...}])
```

松手后 `setState` 触发一次新的 commit，这一批只有一个操作 —— 差异只有 `backgroundColor` 一个键：

```
<- batch 2：1 次调用
   UIManager.updateView([3,"RCTView",{"backgroundColor":"#3cdd47"}])
   dispatchViewUpdates(batchId=2)：4 个视图操作
     ~ updateProperties(tag=3, className=RCTView)
     > updateLayout(tag=1, ...) / updateLayout(tag=3, ...) / updateLayout(tag=2, ...)
```

注意 `diffPayload` 只算出 `backgroundColor` 一个键的差异，所以过桥的只有它 —— 这就是 RN 的 props diff。

不开模拟器只想看 JS 侧：`npm run preview`。

---

## 6. 有意做的简化

1. **LegacyRoot 同步渲染**（RN 新架构是 Concurrent + Fabric）。
2. **只支持单指触摸**，没有 responder 系统；冒泡策略是"从命中节点往上找第一个 `onXxx`"。
3. **没有 `NativeViewHierarchyOptimizer`**（RN 会把纯布局节点折叠掉，减少真实 View 数量）。
4. **`manageChildren` 不支持 `moveFrom/moveTo`**（重排），只处理增删。
5. **只有 `RCTView` / `RCTText` 两个组件**；`<Text>` 的 children 在 JS 侧就拍平成一条字符串。
6. **样式只实现常用子集**（flex 家族、margin/padding、宽高、position、border 系列、字号/颜色/粗细）。
7. **`setTimeout` 退化成微任务**（RN 有 JSTimers：回调 id 交给 Native 定时再回调 JS）。
8. **布局在 UI 线程算**（RN 老架构也是包在 `dispatchViewUpdates` 里做，形状一样）。
9. **JS 引擎用 V8（j2v8）**，不是 Hermes —— 原因见下。

### 关于 JS 引擎

Hermes 的预编译 aar 只给 `libhermes.so`，它还依赖 RN 的 `libjsi.so` / `libfbjni.so`；从源码编 Hermes 要拉很大的仓库（当时 GitHub 拉取超时）。于是换 **j2v8**：`V8.createV8Runtime()` + `registerJavaMethod()` 全是纯 Java API，桥接层一行 JNI 都不用写。

换引擎只需要替换 `JavaScriptExecutor` 的一个实现（`V8Executor` → `HermesExecutor`），`UIManagerModule` 及以下全都不用动 —— 这正是 RN 里"引擎是可替换件"（JSC → Hermes → 任意 JSI 实现）的体现。

---

## 7. 动手改一改（推荐顺序）

1. **加样式**：在 `LayoutShadowNode` 的 `when (key)` 里加 `aspectRatio`、`position: 'absolute'` + `top/left`。
2. **加组件**：照着 `ReactTextViewManager` 做一个 `RCTImage`（`ViewManager` + `ShadowNode` + 注册进 `ReactInstanceManager`），体会"三件套"。
3. **让事件有用**：给色块加 `onTouchEnd`，点击后 `setState` 换颜色，观察 `updateView` 那一批。
4. **加 ScrollView**：原生用 `android.widget.ScrollView` + 内容容器，理解"一个 host 组件对应多层原生 View"。
5. **干掉 JSON**：在 `V8Executor` 里直接传 `V8Object`，跳过 `JSON.stringify` —— 这就是 JSI 的意义。

更细的原理、时序图和踩坑记录见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。