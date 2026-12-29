# MiniRN —— 从零实现的 React Native 简化框架（Fabric / 新架构版）

**一句话**：除了布局引擎 Yoga 用官方源码，其余全部重新实现 —— 类名、方法名、调用链都对着 React Native 官方源码（0.73.x 的 **Fabric / 新架构**）对齐，代码是自己写的。跑在 Android 上，JS 引擎用 QuickJS。

![效果](docs/screenshot.png)

## 这个项目是干什么的

React Native 的机制在真实工程里很难看清：一次点击要跨 JS 线程、UI 线程、JNI、C++ 四层，`ReactAndroid` 加上 `Libraries/` 是几十万行。这个项目把它的**主干抽出来，用三种语言重写了一遍**，目标是四个"能"：

- **能编译、能运行**：在 Android 模拟器/真机上产出真实画面，不是伪代码、不是架构 PPT；
- **能逐行对照**：文件名、类名、方法签名、调用顺序都对齐官方的 Fabric 实现。看到源码里的 `UIManagerBinding.cpp`，就能在这里找到 `FabricUIManagerBinding.cpp`；看到 `Differentiator.cpp`，这里也有一个同名的；
- **能一口气读完**：约 **580 行 JS + 900 行 Kotlin + 2300 行 C++**（不含 QuickJS 与 Yoga 第三方源码），注释里逐处标注"对应 RN 的哪个类"；
- **主干不变形，缺口写明**：JSI 直连、不可变 ShadowNode、C++ 影子树、Yoga 布局、Differentiator、MountingTransaction 都在；但官方的 childSet、结构化 JNI、事件优先级、可中断渲染都没有做。第 4 节把"官方 Fabric 的能力"和"本项目实际实现到哪"分开列，别拿本项目的现状去推 Fabric 的优点。

它跑起来只做一件事：**满屏一个色块，中间一行文字，点文字随机换背景色**。功能刻意压到最小，但这一下点击要穿过整条链路——触摸命中 → C++ 事件分发 → JS `onTouchEnd` → `setState` → 新的 ShadowNode → C++ 布局 + diff → 主线程换色——正好把框架主干全部走一遍。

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

1. **学习 RN 新架构**：把"JSI、ShadowNode、ShadowTree、Yoga、Differentiator、MountingManager"六件事放在一个能在半小时内读完的代码库里。
2. **当实验台**：想验证"Fabric 的 childSet 不实现会怎样""把 Hermes 换成 QuickJS 行不行""不同 diff 策略的代价"这类假设，改几十行就能跑起来看结果。
3. **当讲解提纲**：下面第 2 节的"本项目 ↔ RN 官方"对照表，可以直接拿去讲一次技术分享。

### 不是什么

- **不是可用的框架**，不要拿去做产品：只有 `RCTView` / `RCTText` 两个组件，没有 responder 系统、没有动画、没有导航、没有状态更新（`updateState`），样式只实现了常用子集。
- **不是 RN 的精简版源码**：代码 100% 重新写，只对齐公开的类名与调用形状；没有复制任何 RN 的 Java/JS 实现。
- **不是完整的 Fabric**：持久化模式（childSet）、结构化 JNI、事件优先级、可中断渲染都做了简化，逐项状态见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) 第 6、7 节。

### 三个可以亲眼验证的点

1. **布局是 Yoga 在 C++ 里算的**：logcat 里 `#2 frame=(354,1100,372x74)`，而 `354 = (1080-372)/2`，正是 `alignItems: 'center'` 的解。
2. **JS 到 C++ 没有 JSON**：`createNode` / `appendChild` / `completeRoot` 都是 JSI 同步调用；只有 C++ → Java 这一跳用 JSON 传 mutation。
3. **一次 commit 只发必要的 mutation**：点击后 transaction 里只有 `{"op":"props","tag":3,"props":{"alignItems":"center","backgroundColor":"#3fdd3c","flex":1,"justifyContent":"center"}}`，整棵树重算过，但只有背景色变了。

## 30 秒跑起来

