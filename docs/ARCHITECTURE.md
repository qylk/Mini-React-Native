# MiniRN 原理详解

这份文档只讲"为什么这么写"。所有类名、方法名都对齐 React Native 官方源码（0.73.x，Paper 老架构），
所以你可以一边看这里，一边在 RN 源码里搜同名类。

- [0. 全局视角](#0-全局视角)
- [1. 启动时序](#1-启动时序)
- [2. JS 侧：React 是怎么被"接"到原生上的](#2-js-侧react-是怎么被接到原生上的)
- [3. 桥协议](#3-桥协议)
- [4. 原生侧：三个对象、三棵树](#4-原生侧三个对象三棵树)
- [5. 布局：LayoutShadowNode 与文本测量](#5-布局layoutshadownode-与文本测量)
- [6. mount：UpdateLayoutOperation 到真实 View](#6-mountupdatelayoutoperation-到真实-view)
- [7. 反向通道：事件](#7-反向通道事件)
- [8. 单位：dp 与 px](#8-单位dp-与-px)
- [9. 踩过的坑](#9-踩过的坑)
- [10. 新旧架构的模块对照](#10-新旧架构的模块对照)
- [11. 想继续深入，看这些](#11-想继续深入看这些)

---

## 0. 全局视角

RN 的核心不是"用 JS 写 App"，而是一个**跨语言 UI 框架的通用架构**：

```
声明式 UI (JS)  ──调和/差异──▶  平台无关的中间表示  ──布局──▶  平台视图树
     React                    Shadow Tree + Yoga            android.View
```

四件事分开做，才可能流畅：

1. **算差异**（JS 线程）：React 只告诉我们"节点 3 的 style 变了"。
2. **传输**（桥）：差异被序列化成一批命令，跨线程送过去。
3. **算布局**（Yoga）：flex 样式被解成每个盒子的 x/y/w/h。**不在 JS 里做**，所以 JS 卡住不会拖住布局。
4. **上屏**（UI 线程）：把 frame 写给真实平台视图。

RN 把第 2~4 步分别封在 `CatalystInstance` / `UIImplementation` / `NativeViewHierarchyManager` 里，
本项目是同样的分层，只是每一层都薄到能一口气读完。

---

## 1. 启动时序

```
MainActivity.onCreate
 ├─ ReactInstanceManager(context)                 ← 总装配（构造函数里就把整条链建好）
 │    ├─ ViewManagerRegistry([ReactViewManager, ReactTextViewManager])
 │    ├─ NativeViewHierarchyManager(registry)     改真实 View 的那一层
 │    ├─ UIViewOperationQueue(nvhm)               存视图操作
 │    ├─ UIImplementation(registry, queue)        改影子树 + 排操作
 │    ├─ ReactRootView(context)                   根视图，id = 1
 │    ├─ UIManagerModule(uiImplementation, rootView)   JS 命令的落点
 │    ├─ CatalystInstanceImpl { V8Executor() }    桥 + 引擎
 │    ├─ RCTEventEmitterImpl(catalyst)            事件出口
 │    ├─ JSTouchDispatcher(emitter, nvhm)         触摸 -> JS 事件
 │    ├─ rootView.onRootViewSizeChanged = uiManagerModule.updateRootView(...)
 │    └─ uiManagerModule.addRootView()            registerRootView(rootView, 1)
 ├─ setContentView(reactRootView)                 挂到窗口上（此时白屏）
 └─ reactInstanceManager.start("MiniRNApp", bundle)
      │  post 到 mqt_js 线程
      ├─ V8.createV8Runtime()
      ├─ registerJavaMethod("nativeFlushQueueImmediate")   JS → Native
      ├─ registerJavaMethod("__fbLog")
      ├─ loadApplicationScript(bundle)                     bundle 里注册组件
      └─ callFunction("AppRegistry", "runApplication", '["MiniRNApp",{"rootTag":1}]')
            │  JS 侧
            ├─ AppRegistry.runApplication(appKey, {rootTag})
            ├─ ReactNative.render(<App/>, rootTag)
            │    React 调和 → HostConfig 钩子 → UIManager 命令进队列
            └─ resetAfterCommit → flushedQueue() → nativeFlushQueueImmediate(json)
                  │  回到主线程
                  └─ CatalystInstanceImpl.onFlushFromJs
                       ├─ 逐条 UIManagerModule.invoke(...)
                       ├─ 全部完成后 onBatchComplete()
                       └─ UIImplementation.dispatchViewUpdates(batchId)
                            ├─ calculateLayout()        Yoga 算一遍
                            ├─ dispatchUpdates()        每个节点排一个 UpdateLayout
                            └─ UIViewOperationQueue 依次 execute()
```

两种时序要点：

- **`addRootView` 早于 JS 启动**：根影子节点必须先存在，JS 才有地方挂东西。
- **根视图尺寸是"晚到"的**：`onSizeChanged` 触发 `updateRootView` + `onBatchComplete()`，
  所以在 JS 跑起来之前，日志里会先出现一两次 `calculateLayout(1080x1454)` 这种"空树布局"。

---

## 2. JS 侧：React 是怎么被"接"到原生上的

### 2.1 HostConfig：React 的"平台插座"

`ReactNativeRenderer.js` 导出的 `hostConfig` 是 React 唯一认识的平台接口。
React 内部（`ReactFiberCompleteWork` / `ReactFiberCommitWork`）在合适的时机调这些钩子，
我们的实现就是"发一条命令"：

| 钩子 | 什么时候被调 | 我们做什么 |
| --- | --- | --- |
| `createInstance(type, props)` | `beginWork` 遇到新 host 组件 | `allocateTag()` → `UIManager.createView(tag, type, rootTag, createPayload(props))` |
| `appendInitialChild` / `appendChild` | 首次 mount / 结构变化 | 改 JS 侧 children 数组 + `UIManager.manageChildren(...)` |
| `prepareUpdate(inst, type, old, new)` | 怀疑 props 变了 | `node.props = newProps`（留住函数）+ `diffPayload()` 返回差异 |
| `commitUpdate(...)` | commit 确认要改 | `UIManager.updateView(tag, type, payload)` |
| `resetAfterCommit()` | 整个 commit 结束 | `flushedQueue()` ← **批量就发生在这里** |

写的时候必须注意的三点：

1. **钩子里的 `this` 是丢的**。React 会把函数单独取出来调用，所以 `appendChild` 等必须是模块级独立函数。
2. **`shouldSetTextContent` 返回 `false`**：我们让 `<Text>` 在 JS 层就把 children 拍平成 `text` prop，
   所以不需要 React 帮忙生成文本节点（RN 走另一条路：文本有独立的 shadow node）。
3. **必须提供 `scheduleMicrotask`**。react-reconciler 0.29 用它排微任务，缺了就崩在 `ab is not a function`。
   裸 V8 有 `Promise`，一句 `Promise.resolve().then(cb)` 就够。

### 2.2 host 节点：JS 侧的"影子"

```js
{ tag, type, props, children, parent }
```

它**不对应任何原生对象**，只做三件事：记住 `tag`（命令里的身份）、记住 `children` 顺序
（`manageChildren` 用的是**下标**，而下标只有 JS 知道）、记住 `props`（事件回调 + 下次 diff 的旧值）。

这也解释了一个常被误解的点：**tag 是 JS 分配的**（`allocateTag` 从 2 开始），根视图的 tag 才是 Native 给的 1。

### 2.3 哪些 props 过桥

`createPayload(props)` —— 对应 RN 的 `ReactNativeAttributePayload.create`：

- `style` 先 `StyleSheet.flatten` 拍平，再逐键取出；
- **函数一律丢掉**（`onTouchStart` 这类只活在 JS 的 host 节点上，事件回来时按 tag 找节点取函数）；
- `null` / `undefined` 丢掉；
- 其余（`text`、`color`、`flex`…）原样过桥。

所以"JS 传了 props、原生只收到一部分"是设计，不是 bug。

---

## 3. 桥协议

### 3.1 JS → Native

一次 commit = 一个批次，payload 形状：

```jsonc
{
  "batchId": 1,
  "calls": [
    ["UIManager", "createView", [2, "RCTText", 1, {"color":"#FFFFFF","fontSize":24,"fontWeight":"700","text":"Hello MiniRN"}]],
    ["UIManager", "createView", [3, "RCTView", 1, {"flex":1,"backgroundColor":"#3B6BFF","alignItems":"center","justifyContent":"center"}]],
    ["UIManager", "manageChildren", [3, [], [], [2], [0], []]],
    ["UIManager", "manageChildren", [1, [], [], [3], [0], []]]
  ]
}
```

- `MessageQueue.enqueueNativeCall(module, method, args)` 只往 `queue` 里塞；
- `flushedQueue()` 才 `JSON.stringify` 后调 Native 注入的 `nativeFlushQueueImmediate`；
- RN 会把 module/method 换成数字 id 再序列化，我们直接传字符串（更易读）。

三个 UI 方法的签名严格照抄 RN：

```
createView(int tag, String className, int rootViewTag, ReadableMap props)
updateView(int tag, String className, ReadableMap props)
manageChildren(int viewTag, int[] moveFrom, int[] moveTo,
               int[] addChildTags, int[] addAtIndices, int[] removeFrom)
```

`manageChildren` 用下标而不是对象引用，是因为**原生侧不认识 JS 的对象**；两边各维护一份有序
children 列表，靠"下标 + tag"对齐。删除必须按**降序**删，否则前面删一个、后面全错位。

### 3.2 Native → JS

唯一入口，名字和 RN 完全一致：

```js
globalThis.__fbBatchedBridge.callFunctionReturnFlushedQueue('RCTEventEmitter', 'receiveEvent', '[2,"topTouchStart",{...}]')
```

语义也一样：**调完顺手把 JS 攒下的命令刷回 Native**（所以 Native 主动调 JS 之后，
JS 如果顺手改了状态，这一批也会跟着回来）。

### 3.3 为什么必须序列化

`nativeFlushQueueImmediate` 的参数是字符串而不是对象，原因只有两个：

- **跨线程**：V8 堆上的对象不能给主线程的 Java 直接引用；
- **跨语言**：Java 拿不到 JS 的闭包、原型链、`Map`。

RN 里所有"参数必须可序列化"的限制（不能传函数、不能传循环引用、事件参数只能是基础类型）都源自这里。
新架构（JSI）把这一步换成 C++ 直接持有对象，这就是 Fabric 快的一个原因。

---

## 4. 原生侧：三个对象、三棵树

收到一批命令后，实际发生的事分在两个阶段，对应两个对象：

| 阶段 | 对象 | 干什么 |
| --- | --- | --- |
| 命令到达时 | `UIImplementation` | 只改**影子树**、往队列里排**视图操作**。不碰像素 |
| 批次结束时 | `UIViewOperationQueue` | 依次执行操作，由 `NativeViewHierarchyManager` 改**真实 View** |

中间还有一个"第三棵树"：**Yoga 树**。`ReactShadowNodeImpl.addChildAt` 里两个动作必须一起做：

```kotlin
children.add(index, child)                      // ① 影子树的 children（顺序 = JS 的顺序）
yogaNode.addChildAt(child.yogaNode, index)      // ② Yoga 子树（布局用）
```

真实 View 树则在 `NativeViewHierarchyManager.manageChildren` 里由 `ViewGroup.addView(view, index)` 维护。

**三棵树必须同构**。第一版只改了 ① 和 ③、忘了 ②，结果 View 都在但 Yoga 树是空的，
`calculateLayout` 什么都算不出来，所有盒子 0×0 —— 屏幕一片白。这是整个项目最值得记住的 bug：
**布局结构和显示结构是两套东西，必须同步维护**。

### 4.1 影子节点

```kotlin
open class ReactShadowNodeImpl {
  var reactTag: Int
  var rootTag: Int
  var viewClassName: String
  var isRootNode: Boolean
  val yogaNode: YogaNode = YogaNode.create()
  var widthMeasureSpec / heightMeasureSpec: Float   // 根节点用：可用空间
  fun addChildAt(child, index) / removeChildAt(index)
  open fun updateProperties(props: ReactStylesDiffMap?)   // 子类分流
  fun calculateLayout()                            // 只在根上调用
  fun dispatchUpdates(absoluteX, absoluteY, queue)  // 递归排 UpdateLayout
}
```

`LayoutShadowNode` 才是"吃属性"的那一层，方法名和 RN 一样（`setWidth(Dynamic)`、`setFlex(float)`…），
统一在 `when (key)` 里按 dp → px 之后调 Yoga。**这就是"样式 → Yoga"的全部魔法**。

### 4.2 视图操作队列

`UIViewOperationQueue` 里有四个内部类，和 RN 一一对应，`dispatchViewUpdates(batchId)` 时按序执行：

| Operation | 落到 NVHM 的哪个方法 |
| --- | --- |
| `CreateViewOperation` | `createView(tag, className, rootTag, initialProps)` → `view.id = tag` |
| `UpdatePropertiesOperation` | `updateProperties(tag, className, props)` |
| `ManageChildrenOperation` | `manageChildren(tag, removeAt, viewsToAdd, tagsToDelete)` |
| `UpdateLayoutOperation` | `updateLayout(parentTag, tag, x, y, w, h)` |

**顺序很重要**：先建、再改属性、再改结构、最后写 frame。
反过来就会 layout 一个还不存在的 View。

---

## 5. 布局：LayoutShadowNode 与文本测量

### 5.1 样式 → Yoga

| JS 样式 | Yoga API |
| --- | --- |
| `flexDirection: 'row'` | `setFlexDirection(YogaFlexDirection.ROW)` |
| `justifyContent: 'center'` | `setJustifyContent(YogaJustify.CENTER)` |
| `flex: 1` | `setFlex(1f)` |
| `width: '50%'` | `setWidthPercent(50f)` |
| `width: 'auto'` | `setWidthAuto()` |
| `margin: 'auto'` | `setMarginAuto(edge)` |
| `position: 'absolute'` | `setPositionType(ABSOLUTE)` |

注意 `alignItems` 默认是 **stretch**（flexbox 的规矩），所以 demo 里蓝色 View 不写 `width: '100%'` 也能横向撑满。

### 5.2 文本为什么必须回调

Yoga 是纯布局引擎，它**不知道"Hello MiniRN"这几个字母有多宽**。所以：

1. `ReactTextShadowNode` 在构造时 `yogaNode.setMeasureFunction { … }`；
2. Yoga 算到它时，把"可用宽度 + 模式"回调进来；
3. 我们用 `TextPaint` + `StaticLayout` 真量一次，`YogaMeasureOutput.make(w, h)` 还回去。

```
measureText("Hello MiniRN") -> 372x73 (avail=1080.0, mode=AT_MOST)
```

`AT_MOST` 表示"最多给你 1080px"，文字没超，所以量出 372px。

两个细节：

- **文本节点更新内容后要手动 `yogaNode.dirty()`** —— 父类看不到"字符串变了"这件事。
- **测量和绘制必须用同一套排版**，所以 `TextLayoutManager.buildLayout()` 被两边共用；
  否则会出现"量出来 372、画出来被截断"的问题。

### 5.3 `onLayout` 为什么是空的

```kotlin
override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = Unit
```

因为位置是 Yoga 算好后由 `NativeViewHierarchyManager.updateLayout` 直接 `view.layout(...)` 写进去的。
Android 的 `onLayout` 如果照着 `MeasureSpec` 再排一遍子视图，就会把 Yoga 算好的 frame 覆盖掉。
`onMeasure` 同理，直接 `setMeasuredDimension(MeasureSpec.getSize(...))` —— **布局权威只有 Yoga 一个**。

---

## 6. mount：UpdateLayoutOperation 到真实 View

`NativeViewHierarchyManager.updateLayout` 干两件事：

```kotlin
view.measure(
  View.MeasureSpec.makeMeasureSpec(width, EXACTLY),
  View.MeasureSpec.makeMeasureSpec(height, EXACTLY)
)
view.layout(x, y, x + width, y + height)
```

- 先 `measure(EXACTLY)`：让 Android 认可这个尺寸（否则 `layout()` 之后 `getWidth()` 还是旧的）；
- 再 `layout(...)`：dy 位置直接写死。

坐标是**相对父节点**的：`ReactShadowNodeImpl.dispatchUpdates(absoluteX, absoluteY, queue)` 往下递归时
传的是 `enqueueUpdateLayout(parentTag, tag, screenX, screenY, w, h)`，而 `layout()` 的入参天然是相对父节点，
所以中间不需要再做绝对/相对坐标换算。

---

## 7. 反向通道：事件

```
手指按下
 └─ ReactRootView.dispatchTouchEvent(MotionEvent)
      └─ JSTouchDispatcher.handleTouchEvent(event, rootView)
           ├─ ACTION_DOWN: TouchTargetHelper.findTargetTagForTouch(x, y, rootView)   // 最深的带 id 的子 View
           ├─ ACTION_UP:   沿用 DOWN 时记下的 targetTag
           └─ dispatchEvent(TouchEventType.START/END/CANCEL)
                ├─ 坐标换成 dp（locationX/locationY 相对目标视图）
                └─ RCTEventEmitter.receiveEvent(tag, "topTouchStart", {…})
                     └─ callFunction("RCTEventEmitter", "receiveEvent", argsJson)
                          └─ JS 侧 RCTEventEmitter.receiveEvent
                               ├─ 按 tag 找 host 节点
                               ├─ topTouchStart -> onTouchStart
                               └─ 从命中节点向上冒泡，找到第一个函数就调用
```

demo 里这条链是闭合的：`<Text onTouchEnd={...}>` → `setState` → 一次新的 commit →
`UIManager.updateView(3, "RCTView", {backgroundColor})` → `UpdatePropertiesOperation` →
`ReactViewGroup.setBackgroundColor()`。日志里就是 `<- batch 2：1 次调用` 那一段。

要点：

- **`TouchTargetHelper` 读的是 `View.getId()`**，这正是 `NativeViewHierarchyManager.createView` 里
  `view.id = tag` 的原因 —— RN 也是这么干的。
- **命中在原生、冒泡在 JS**。RN 的 responder 系统（`onStartShouldSetResponder`）也完全在 JS 层。
- **事件里只放可序列化的字段**（坐标、tag、时间戳），JS 侧再包装成带 `currentTarget` 的对象
  —— 这就是 RN `SyntheticEvent` 的由来（它还要做池化和优先级）。

---

## 8. 单位：dp 与 px

- JS 里写的数字都是 **dp**（RN 的逻辑像素）。
- `PixelUtil.toPixelFromDIP()` 在属性进入 Yoga 前统一换算，所以 Yoga 的世界里全是 px。
- `fontSize` 用 `toPixelFromSP`（跟系统字体缩放走，和 RN 一致）。
- 回传给 JS 的触摸坐标要 `/ density` 换回 dp。

"边界上换算一次、内部只用一种单位"，RN 也是这么做的（`PixelUtil` + `YGNodeStyleSetXxx`）。

---

## 9. 踩过的坑

| 现象 | 原因 | 解决 |
| --- | --- | --- |
| `ab is not a function` | React scheduler 需要 `setTimeout`，裸 V8 没有 | `polyfills.js` 补，且在 bundle 最前面执行 |
| `YGNodeMarkDirty` 抛 C++ 异常 → SIGABRT | Yoga 规定只有带 measure 函数的叶子才能手动 `dirty()` | 只在 `ReactTextShadowNode` 里 `dirty()` |
| 屏幕全白，View 都在但尺寸 0 | `manageChildren` 只同步了影子树和 View 树，忘了 Yoga 树 | 三棵树一起改 |
| `createView` 的 rootTag 变成 `null` | 想从容器对象上取 rootTag，但 `createInstance` 拿不到容器 | 用模块级 `currentRootTag`（`render()` 时赋值） |
| `runApplication` 报"没有注册名为 [object Object] 的应用" | 把整个 `{appKey, rootTag}` 当成一个参数传了 | `runApplication(appKey, {rootTag})`，两个参数 |
| **JS 里 `console.log` 全静默** | j2v8 的 `console.log` 是个空实现，不报错也不输出 | `polyfills.js` 把 `console.*` 接到 Native 的 `__fbLog` |
| 状态栏蓝、内容白 | Native 和 JS 都起来了，问题一定在布局/上屏 | 打开 `LOG_LAYOUT`，打印影子树一眼定位 |
| Kotlin 报 "Descriptor wasn't found for declaration SCRIPT" | vendored 的 Yoga 目录里带了 `build.gradle.kts`，被当 Kotlin 脚本编译 | 删掉无关构建文件 |

调试建议：`UIImplementation.LOG_LAYOUT = true`、`UIViewOperationQueue.LOG_OPS = true`、
`ReactTextShadowNode.LOG_MEASURE = true` 三个开关，能看到每一批的命令、每个盒子量出来的尺寸、
以及布局后的整棵树。比断点好用得多。

---

## 10. 新旧架构的模块对照

| 本项目（Paper 形状） | 老架构 RN | 新架构 RN（Fabric/JSI） |
| --- | --- | --- |
| `ReactNativeRenderer.js` | `ReactNativeRenderer` 的 HostConfig | `ReactFabricHostConfig` |
| `MessageQueue.js` | `MessageQueue` / `Batcher` | JSI（无桥） |
| `UIManager.js` | `UIManager.js` → `UIManagerModule` | `ReactNativePrivateInterface` + C++ UIManager |
| `CatalystInstanceImpl.kt` | `CatalystInstanceImpl` | `ReactInstance` + `HermesInstance` |
| `UIManagerModule.kt` | `UIManagerModule` | `Scheduler` + `MountingCoordinator` |
| `UIImplementation.kt` | `UIImplementation` | `SurfaceMountingManager` |
| `UIViewOperationQueue.kt` | `UIViewOperationQueue` | （无队列，直接 mount） |
| `NativeViewHierarchyManager.kt` | `NativeViewHierarchyManager` | `SurfaceMountingManager` 的 view 操作 |
| `ReactShadowNodeImpl.kt` / `LayoutShadowNode.kt` | 同名 | `ShadowNode` 家族（C++） |
| `ReactViewGroup.kt` | `ReactViewGroup` | `AndroidView` |
| `ReactTextView.kt` / `ReactTextShadowNode.kt` | 同名 | `ParagraphShadowNode` / `TextLayoutManager` |
| `TouchTargetHelper` / `JSTouchDispatcher` | 同名 + `RCTEventEmitter` | `EventEmitter` + `PointerEvents` |
| `polyfills.js` | `InitializeCore` / `JSTimers` / `console` | 同名 |

---

## 11. 想继续深入，看这些

按理解成本从低到高：

1. **README 第 7 节的练习题**：加样式、加组件、让事件可用、加 ScrollView。
2. **`manageChildren` 的完整语义**：`moveFrom/moveTo`（reorder）、以及为什么必须 `removeAt` 降序。
3. **`NativeViewHierarchyOptimizer`**：RN 怎么把"只有样式、没有事件"的节点折叠掉，减少真实 View 数量。
4. **富文本**：`<Text>` 嵌套 `<Text>` 在 RN 里怎么变成一个 `ParagraphShadowNode` + 多个 `TextShadowNode`。
5. **Yoga 本身**：`calculateLayout` 的主循环、measure/baseline 回调、errata。
6. **新架构**：JSI 怎么做到零序列化、`ShadowNode` 树怎么支持并发渲染、`MountingCoordinator` 为什么能保证一致。
7. **动画**：`Animated` 的 native driver 为什么能绕过桥（把插值交给原生侧做）。