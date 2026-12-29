# MiniRN 原理详解（Fabric / 新架构版）

这份文档只讲"为什么这么写"。所有类名、方法名都对齐 React Native 官方源码（0.73.x 的 **Fabric / 新架构**），
所以你可以一边看这里，一边在 RN 源码里搜同名类。

- [0. 全局视角：Fabric 到底改了什么](#0-全局视角fabric-到底改了什么)
- [1. 启动时序](#1-启动时序)
- [2. JS 侧：ReactFabric 与 HostConfig](#2-js-侧reactfabric-与-hostconfig)
- [3. C++ 侧：一个 commit 里发生的事](#3-c-侧一个-commit-里发生的事)
- [4. 文本为什么必须跨一次 JNI](#4-文本为什么必须跨一次-jni)
- [5. Java 侧：MountingManager 与触摸](#5-java-侧mountingmanager-与触摸)
- [6. 与官方 Fabric 的对照](#6-与官方-fabric-的对照)
- [7. 和 Paper 版的差别](#7-和-paper-版的差别)
- [8. 踩过的坑](#8-踩过的坑)
- [9. 想继续深入，看这些](#9-想继续深入看这些)

---

## 0. 全局视角：Fabric 到底改了什么

三句话：

1. **影子树从 Java 搬进了 C++**（`ShadowNode` + `ShadowTree`）；
2. **JS 到 C++ 不再过 JSON 桥**，而是 JSI 直接调函数（`nativeFabricUIManager.createNode(...)` 是同步调用）；
3. **布局（Yoga）也在 C++ 里做**，算完只把"要改成什么样"（mutation）告诉 Java，Java 那一侧只剩"照着改 View"。

```
JS 线程                                          UI 线程
────────                                         ────────
React（reconciler + ReactFabric HostConfig）
  │ nativeFabricUIManager.createNode / appendChild / cloneNodeWithProps
  ▼
C++：ShadowNode（不可变）+ ShadowTree + Yoga 布局 + Differentiator
  │ MountingTransaction（JSON，一次 commit 一批）
  ▼                                              MountingManager.applyTransaction
                                              创建/插入/改属性/改 frame/删除真实 View
```

对比 Paper 版（老的 `main` 分支）：那边 JS 侧把命令攒进 `MessageQueue`，整包 JSON 过桥，
Java 侧再维护一棵 `ReactShadowNodeImpl` 影子树并调 Yoga 的 Java 门面。

上面这张图是**本项目落地的形状**，与官方 Fabric 有两处出入，后面章节会逐一对上：C++ → Java 仍是 JSON（官方是结构化 JNI），事件在主线程直接调 JS（官方经 `EventQueue` + `EventBeat` 投到 JS 线程）。本节描述的是"Fabric 这套架构改了什么"，**不等于"本项目已经把 Fabric 做全了"**；哪些做到、哪些没做，见第 6、7 节。

规模：JS ≈ 580 行、Kotlin ≈ 900 行、C++ ≈ 2300 行（不含 QuickJS 与 Yoga 第三方源码）。

---

## 1. 启动时序

```
MainActivity.onCreate
 ├─ ReactSurfaceView(context)                    根视图（Surface），id = 1
 ├─ ReactHost(context).attach(surfaceView)       注册 surface / 命中测试 / 触摸回调
 ├─ setContentView(surfaceView)
 └─ reactHost.start("MiniRNApp", bundle)         post 到 mqt_js 线程：
      ├─ FabricJni.nativeCreateRuntime()                 → new jsi::Runtime（QuickJS）
      ├─ FabricJni.nativeSetPixelRatio(density)          → Yoga 的 pointScaleFactor
      ├─ FabricJni.nativeSetMountingManager(mountingManager)
      │     └─ C++ 建 Scheduler，并把 nativeFabricUIManager 挂到 JS global
      ├─ FabricJni.nativeEvaluate(bundle)                → 跑 bundle（此时只注册组件）
      └─ 若尺寸已到：startSurfaceLocked(...)
            ├─ FabricJni.nativeStartSurface(1, w, h)     → 建容器 ShadowNode（tag 1）
            └─ FabricJni.nativeEvaluate("AppRegistry.runApplication('MiniRNApp',{rootTag:1})")
                  └─ JS 渲染 → 每个节点 createNode/appendChild → 最后 completeRoot
                        └─ C++ 布局 + diff → MountingTransaction → MountingManager
```

Surface 的尺寸可能比 bundle 先到、也可能后到，`ReactHost` 用 `pendingWidth/pendingHeight` +
`surfaceStarted` 两个字段把两种情况都覆盖了（对应官方 `SurfaceHandler` 的 `start()` vs
`setLayoutConstraints()`）。

---

## 2. JS 侧：ReactFabric 与 HostConfig

React 只认识一份 HostConfig，React Native 的"平台插座"就是它。

| HostConfig 钩子 | Fabric 版做什么 | 对应官方 |
| --- | --- | --- |
| `createInstance` | 分配 tag，调 `createNode(tag, type, props, null)` | `ReactFabric.createInstance` |
| `appendInitialChild` / `appendChild` / `insertBefore` / `removeChild` | 调 `appendChild` / `insertBefore` / `removeChild`，直接改 C++ 的 ShadowNode | 同 |
| `prepareUpdate` | 拍平 style、只算变化过的键（`ReactNativeAttributePayload.diff`） | 同 |
| `commitUpdate` | `cloneNodeWithNewProps(node, patch)` —— 不可变节点，返回新节点 | 同 |
| `resetAfterCommit` | **`completeRoot(surfaceId, rootNode)`** | `ReactFabric.commitRoot` |
| `appendChildToContainer` | 只改 JS 侧的 `container.child` 指针 | 官方用 childSet |

关键点：**提交点只有一个** —— 一次 render 结束、`resetAfterCommit` 里调 `completeRoot`。
所以"什么时候 flush"这件事在新架构里由 JS 的提交时机决定，C++ 只是被动收到一次完整的树。

`ReactFabricEventEmitter.js` 提供 `globalThis.__fabricDispatchEvent`，它是 Native 事件进 JS 的唯一入口。

---

## 3. C++ 侧：一个 commit 里发生的事

```
nativeFabricUIManager.completeRoot(surfaceId, root)
  └─ Scheduler::completeRoot
       ├─ expandWithRegistry(root)    按 tag 重新拼出"最新版本"的树（见 3.4）
       ├─ ShadowTree::commit
       │    ├─ buildYogaNode()        递归建 YogaNode，applyLayoutProps 灌样式
       │    ├─ YGNodeCalculateLayout  根节点是 EXACTLY (w, h)
       │    ├─ collectFrames()        递归累加绝对坐标 → tag → Rect
       │    └─ Differentiator         旧树 vs 新树 → mutation 列表
       └─ MountingManagerBridge::enqueueMountingTransaction(json)
```

### 3.1 ShadowNode 是不可变的

`cloneWithProps` / `cloneWithChildren` 都返回**新节点**，旧节点原样不动。
这就是 diff 的前提：每次 commit 都有"旧树"和"新树"可比较。

### 3.2 ComponentDescriptor 负责"一种组件怎么变成 Yoga 样式"

`applyLayoutProps(node, yogaNode, density)` 把 props 里的 flex 家族、`width/height/min/max`、
`margin/padding`、`position`、`aspectRatio` 灌进 YogaNode。长度值有三种形态：数字（dp，要 × density）、
`"50%"`、`"auto"`，分别对应 Yoga 的三种接口。

`RCTText` 的 descriptor 额外返回 `needsMeasureFunction() = true`，见第 4 节。

### 3.3 Differentiator 只做六类 mutation

`Create` / `Insert` / `Remove` / `UpdateProps` / `UpdateLayout` / `Delete`，顺序固定：
先建、再插、再改属性、再改布局、最后删。

三个工程细节：

- 容器节点（tag 1）永不参与增删，它对应 SurfaceView；
- `UpdateLayout` 发的是**相对父节点**的坐标（Yoga 给的是绝对坐标，Android 的 `layout()` 要相对坐标）；
- **新建节点也要发一次 layout** —— 否则 View 建出来没 measure 过，屏幕上什么都没有。

### 3.4 tag → 最新节点 这张表

官方 Fabric 是持久化模式（childSet）：`appendChild` 返回新集合，`completeRoot` 收到的是完整集合，
所以节点永远不会过期。我们简化成"原地改节点"，那么父节点里存的孩子指针可能过期，
因此 `Scheduler` 维护一张 `tag → 最新 ShadowNode` 的表，提交时从根按 tag 重新接一遍
（`expandWithRegistry`）。这是本项目**最大的简化点**，官方没有这张表。

---

## 4. 文本为什么必须跨一次 JNI

文本的高度只能由平台的排版引擎算：Android 是 `StaticLayout`，iOS 是 CoreText。
所以 Yoga 的 measure 回调会从 C++ 回到 Java：

```
YGNodeSetMeasureFunc(yogaNode, measureTextNode)     // ShadowTree.cpp
  └─ TextMeasurement::measure(text, fontSizeSp, bold, maxWidthPx)   // JNI
       └─ TextMeasurementHelper.measure(...)        // Kotlin：StaticLayout 量一次
```

官方叫 `TextLayoutManagerDelegate` / `ParagraphShadowNode`，思路完全一样，只是它的缓存与
AttributedString 处理复杂得多。

注意别把这里和"JS 主动 `measure()`"混为一谈：这是布局期的**同步**回调，不经过 JS；
JS 侧的 `ref.measure` 是另一条通道，为什么需要它见 5.2。

---

## 5. Java 侧：MountingManager 与触摸

- `MountingManager.enqueueMountingTransaction(json)`：C++ 在 JS 线程调用，这里 `post` 到主线程，
  再逐条执行 mutation —— 对应官方 `FabricMountingManager` / `SurfaceMountingManager`。
- `create` → `ViewManager.createViewInstance()` + `updateProperties`；`layout` → `measure(EXACTLY) + layout`；
  `insert` 前会先把子 View 从旧父节点摘下来（否则 `addView` 抛 "already has a parent"）。
- `ReactSurfaceView`：`onSizeChanged` 上报尺寸，`dispatchTouchEvent` 命中 tag 后交给 C++。
- 事件路径：`ReactSurfaceView` → `MountingManager.findTargetTagForTouch`（从根递归 `getHitRect`）
  → `FabricJni.nativeDispatchEvent` → `Scheduler::dispatchEvent` → JS `__fabricDispatchEvent`
  → 冒泡找到 `onTouchEnd` → `setState` → 新的一次 commit。

### 5.1 命中在原生侧：JS 只收 targetTag

找"这一下点到了谁"从来不是 JS 的事。三套实现都放在原生：

| | 命中实现 | 交给 JS 的内容 |
| --- | --- | --- |
| 本项目 Paper（`main`） | `TouchTargetHelper.findTargetTagForTouch`：递归真实 View，比 `child.left/top/right/bottom` | `receiveEvent(targetTag, "topTouchEnd", {x, y})` |
| 本项目 Fabric（本分支） | `MountingManager.findTargetTagForTouch`：递归 `getHitRect` | `nativeDispatchEvent(tag, "topTouchEnd", payload)` |
| 官方 Paper | `JSTouchDispatcher` → `TouchTargetHelper.findTargetTagForTouch(x, y, ViewGroup)` → `TouchEvent.obtain(surfaceId, targetTag, ...)` | `targetTag` + 坐标 |

官方 0.7x 的命中也走真实 View（`viewGroup.getChildAt`、`view instanceof ViewGroup`），不是影子树。
所以 **JS 侧不存在"为了命中而 measure"的代码** —— 本项目 `main` 里 `git grep measure packages/` 是空的。

### 5.2 那官方 JS 为什么还要调 measure：判按压区是否滑出

官方 `Pressability`（`Touchable`/`Pressable` 的真身）在状态机进入"按压中"时量一次 responder 自己的绝对矩形：

```js
// Libraries/Pressability/Pressability.js
_measureResponderRegion(): void {
  if (this._responderID == null) return;
  if (typeof this._responderID === 'number') {
    UIManager.measure(this._responderID, this._measureCallback);   // Paper：过桥
  } else {
    this._responderID.measure(this._measureCallback);              // ref 形式
  }
}

_measureCallback = (left, top, width, height, pageX, pageY) => {
  if (!left && !top && !width && !height && !pageX && !pageY) return;
  this._responderRegion = { bottom: pageY + height, left: pageX, right: pageX + width, top: pageY };
};
```

它要的是"手指滑出多远算取消"：`_isTouchWithinResponderRegion` 拿上面的矩形叠加 `hitSlop` 与
`pressRectOffset` 来判断。target 是原生给的，**按压区的判定是 JS 自己的配置与状态机**，所以框得 JS 自己量。
注意触发点不是按下，而是每次进入激活态（`isInitialTransition || isActivationTransition` 都会重测）——
因为它要的是"判断那一刻"的框。

回调签名能对上：Paper 的 `MeasureOperation` 是 `mCallback.invoke(0, 0, width, height, x, y)`
（前两个参数恒为 0），`Pressability` 正好用 `pageX/pageY` 建矩形。`UIImplementation.measure` 里那句
"called by the implementation of JS touchable interface" 说的就是这件事，**不是命中测试**。

本项目没有 `Pressability`、没有 `hitSlop` / `pressRetentionOffset` / 长按，`onTouchEnd` 直接触发，
所以 `main` 与 `fabric-quickjs` 都没实现 measure，也不缺它。要做真的 `Touchable`，才需要补这条通道。

### 5.3 为什么不在下发 target 时顺手把尺寸带下去

看起来更省，但四个原因让它不划算：

1. **频率不对**：touch 是高频通道（拖动 60~120 event/s，每个都要 JSON 序列化 + 跨线程 + 派发），
   `measure` 是一次性查询（量一次，结果缓存在 `_responderRegion`，之后只做数值比较）。
2. **值会过期**：DOWN 那一刻的框，到手势判定时可能已经变了（键盘弹出、列表滚动、旋转、inset 变化）。
   `measure` 是"用时现问"，读的是最新已提交布局。
3. **协议不该背布局的债**：`targetTag` 是所有 touch 都要的（决定冒泡起点），框只有少数库在少数时刻要；
   `nativeEvent` 是跨两代架构、被所有三方库依赖的公开契约，而 `TouchEvent` 还是池化对象，加字段等于每帧都写一遍。
   更要紧的是，那会让事件系统去依赖布局系统。
4. **坐标系不够用**：`measure`（相对 rootView）/ `measureInWindow`（含状态栏的屏幕坐标）/
   `measureLayout(ancestorTag)`（相对任意祖先）三个方法，一个字段表示不了；而且 measure 返回 DIP
   （`PixelUtil.toDIPFromPixel`），事件里的 `pageX` 是 px。

已经有"顺势推"的机制：`onLayout` —— 布局完成/变化时推一次**相对父容器**的框。它覆盖不了绝对坐标，
也不在手势途中更新，所以替代不了 measure。

到了 Fabric，这件事才真的变便宜：树在 C++ 里，取 metrics 不必过桥，于是"顺手带下来"从"每帧多编码一份几何"
变成了"进程内读一次"。

---

## 6. 与官方 Fabric 的对照

| 本项目 | 官方 RN 0.73 Fabric |
| --- | --- |
| `jsi/jsi.h`（迷你 JSI，只包 QuickJS） | `ReactCommon/jsi`（Hermes/JSC/V8 多实现） |
| `react/fabric/FabricUIManagerBinding.cpp` | `react/renderer/uimanager/UIManagerBinding.cpp` |
| `react/renderer/scheduler/Scheduler.cpp` | `react/renderer/scheduler/Scheduler.cpp` |
| `react/renderer/core/ShadowTree.cpp` | `react/renderer/core/ShadowTree.cpp` |
| `react/renderer/mounting/Differentiator.cpp` | `react/renderer/mounting/Differentiator.cpp` |
| `react/renderer/mounting/MountingTransaction.h` | 同名文件（结构化对象，不走 JSON） |
| `fabric/MountingManager.kt` | `fabric/mounting/MountingManager.java` + `FabricMountingManager` |
| `fabric/ReactSurfaceView.kt` | `ReactSurfaceView` + `SurfaceMountingManager` |
| `ReactFabric.js` | `Libraries/Renderer/implementations/ReactFabric-prod.js` |
| QuickJS | Hermes |
| Yoga 官方源码（静态库） | Yoga 官方源码 |

刻意的简化（都在代码注释里标了）：

1. 持久化模式 → 原地改节点 + `tag → 最新节点` 表；
2. `completeRoot` 传的是根节点（不是 childSet）；
3. C++ → Java 这一跳仍然是 JSON（官方是结构化 JNI 调用）；JS → C++ 已经是 JSI，**没有 JSON**；
4. 事件没有坐标变换、没有 pointer events、没有优先级与批量合并；
5. 没有 `ShadowTreeRegistry` / 多 Surface / 状态更新（`updateState`）；
6. 文本只有单一样式，没有 attributed string；
7. 事件在主线程直接调 QuickJS（官方 Paper 用 `jsHandler.post`、官方 Fabric 用 `EventQueue` + `EventBeat`，两代都跨线程）；
8. JS 侧仍留 `{ tag, type, props, node, parent }` 副本（只服务事件冒泡；官方把 fiber 句柄交给 C++）；
9. 测量不缓存 layout：`ReactTextView.onDraw` 按 View 宽度重建 `StaticLayout`，靠 `TextMeasurementHelper` 的 `ceil(width)+1` 兜底对齐断行；
10. 没有 JS 侧的 `measure` / `measureLayout`（官方供 `Pressability` 与业务代码查询几何用），本项目没有 press 状态机，见 5.1–5.3。

这些简化意味着：**官方 Fabric 的收益不能整体记到本项目头上**，逐项对照见第 7 节。

---

## 7. 和 Paper 版的差别（以及"哪些好处本项目没拿到"）

差别要分两层看：**官方 Paper → 官方 Fabric 换掉了什么**，以及**本项目落地到哪一步**。

| 维度 | 官方 Paper | 官方 Fabric | 本项目当前 |
| --- | --- | --- | --- |
| JS → Native | `MessageQueue` 攒批 + JSON 过桥 | JSI 同步调用 | ✅ 已实现 |
| 影子树 | Java `ReactShadowNodeImpl`（可变） | C++ `ShadowNode`（不可变） | ✅ 已实现 |
| 布局 | Yoga Java 门面 + JNI | Yoga C++（静态库） | ✅ 已实现 |
| 更新计算 | JS 侧算 `manageChildren` | C++ `Differentiator` | ✅ 已实现 |
| 结构提交 | 下标 + tag 列表 | childSet 持久化 | ❌ 原地改 + `tag → 最新节点` 表 |
| 下发 Java | `UIViewOperationQueue` 延迟队列 | 结构化 JNI | ❌ JSON |
| 事件 | `RCTEventEmitter.receiveEvent`（桥 + FIFO 队列） | `EventQueue` + `EventBeat`（同样跨线程） | ❌ 主线程直调 QuickJS |
| 可中断 | 无 | 有（lane + 时间切片） | ❌ `LegacyRoot` |
| JS 引擎 | V8（j2v8） | Hermes | QuickJS（quickjs-ng） |

Paper 版的完整代码在 `main` 分支（`git checkout main` 可取回）。

**为什么官方的 JSON 批量桥会掉帧**：一次交互要经历
"JS 序列化 → 跨线程投递 → 反序列化 → Java 侧再算布局 → 再投递到 UI 线程"，
每一跳都是可观测的延迟；而且整批是 FIFO、没有优先级，手指的触摸会和低优先级更新一起排队。

官方 Fabric 拆掉的是其中的「序列化 / 反序列化」和「Java 侧再算一遍布局」，并把事件改成带优先级、可合并、可同步 flush 的队列 —— **但线程边界仍然存在**（JS 线程 ↔ UI 线程），这点和 Paper 一样。

本项目只走到了这条链路的前半段：JS → C++ 不再序列化、布局在 C++ 里算完；C++ → Java 仍是 JSON，事件仍要跨线程（而且是直接在主线程调 JS，比两代官方都"省"，代价是 QuickJS 被跨线程使用，不安全）。所以"Fabric 更快"这类收益属于官方实现，本项目目前只证明了主干能跑通。

---

## 8. 踩过的坑

1. **NDK 版本**：`:fabric` 必须固定 `ndkVersion '27.2.12479018'`。NDK 25 的 libc++ 没有
   `std::bit_cast` / `std::floating_point`，Yoga 编不过。
2. **Yoga 缺 `<bit>`**：Yoga 用了 `std::bit_cast` 却没 include，NDK 的 libc++ 不间接带出来，
   编译时加 `-include bit`。
3. **Yoga 3.x 是 edge 版 API**：没有 `YGNodeStyleSetPaddingHorizontal`，只有
   `YGNodeStyleSetPadding(node, YGEdgeHorizontal, v)`；`*Auto` 变体只接受两个参数。
4. **CMake 的 GLOB 不跟踪新文件**：新增 .cpp 后如果 1 秒就"失败"，先 `rm -rf .cxx` 重新 configure。
5. **QuickJS 的 magic 回调**：要用 `JS_NewCFunctionMagic(ctx, fn, name, 0, JS_CFUNC_generic_magic, index)`，
   `JS_NewCFunction2` 不支持带 magic。
6. **`appendChild` 丢弃返回值**：ReactFabric 不接 `appendChild` 的返回值，所以父节点的新版本必须
   写回它自己的 wrapper（`replaceHostObjectPayload`）。
7. **props 更新是补丁不是替换**：`cloneNodeWithNewProps` 收到的是 diff，必须先合并旧 props；
   否则 `flex: 1` 会丢，色块塌成一条。
8. **新建节点也要发 layout**：只发 create 不发 layout，View 就没尺寸（白屏）。
9. **`addView` 前先 detach**：同一个子 View 换位置时，不先 `removeView` 会抛异常。

---

## 9. 想继续深入，看这些

- `react/renderer/core/ShadowNode.h` —— 不可变节点，Fabric 的地基；
- `react/renderer/mounting/Differentiator.cpp` —— 世界上最朴素的"树 diff"；
- `FabricUIManagerBinding.cpp` —— 官方 `UIManagerBinding` 的迷你版，能看清 JS 调 C++ 的边界在哪；
- 官方源码：`ReactCommon/react/renderer/`、`ReactAndroid/src/main/jni/react/fabric/`、
  `packages/react-native/Libraries/Renderer/implementations/ReactFabric-prod.js`。