前置：JDK 17+、Android SDK（platform 34 / **NDK 27** / cmake 3.22）、已启动的模拟器或真机、Node 18+。

```bash
npm install
bash run.sh          # 打包 JS → 编译 APK → 安装 → 启动
npm run logs         # 另开一个终端看日志
```

改完 JS 必须重新打包（bundle 是 assets 里的静态文件）：`npm run js && bash run.sh`。

## 目录结构

```
packages/mini-rn/                 JS 侧（≈ RN 的 Libraries/）
  ReactFabric.js                  渲染器 = react-reconciler + Fabric HostConfig
  ReactNative.js                  shim：render(element, rootTag)
  AppRegistry.js                  注册/启动应用
  ReactNativePrivateInterface.js  getFabricUIManager()：拿 C++ 注入的 JSI 对象
  ReactFabricEventEmitter.js      __fabricDispatchEvent：事件进 JS 的唯一入口
  StyleSheet.js / components/     View、Text、样式拍平
app/index.js                      demo：一个色块 + 一行文字
scripts/bundle.mjs                esbuild 打包 → android/app/src/main/assets/

android/app/                      宿主 App（MainActivity，对应 ReactActivity）
android/fabric/                   新架构的核心 module
  src/main/cpp/
    jsi/                          迷你 JSI（只包 QuickJS）
    react/fabric/                 FabricJni.cpp、FabricUIManagerBinding.cpp
    react/renderer/core/          Props、ShadowNode、ComponentDescriptor、ShadowTree
    react/renderer/mounting/      Differentiator、MountingTransaction、MountingManagerBridge
    react/renderer/components/text/  TextMeasurement（JNI 回 Java 量文字）
    react/renderer/scheduler/     Scheduler（startSurface / completeRoot / dispatchEvent）
    third_party/quickjs/          quickjs-ng v0.10.1 源码
  src/main/java/com/minirn/
    fabric/                       ReactHost、ReactSurfaceView、MountingManager、FabricJni
    uimanager/                    ViewManager、ReactStylesDiffMap、PixelUtil
    views/                        ReactViewGroup、ReactTextView 及其 Manager
android/yoga/                     官方 Yoga 源码（Fabric 里以静态库方式编进来）
docs/ARCHITECTURE.md              原理解析（启动时序、一个 commit 的全过程、坑）
```

## 读完顺序

| 顺序 | 文件 | 看什么 |
|---|---|---|
| ① | `packages/mini-rn/ReactFabric.js` | React 怎么被接到平台：HostConfig 的六个钩子 |
| ② | `react/fabric/FabricUIManagerBinding.cpp` | JS 调 C++ 的边界：`createNode` / `appendChild` / `completeRoot` |
| ③ | `react/renderer/core/ShadowNode.h` | 不可变节点，Fabric 的地基 |
| ④ | `react/renderer/core/ShadowTree.cpp` | 一次 commit：建 Yoga 树 → 布局 → diff |
| ⑤ | `react/renderer/mounting/Differentiator.cpp` | 旧树 vs 新树 → mutation 列表 |
| ⑥ | `fabric/MountingManager.kt` | mutation 怎么变成真实 View 的操作 |
| ⑦ | `fabric/ReactSurfaceView.kt` | 尺寸与触摸怎么进来 |

想先建立整体印象，直接读 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)；想先看 JS 侧结果，`npm run preview` 不用模拟器就能跑一遍渲染。

## 1. 一次 commit 的完整旅程

