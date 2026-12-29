#include "react/renderer/scheduler/Scheduler.h"

#include <android/log.h>

#include <stdexcept>

#include "jsi/jsi.h"

#define LOG_TAG "MiniRN.Fabric"

namespace facebook::react {

Scheduler::Scheduler(
    std::shared_ptr<const ComponentDescriptorRegistry> registry,
    MountingManagerBridge* mountingManagerBridge,
    jsi::Runtime* runtime,
    float density)
    : registry_(std::move(registry)),
      mountingManagerBridge_(mountingManagerBridge),
      runtime_(runtime),
      density_(density) {}

void Scheduler::startSurface(int surfaceId, float width, float height) {
  SurfaceState state;
  state.tree = std::make_unique<ShadowTree>(registry_, density_);
  state.root = registry_->createShadowNode("RCTSurfaceRoot", 1, Props{}, {});
  state.constraints = LayoutConstraints{width, height};
  surfaces_[surfaceId] = std::move(state);

  __android_log_print(
      ANDROID_LOG_INFO,
      LOG_TAG,
      "startSurface #%d (%.0fx%.0f) density=%.2f",
      surfaceId,
      width,
      height,
      density_);

  // 先把空树提交一次，让 ShadowTree 有一个"旧树"基线
  commit(surfaceId);
}

void Scheduler::updateSurfaceConstraints(int surfaceId, float width, float height) {
  auto it = surfaces_.find(surfaceId);
  if (it == surfaces_.end()) return;

  it->second.constraints = LayoutConstraints{width, height};
  __android_log_print(
      ANDROID_LOG_INFO, LOG_TAG, "updateSurfaceConstraints #%d (%.0fx%.0f)", surfaceId, width, height);
  commit(surfaceId);
}

SharedShadowNode Scheduler::createNode(int tag, const std::string& componentName, Props props) {
  auto node = registry_->createShadowNode(componentName, tag, std::move(props), {});
  nodeRegistry_[tag] = node;
  return node;
}

void Scheduler::updateNode(int tag, SharedShadowNode node) {
  nodeRegistry_[tag] = std::move(node);
}

SharedShadowNode Scheduler::expandWithRegistry(const SharedShadowNode& node) {
  auto it = nodeRegistry_.find(node->getTag());
  const SharedShadowNode latest = it == nodeRegistry_.end() ? node : it->second;

  ShadowNodeList children;
  children.reserve(latest->getChildren().size());
  for (const auto& child : latest->getChildren()) {
    children.push_back(expandWithRegistry(child));
  }
  return latest->cloneWithChildren(std::move(children));
}

void Scheduler::completeRoot(int surfaceId, SharedShadowNode root) {
  auto it = surfaces_.find(surfaceId);
  if (it == surfaces_.end()) {
    __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "completeRoot 未知 surface #%d", surfaceId);
    return;
  }

  // JS 的根节点挂到容器节点下面（对应 RN 的 Surface 层）
  it->second.root = it->second.root->cloneWithChildren({expandWithRegistry(root)});
  commit(surfaceId);
}

void Scheduler::commit(int surfaceId) {
  auto it = surfaces_.find(surfaceId);
  if (it == surfaces_.end()) return;

  auto& state = it->second;
  auto transaction = state.tree->commit(
      surfaceId, ++revision_, state.root, state.constraints);

  __android_log_print(
      ANDROID_LOG_INFO,
      LOG_TAG,
      "commit #%d revision=%d mutations=%zu",
      surfaceId,
      revision_,
      transaction->mutations().size());

  const std::string json = transaction->toJson();
  __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "transaction: %s", json.c_str());

  if (mountingManagerBridge_ != nullptr) {
    mountingManagerBridge_->enqueueMountingTransaction(json);
  }
}

void Scheduler::dispatchEvent(int tag, const std::string& eventName, float x, float y) {
  if (runtime_ == nullptr) return;

  try {
    auto global = runtime_->globalObject();
    auto dispatcher = runtime_->getProperty(global, "__fabricDispatchEvent");
    if (!dispatcher.isObject()) return;

    const std::string payload = "{\"x\":" + std::to_string(x) + ",\"y\":" + std::to_string(y) + "}";
    runtime_->call(
        dispatcher,
        {runtime_->createNumber(tag), runtime_->createString(eventName), runtime_->createString(payload)});
  } catch (const std::exception& e) {
    __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "事件分发失败: %s", e.what());
  }
}

} // namespace facebook::react