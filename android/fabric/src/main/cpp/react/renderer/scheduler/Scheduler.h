// 对应 RN 的 react/renderer/scheduler/Scheduler.h
//
// RN 的 Scheduler 是一个大管家：接 UI 线程的 startSurface、接 JS 线程的
// createNode/completeRoot、持 ShadowTree + UIManager + EventDispatcher。
// 这里保留同样的职责边界，只砍掉任务队列（RN 用 SchedulerDelegate + RuntimeExecutor
// 把工作切到 JS 线程；我们整个 C++ 层就跑在 JS 线程上，不需要再切）。
#pragma once

#include <map>
#include <memory>

#include "react/renderer/core/ShadowTree.h"
#include "react/renderer/mounting/MountingManagerBridge.h"

namespace facebook {
namespace jsi {
class Runtime;
} // namespace jsi
} // namespace facebook

namespace facebook::react {

class Scheduler {
 public:
  Scheduler(
      std::shared_ptr<const ComponentDescriptorRegistry> registry,
      MountingManagerBridge* mountingManagerBridge,
      jsi::Runtime* runtime,
      float density);

  /** UI 线程：Surface 起来（对应 FabricUIManager::startSurface） */
  void startSurface(int surfaceId, float width, float height);

  /** UI 线程：屏幕尺寸变了（对应 FabricUIManager::updateSurfaceConstraints） */
  void updateSurfaceConstraints(int surfaceId, float width, float height);

  /** JS 线程：造一个 ShadowNode（ReactFabric 的 createNode 落到这里） */
  SharedShadowNode createNode(int tag, const std::string& componentName, Props props);

  /** JS 线程：登记某个 tag 的最新节点（clone / appendChild / removeChild 之后调用） */
  void updateNode(int tag, SharedShadowNode node);

  /** JS 线程：一次 render 结束，提交新树（completeRoot） */
  void completeRoot(int surfaceId, SharedShadowNode root);

  /** 原生触摸事件 → JS 的 __fabricDispatchEvent */
  void dispatchEvent(int tag, const std::string& eventName, float x, float y);

 private:
  void commit(int surfaceId);

  /**
   * 从根开始按 tag 重新拼出一棵"最新版本"的树。
   *
   * 官方 Fabric 靠 childSet + 不可变节点保证 JS 手里的节点永远是最新的；
   * 我们的 appendChild / clone 都是原地改节点，父节点里存的孩子指针可能过期，
   * 所以这里用一张 tag → 最新节点 的表在提交时把树重新接一遍（见文档"简化点"）。
   */
  SharedShadowNode expandWithRegistry(const SharedShadowNode& node);

  struct SurfaceState {
    std::unique_ptr<ShadowTree> tree;
    SharedShadowNode root; // 容器节点（tag 1），children 是 JS 的根节点
    LayoutConstraints constraints;
  };

  std::shared_ptr<const ComponentDescriptorRegistry> registry_;
  MountingManagerBridge* mountingManagerBridge_;
  jsi::Runtime* runtime_;
  float density_{1};
  int revision_{0};
  std::map<int, SurfaceState> surfaces_;
  std::map<int, SharedShadowNode> nodeRegistry_;
};

} // namespace facebook::react