```
JS 线程 (mqt_js)                                      UI 线程 (main)
────────────────────────────────────────────          ────────────────────────────────────────
<App/>  React 调和（react-reconciler）
   │ HostConfig 钩子
   ▼
ReactFabric.createInstance("RCTView", props)
   │ nextReactTag++ → 3
   ▼
nativeFabricUIManager.createNode(3, "RCTView", props, null)      ← JSI，同步
   │  C++：ComponentDescriptor.createShadowNode + 登记 tag → 节点
   ▼
appendChild(父节点, 子节点) ×N                                   ← 每次都是改 C++ 的 ShadowNode
   ▼
resetAfterCommit(container)
   ▼
nativeFabricUIManager.completeRoot(1, rootNode)
   │
   ▼  Scheduler::completeRoot（仍在 JS 线程）
expandWithRegistry(root)          按 tag 拼出最新树
ShadowTree::commit                Yoga 布局 → collectFrames → Differentiator
MountingManagerBridge            ──── JNI（JSON）────►  MountingManager.enqueueMountingTransaction
                                                          │ post 到主线程
                                                          ▼
                                                       applyTransaction：
                                                       create / insert / props / layout / delete
                                                          ▼
                                                       真实 Android View 变化（换色完成）
```

反向（点击）：

```
手指 → ReactSurfaceView.dispatchTouchEvent
     → MountingManager.findTargetTagForTouch(x, y)         命中 tag
     → FabricJni.nativeDispatchEvent(tag, "topTouchEnd", x, y)
     → Scheduler::dispatchEvent → global.__fabricDispatchEvent
     → JS 冒泡找到 onTouchEnd → setState → 新的一次 commit（回到上面）
```

注意这一跳是在**主线程**上直接进 QuickJS 的（`Scheduler::dispatchEvent` 里没有 post、没有 `EventQueue`），与官方"投到 JS 线程再执行"不同，见 4.6。

## 2. 本项目 ↔ RN 官方对照

| 本项目 | 官方 RN 0.73 Fabric | 说明 |
| --- | --- | --- |
| `jsi/jsi.h` | `ReactCommon/jsi` | 只包 QuickJS 的一小部分能力 |
| `FabricUIManagerBinding.cpp` | `react/renderer/uimanager/UIManagerBinding.cpp` | 把方法挂到 global，官方是 HostObject + 属性陷阱 |
| `Scheduler.cpp` | `react/renderer/scheduler/Scheduler.cpp` | 少了任务队列与 `RuntimeScheduler`：更新恒在 JS 线程同步跑完；事件从主线程直调 |
| `ShadowTree.cpp` | `react/renderer/core/ShadowTree.cpp` | 布局 + 提交；官方还要接 commit hook、状态、多 Surface |
| `Differentiator.cpp` | `react/renderer/mounting/Differentiator.cpp` | 官方上千行，这里 150 行 |
| `MountingTransaction.h` | 同名 | 官方是结构化对象，这里序列化成 JSON 给 Java |
| `MountingManager.kt` | `fabric/mounting/MountingManager.java` | 官方还分 SurfaceMountingManager |
| `ReactSurfaceView.kt` | `ReactSurfaceView` | 尺寸 + 触摸 |
| `ReactFabric.js` | `ReactFabric-prod.js` | 官方是编译产物，这里是源码 |
| QuickJS | Hermes | 引擎可替换件 |

## 3. 刻意的简化（都写在代码注释里）

1. **持久化模式 → 原地改节点**：官方 `appendChild` 返回 childSet、节点不可变共享；这里"原地改"再靠 `tag → 最新节点` 表在提交时重接树。
2. **`completeRoot` 传根节点**，不是 childSet。
3. **C++ → Java 仍是 JSON**（官方是结构化 JNI）；但 **JS → C++ 已经是 JSI，没有 JSON**。
4. **事件简化**：只做 `topTouchStart/End/Cancel`，没有坐标变换、pointer events、事件优先级与合并。
5. **没有 `updateState`**：`useState` 走 props diff，不走 Fabric 的 state 通道。
6. **文本单一样式**：`<Text>` 的子节点在 JS 侧拍平成 `text` 属性，没有 attributed string。
7. **根是 `LegacyRoot`**：`createContainer(container, 0, ...)`，所有更新恒为 `SyncLane`、走 `workLoopSync`，因此没有时间切片、没有抢占、没有可中断；也没有接 `RuntimeScheduler`。要开并发，得先把 HostConfig 改成 childSet 模型（只记录、不落树），否则半成品树无法丢弃。
8. **事件在 UI 线程直接进 QuickJS**：官方 Paper 用 `jsHandler.post` 投递，官方 Fabric 用 `EventQueue` + `EventBeat` 投递，两代都跨线程；这里为了省事直接在主线程 `runtime_->call`，属于偏离官方线程模型的写法（`ReactHost.kt:55` 未 post）。
9. **JS 侧仍留 host 副本**：`instance = { tag, type, props, node, parent }`，`props/parent` 只用于事件冒泡；官方 Fabric 把 fiber 句柄交给 C++，事件在 fiber 树上找。
10. **没有 JS 侧的 `measure` / `measureLayout`**：官方用它给 `Pressability` 算按压区、给业务算浮层坐标；本项目没有 press 状态机，也不做浮层定位，所以没实现（详见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) 5.2）。

