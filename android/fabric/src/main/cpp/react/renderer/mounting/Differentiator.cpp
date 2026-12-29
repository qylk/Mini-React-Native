#include "react/renderer/mounting/Differentiator.h"

#include <algorithm>

namespace facebook::react {

namespace {

void collectNodes(
    const SharedShadowNode& node,
    int parentTag,
    ShadowNodeMap& nodes,
    std::map<int, int>& parentOf) {
  nodes[node->getTag()] = node;
  parentOf[node->getTag()] = parentTag;
  for (const auto& child : node->getChildren()) {
    collectNodes(child, node->getTag(), nodes, parentOf);
  }
}

std::vector<int> childTags(const ShadowNode& node) {
  std::vector<int> tags;
  tags.reserve(node.getChildren().size());
  for (const auto& child : node.getChildren()) {
    tags.push_back(child->getTag());
  }
  return tags;
}

Rect frameOf(const RectMap& frames, int tag) {
  auto it = frames.find(tag);
  return it == frames.end() ? Rect{} : it->second;
}

ShadowViewMutation mutation(MutationType type, int tag, int parentTag, int index) {
  ShadowViewMutation result;
  result.type = type;
  result.tag = tag;
  result.parentTag = parentTag;
  result.index = index;
  return result;
}

} // namespace

std::vector<ShadowViewMutation> calculateShadowViewMutations(
    const SharedShadowNode& oldRoot,
    const SharedShadowNode& newRoot,
    const RectMap& oldFrames,
    const RectMap& newFrames) {
  std::vector<ShadowViewMutation> mutations;
  if (newRoot == nullptr) return mutations;

  ShadowNodeMap oldNodes;
  std::map<int, int> oldParentOf;
  if (oldRoot != nullptr) collectNodes(oldRoot, -1, oldNodes, oldParentOf);
  ShadowNodeMap newNodes;
  std::map<int, int> newParentOf;
  collectNodes(newRoot, -1, newNodes, newParentOf);

  // 容器节点（tag 1）对应 SurfaceView，由 startSurface 创建，不参与增删
  const int containerTag = newRoot->getTag();

  // 1. 新建：新树有、旧树没有
  for (const auto& [tag, node] : newNodes) {
    if (tag == containerTag || oldNodes.count(tag) > 0) continue;
    auto create = mutation(MutationType::Create, tag, -1, -1);
    create.componentName = node->getComponentName();
    create.props = node->getProps();
    create.frame = frameOf(newFrames, tag);
    mutations.push_back(std::move(create));
  }

  // 2. 挂载：按父节点的 children 顺序比对（顺序不同也要重新 insert）
  for (const auto& [tag, node] : newNodes) {
    const std::vector<int> newChildren = childTags(*node);
    auto oldIt = oldNodes.find(tag);

    if (oldIt == oldNodes.end()) {
      for (size_t i = 0; i < newChildren.size(); i++) {
        mutations.push_back(
            mutation(MutationType::Insert, newChildren[i], tag, static_cast<int>(i)));
      }
      continue;
    }

    const std::vector<int> oldChildren = childTags(*oldIt->second);
    if (oldChildren == newChildren) continue;

    for (int oldChild : oldChildren) {
      if (std::find(newChildren.begin(), newChildren.end(), oldChild) == newChildren.end()) {
        mutations.push_back(mutation(MutationType::Remove, oldChild, tag, -1));
      }
    }
    for (size_t i = 0; i < newChildren.size(); i++) {
      mutations.push_back(
          mutation(MutationType::Insert, newChildren[i], tag, static_cast<int>(i)));
    }
  }

  // 3. 属性变化
  for (const auto& [tag, node] : newNodes) {
    if (tag == containerTag) continue;
    auto oldIt = oldNodes.find(tag);
    if (oldIt == oldNodes.end()) continue; // 新建节点，Create 已带 props
    if (oldIt->second->getProps() == node->getProps()) continue;

    auto update = mutation(MutationType::UpdateProps, tag, -1, -1);
    update.componentName = node->getComponentName();
    update.props = node->getProps();
    mutations.push_back(std::move(update));
  }

  // 4. 布局变化
  for (const auto& [tag, frame] : newFrames) {
    if (tag == containerTag) continue;
    if (newNodes.count(tag) == 0) continue;
    // 新建节点也发一次 layout：Android 的 View 建出来后必须先 measure+layout 才有大小
    auto oldFrame = oldFrames.find(tag);
    if (oldFrame != oldFrames.end() && oldFrame->second == frame) continue;

    // Yoga 给的是绝对坐标，Android 的 layout() 要的是相对父节点的坐标
    auto update = mutation(MutationType::UpdateLayout, tag, -1, -1);
    update.componentName = newNodes[tag]->getComponentName();
    update.frame = frame;
    auto parentIt = newParentOf.find(tag);
    if (parentIt != newParentOf.end()) {
      auto parentFrame = newFrames.find(parentIt->second);
      if (parentFrame != newFrames.end()) {
        update.frame.x -= parentFrame->second.x;
        update.frame.y -= parentFrame->second.y;
      }
    }
    mutations.push_back(std::move(update));
  }

  // 5. 删除：旧树有、新树没有
  for (const auto& [tag, node] : oldNodes) {
    if (tag == containerTag || newNodes.count(tag) > 0) continue;
    mutations.push_back(mutation(MutationType::Delete, tag, -1, -1));
  }

  return mutations;
}

} // namespace facebook::react