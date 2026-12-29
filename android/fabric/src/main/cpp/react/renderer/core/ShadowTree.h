// 对应 RN 的 react/renderer/core/ShadowTree.h
//
// 一次 commit = 布局（Yoga）+ diff（Differentiator）+ 产出 MountingTransaction。
// RN 里这两步分别在 C++ 的不同模块里，这里为了好读合在一个类里。
#pragma once

#include <map>
#include <memory>

#include "react/renderer/core/ComponentDescriptor.h"
#include "react/renderer/mounting/MountingTransaction.h"

namespace facebook::react {

struct LayoutConstraints {
  float width{0};
  float height{0};
};

class ShadowTree {
 public:
  ShadowTree(std::shared_ptr<const ComponentDescriptorRegistry> registry, float density)
      : registry_(std::move(registry)), density_(density) {}

  /**
   * 对应 RN 的 ShadowTree::commit：
   *   1. 用 Yoga 给新树算布局
   *   2. 和旧树 diff 出 mutation
   *   3. 返回挂载事务
   */
  std::unique_ptr<MountingTransaction> commit(
      int surfaceId,
      int revision,
      SharedShadowNode newRoot,
      LayoutConstraints constraints);

  const SharedShadowNode& getRoot() const { return root_; }
  const RectMap& getFrames() const { return frames_; }

 private:
  RectMap calculateLayout(const SharedShadowNode& root, LayoutConstraints constraints);

  std::shared_ptr<const ComponentDescriptorRegistry> registry_;
  float density_{1};
  SharedShadowNode root_;
  RectMap frames_;
};

} // namespace facebook::react