## 4. Paper vs Fabric：官方怎么做，本项目做到哪一步

这一节最容易写歪：拿本项目的**现状**去比 Paper，会得出"Fabric 更快"的结论，但那些好处大多属于**官方 Fabric**，本项目并没有实现。所以先分清三层：

1. **官方 Paper**：JS 侧攒命令 + JSON 过桥，影子树在 Java/Kotlin，Yoga 走 Java 门面 + JNI。
2. **官方 Fabric**：影子树搬进 C++ 且不可变、JS 用 JSI 直连、commit 时才算出 mutation；在这之上还有 childSet 持久化、事件优先级、可中断渲染。
3. **本项目**：只实现了第 2 条的**主干**（ShadowNode / ShadowTree / Yoga / Differentiator / MountingTransaction / JSI 绑定），其余按"能跑通就够"的标准简化掉了。

| 维度 | 官方 Paper | 官方 Fabric | 本项目当前 |
| --- | --- | --- | --- |
| JS → Native | `MessageQueue` 攒批 + `JSON.stringify` | JSI 同步函数调用，无序列化 | ✅ 已实现 |
| 影子树 | Java `ReactShadowNodeImpl`，可变 | C++ `ShadowNode`，不可变 | ✅ 已实现 |
| 布局 | Java `YogaNode` 门面 + 每属性一次 JNI | Yoga C++ 静态库 | ✅ 已实现 |
| JS 侧状态 | host 实例带 `props/children/parent` 副本 | 只留节点指针，事件走 fiber 树 | ⚠️ 仍保留 `props/parent` 副本（只为事件冒泡） |
| 更新计算 | JS 算出 `manageChildren` 指令 | C++ `Differentiator` 比对新旧树 | ✅ 已实现（5 趟扫） |
| 结构提交 | 下标 + tag 列表 | childSet 持久化，`completeRoot(surfaceId, childSet)` | ❌ 简化成"原地改节点 + `tag → 最新节点`表" |
| 下发到 Java | `UIOperation` 队列 | 结构化 JNI 直调 `MountingManager` | ❌ 仍是 JSON 字符串 |
| 事件 | 桥调用 + FIFO 批队列 | `EventQueue` + `EventBeat` 投到 JS 线程，带优先级、可同步 flush | ❌ UI 线程直调 QuickJS，无线程切换、无优先级 |
| 渲染可中断 | 不支持 | 具备（lane + 时间切片） | ❌ `LegacyRoot`，恒 `SyncLane` |
| JS 引擎 | V8（j2v8）/ Hermes | Hermes | QuickJS（可替换件，不改变架构） |

下面每个小节都是三段式：**官方 Paper 怎么做 → 官方 Fabric 怎么做 → 本项目现在在哪**。

### 4.1 同一次更新的旅程

官方 Paper（7~8 次转换，每一跳都是可观测延迟）：

```
setState
  → reconciler 跑完，HostConfig 钩子把变化翻成 UIManager.createView / updateView / manageChildren
  → UIManager.js 把调用塞进 MessageQueue
  → resetAfterCommit: JSON.stringify 整批（字符串）
  → 桥: 跨线程投递
  → Native: JSON.parse 后分发到 UIManagerModule
  → Java 影子树 ReactShadowNodeImpl 就地改 + 重新算 Yoga
  → dispatchViewUpdates: 生成 UIOperation 队列，在 UI 线程逐条 execute
  → 真实 View 变化
```

