// 对应 RN 的 react/renderer/mounting/Differentiator.cpp
//
// 输入旧树 + 新树 + 两份 frame 表，输出 mutation 列表。
// RN 的实现是"同一 tag 的节点递归对齐 + 复用旧 View"，这里保留同样的思路，
// 但省掉了 flattening / 复用池 / 事务顺序优化（见文档"简化点"）。
#pragma once

#include <vector>

#include "react/renderer/core/ShadowNode.h"
#include "react/renderer/mounting/MountingTransaction.h"

namespace facebook::react {

using ShadowNodeMap = std::map<int, SharedShadowNode>;

std::vector<ShadowViewMutation> calculateShadowViewMutations(
    const SharedShadowNode& oldRoot,
    const SharedShadowNode& newRoot,
    const std::map<int, Rect>& oldFrames,
    const std::map<int, Rect>& newFrames);

} // namespace facebook::react