官方 Fabric（3 段）：

```
setState
  → reconciler 跑完，HostConfig 钩子直接调 nativeFabricUIManager.createNode / cloneNodeWithNewProps / appendChild
  → completeRoot: C++ 里 Yoga 布局 + Differentiator 算 mutation
  → MountingManager: 结构化 JNI，逐条 mutation 直接落到 View
```

**本项目**：前两段与官方一致（JSI 直调、C++ 里算 mutation）；最后一段**不是**结构化的——C++ 把 mutation 序列化成 JSON 字符串，Kotlin 再 `JSONObject` 解析后逐条应用。所以"省掉的全部开销"在本项目里只省掉了一半。

### 4.2 JS → Native：攒批 JSON vs 同步调用

官方 Paper 的出口只有一条（`packages/mini-rn/MessageQueue.js`，`main` 分支）：

```js
export function enqueueNativeCall(module, method, args) {
  queue.push([module, method, args]);          // 只登记，不执行
}

export function flushedQueue() {
  if (queue.length === 0) return;
  const calls = queue;
  queue = [];
  nativeFlushQueueImmediate(JSON.stringify({ batchId: ++batchId, calls }));   // 字符串过桥
}
```

官方 Fabric 的 HostConfig 钩子直接就是 C++ 调用（本项目 `packages/mini-rn/ReactFabric.js` 与官方形状一致）：

```js
createInstance(type, props) {
  const tag = nextReactTag++;
  const node = getFabricUIManager().createNode(tag, type, createPayload(props), null);
  const instance = { tag, type, props, node, parent: null };   // node 是 C++ 节点的 JS 包装
  registerNode(instance);
  return instance;
}
```

C++ 侧对应（`react/fabric/FabricUIManagerBinding.cpp`）：

```cpp
// createNode(tag, viewName, props, instanceHandle)
const int tag = static_cast<int>(args.at(0).asNumber());
const std::string viewName = args.at(1).asString();
Props props = propsFromJsValue(runtime, args.at(2), nullptr);
auto node = scheduler.createNode(tag, viewName, std::move(props));
return valueFromNode(runtime, std::move(node));      // 包成 host object 交回 JS
```

差别不只是"快"：Paper 交回给 JS 的是 **tag（数字）**，JS 只能拿 tag 去猜 native 的现状；Fabric 交回的是 **C++ 节点的引用**，JS 下次可以把它直接传回来改。

**本项目**：这一跳 ✅ 已实现，`createNode / cloneNodeWithNewProps / appendChild / completeRoot` 全部走 JSI，没有 JSON。

### 4.3 影子树：可变 Java 树 vs 不可变 C++ 树

官方 Paper 的影子树是 Java 对象，父子关系就地增删（`ReactShadowNodeImpl.kt`，`main`）：

```kotlin
val yogaNode: YogaNode = YogaNodeFactory.create()

fun addChildAt(child: ReactShadowNodeImpl, index: Int) {
    children.add(index, child)
    child.parent = this
    yogaNode.addChildAt(child.yogaNode, index)      // 改结构 = 直接改这棵树
}
```

官方 Fabric 的节点是 `const` 的，改任何东西都返回新节点（本项目 `react/renderer/core/ShadowNode.h`）：

```cpp
SharedShadowNode cloneWithProps(Props props) const { return clone(std::move(props), children_); }
SharedShadowNode cloneWithChildren(ShadowNodeList children) const { return clone(props_, std::move(children)); }
```

不可变带来两个后果：**结构不用"两份账对下标"**，以及 **半成品树可以被丢弃**（并发渲染的地基）。

**本项目**：不可变 ✅ 已实现（`clone/cloneWithProps/cloneWithChildren`）；但**提交方式仍不是官方的 childSet**——`appendChild` 直接把子节点拍进父节点并改名树，靠 `tag → 最新节点` 表在 `completeRoot` 时重接（见 4.5）。所以"可以丢半成品树"这个前提在本项目里**并不成立**。

### 4.4 布局：Java 门面 + JNI vs C++ 直连

官方 Paper 的布局入口在 Java（`UIImplementation.kt` / `ReactShadowNodeImpl.kt`）：

```kotlin
fun createView(tag: Int, className: String, rootTag: Int, props: ReactStylesDiffMap?) {
    val viewManager = viewManagerRegistry.get(className)
    val shadowNode = viewManager.createShadowNodeInstance()
    shadowNode.reactTag = tag
    shadowNode.rootTag = rootTag
    shadowNode.viewClassName = className
    shadowNode.updateProperties(props)          // 每个属性都会走一遍 Yoga 的 JNI 门面
    shadowNodeRegistry.addNode(shadowNode)
    operationsQueue.enqueueCreateView(className, tag, props)
}

// 批末统一算一遍
private fun updateViewHierarchy() {
    for (rootTag in shadowNodeRegistry.getRootTags()) {
        val root = shadowNodeRegistry.getNode(rootTag) ?: continue
        if (root.widthMeasureSpec <= 0f || root.heightMeasureSpec <= 0f) {
            Log.w(TAG, "根节点 $rootTag 尺寸还没准备好，跳过布局")
            continue
        }
        root.calculateLayout()                      // -> yogaNode.calculateLayout(w, h)
        root.dispatchUpdates(0f, 0f, operationsQueue)   // frame -> UpdateLayoutOperation
    }
}
```

官方 Fabric 的布局在 C++ 里一次做完（本项目 `ShadowTree.cpp`）：

```cpp
YGNodeRef buildYogaNode(const ShadowNode& node, ...) {
  YGNodeRef yogaNode = YGNodeNewWithConfig(config);
  YGNodeSetContext(yogaNode, const_cast<ShadowNode*>(&node));   // measure 回调能拿回 props
  ...
}

RectMap ShadowTree::calculateLayout(const SharedShadowNode& root, LayoutConstraints c) {
  YGNodeRef rootYoga = buildYogaNode(*root, *registry_, config, density_, yogaNodes);
  YGNodeCalculateLayout(rootYoga, c.width, c.height, YGDirectionLTR);
  RectMap frames;
  collectFrames(*root, rootYoga, 0, 0, frames);               // 相对坐标累加成绝对坐标
  return frames;
}
```

关键差别：Paper 每个 `setStyle` 都是一次 JNI 调用，节点多了就是成千上万次跨界；Fabric 把整棵树的属性设置和布局都在 C++ 内部完成，没有 JNI。

测量要分两种情况，别混：

- **布局期的文本测量，两边都是同步的**。Paper 是 Yoga 的 Java measure 回调（`ReactTextShadowNode` → `TextLayoutManager` → `StaticLayout`），Fabric 是 `YGNodeSetMeasureFunc` 回调进 JNI 到 `TextMeasurementHelper`。区别只是路径长短，不是同步/异步。
- **JS 主动问尺寸**（官方 `ref.measure()`）才是真差别。Paper 必须发一次 native 调用、结果再回调回 JS，至少晚一帧；Fabric 的树在同一进程的 C++ 里，JS 具备**同步读取**的可能。注意官方公开的 `measure()` 仍保留回调形式，真正吃到同步红利的是走 JSI 直接读的库（Reanimated 的同步测量就是这条路）。

顺带说清两个容易混的点：**触摸命中不在 JS 做**（`JSTouchDispatcher` → `TouchTargetHelper` 在原生侧算出 `targetTag` 再下发），所以 JS 不是为了找 target 才 measure；官方 JS 里那次 `measure` 来自 `Pressability`，量的是"按压区"（`hitSlop` / `pressRetentionOffset` 判滑出是否取消）。为什么不干脆在事件里带上尺寸、而要反过来问一次，见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) 5.1–5.3。

**本项目**：C++ 布局 ✅ 已实现；测量侧加了一条兜底（`ceil(intrinsicWidth) + 1`，让 `StaticLayout` 的整 px 断行和 `paint.measureText` 的浮点宽度对齐，避免最后一个词被挤到下一行）；但**没有**官方的 layout 缓存，`ReactTextView.onDraw` 仍会按 View 宽度重建一次 `StaticLayout`。JS 侧的同步 `measure` 没有暴露。

### 4.5 视图挂载：操作队列 vs MountingTransaction

官方 Paper 先攒一堆 `UIOperation`，再在批末逐条执行（`UIViewOperationQueue.kt`）：

```kotlin
fun dispatchViewUpdates(batchId: Int) {
    for (operation in operations) {
        operation.execute()          // createView / updateProperties / manageChildren / updateLayout
    }                                // （真实代码外面还有 isEmpty 早退和 try/catch）
    operations.clear()
}
```

官方 Fabric 的下发单位是一次 commit，而且**是结构化 JNI 直调** Java 侧的 `MountingManager` 方法；本项目的对应物是：

```kotlin
fun enqueueMountingTransaction(json: String) {
    mainHandler.post { applyTransaction(json) }      // 一次提交 = 一串 mutation
}
```

谁生成 mutation 也不同：Paper 是 **JS 侧 diff** 出 `manageChildren(父 tag, 删哪些下标, 加哪些 tag, 加在哪)`；Fabric 是 **C++ 的 `Differentiator`** 拿着新旧两棵完整树自己算（`create / insert / props / layout / delete`），JS 只负责说"根节点是这个"。

**本项目**：`Differentiator` ✅ 已实现（五趟扫）；但下发**仍是 JSON**，而且 `MountingManager` 不看 `revision`——官方会丢弃过期的 revision，本项目照单全收。

### 4.6 事件：官方两代都跨线程，本项目的捷径是偏差

官方 Paper 的事件走桥，参数序列化两次、调 JS 还要拼源码 eval（`RCTEventEmitter.kt` / `V8Executor.kt`，`main`）：

```kotlin
// RCTEventEmitterImpl
override fun receiveEvent(targetTag: Int, eventName: String, params: JSONObject) {
    val args = JSONArray().put(targetTag).put(eventName).put(params)
    catalystInstance.callFunction("RCTEventEmitter", "receiveEvent", args.toString())
}

// CatalystInstanceImpl：先排到 JS 线程
fun callFunction(module: String, method: String, argsJson: String) {
    jsHandler.post { executor?.callFunction(module, method, argsJson) }
}

// V8Executor：拼成一段 JS 源码再执行
val script = "globalThis.__fbBatchedBridge.callFunctionReturnFlushedQueue(" +
    JSONObject.quote(module) + "," + JSONObject.quote(method) + "," + JSONObject.quote(argsJson) + ")"
runtime.executeVoidScript(script)
```

官方 Fabric 的路径**也跨线程**，只是换了副产品：

```
ReactRootView.dispatchTouchEvent（主线程）
  → JSTouchDispatcher → FabricEventDispatcher.dispatchEvent(...)（native 方法）
  → C++ EventDispatcherImpl::dispatchEvent(event, eventPriority)
      → EventQueue 入队（按优先级排队，Continuous 类可合并/丢弃）
      → eventBeat->induce()                     投到 JS 线程（AndroidEventBeat）
  → JS 线程：flush 队列 → 调 JS 里的监听函数
```

它真正省掉的是：JSON 序列化、拼字符串 eval、以及"FIFO 没有优先级"这三件事；换来的是 typed event 对象、可合并的连续事件（滚动）、以及 discrete 事件可走同步 flush（阻塞 UI 线程等 JS 处理完，点输入框键盘不会晚一帧）。

**本项目**：`ReactSurfaceView.dispatchTouchEvent` → `nativeDispatchEvent` → `Scheduler::dispatchEvent` → `runtime_->call(...)`，**全程在主线程上直接调 QuickJS**：

```cpp
// Scheduler.cpp
auto global = runtime_->globalObject();
auto dispatcher = runtime_->getProperty(global, "__fabricDispatchEvent");
if (!dispatcher.isObject()) return;

const std::string payload = "{\"x\":" + std::to_string(x) + ",\"y\":" + std::to_string(y) + "}";
runtime_->call(dispatcher, {runtime_->createNumber(tag),
                            runtime_->createString(eventName),
                            runtime_->createString(payload)});
```

这是本项目**偏离官方最远的一处**：既没有 Paper 的桥队列，也没有 Fabric 的 `EventQueue` + `EventBeat`，而是"省掉线程切换"的捷径。代价是 QuickJS 的 `JSContext` 被主线程和 `mqt_js` 线程同时使用，而 QuickJS（以及官方 JSI runtime）都不是线程安全的。已记录在待修清单里。

### 4.7 线程模型

| | 官方 Paper | 官方 Fabric | 本项目 |
| --- | --- | --- | --- |
| JS 跑在哪 | `mqt_js` 线程 | JS 线程（`RuntimeExecutor`） | `mqt_js` 线程 |
| 布局算在哪 | native modules 线程（Java 影子树） | JS 线程上的 C++ | `mqt_js` 线程上的 C++ |
| 事件从哪进 JS | `jsHandler.post` 投递 | `EventBeat` 投递 | 主线程直接调（无线程切换） |
| View 改在哪 | UI 线程（`UIOperation`） | UI 线程（结构化 JNI） | UI 线程（JSON post） |

### 4.8 官方 Fabric 的收益，与本项目的取舍

**官方 Fabric 的收益**（这些是架构层面的，不依赖具体实现细节）：

- **一份树**：不再有「JS 侧 host 副本 / 原生影子树 / 真实 View」互相追平的老问题。
- **JS 能同步拿到尺寸**：树在 C++ 里，`measure` 不必再走桥往返。
- **主线程更轻**：props diff 从 JS 搬到 C++，mutation 更少（大列表局部更新尤其明显）。
- **可中断**：不可变树 + revision 才让 lane / 时间切片成为可能。

**本项目实际拿到了什么**：

| 收益 | 本项目 |
| --- | --- |
| 一份树 | ✅（`ShadowNode` 是唯一真相，JS 只持指针） |
| JS → C++ 无 JSON | ✅ |
| 精确 mutation | ✅（但下发仍是 JSON） |
| 无 JNI 往返的布局 | ✅ |
| childSet / 可丢半成品树 | ❌ 靠 `tag → 最新节点` 表兜 |
| 结构化 JNI 下发 | ❌ |
| 事件优先级 / 同步 flush | ❌ |
| 可中断渲染 | ❌ `LegacyRoot` |
| JS 侧同步 measure | ❌ 未暴露 |

**代价**（这部分与官方一致）：调试变难（C++ 断点、`-O2` 行号，本项目 Debug 已改 `-O0 -g3`）；原生组件要包成 `ComponentView` 才能上屏；体积变大（QuickJS + Yoga + 渲染层全静态进一个 `.so`）。

一句话：**本项目证明了 Fabric 的主干能在几千行里跑通，并不等于它已经拿到了 Fabric 的性能与调度能力**。要拿好处，得先把 childSet、结构化 JNI、事件调度、并发模式这四块补上。

Paper 版完整代码在 `main` 分支：`git checkout main` 可取回。

## 5. 常见问题

**为什么 JS 引擎换成 QuickJS？** Hermes 源码 clone 超时、官方 aar 缺 libjsi，而我们只需要"能跑 React"的 ES2020 引擎。引擎在架构上是可替换件：`jsi::Runtime` 就是那层抽象。

**为什么还需要 Yoga？** 布局必须由 C++ 做（Fabric 的要点之一），Yoga 是官方实现，直接用它比自写 flex 更真实。

**为什么 `libfabricjni.so` 有 13MB？** QuickJS + Yoga + 自写渲染层全静态编进一个 .so，Debug 关掉优化（`-O0 -g3`）后更大；非 Debug 用 `-O2` 再 strip 会小很多。

**改 C++ 后编译 1 秒就失败？** CMake 的 GLOB 不跟踪新增文件，`rm -rf android/fabric/.cxx` 再编。

更细的原理与踩坑记录见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。