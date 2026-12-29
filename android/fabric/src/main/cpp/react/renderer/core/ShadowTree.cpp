#include "react/renderer/core/ShadowTree.h"

#include <android/log.h>

#include <cmath>
#include <map>

#include "react/renderer/components/text/TextMeasurement.h"
#include "react/renderer/mounting/Differentiator.h"

#define LOG_TAG "MiniRN.Fabric"

namespace facebook::react {

namespace {

bool isBoldWeight(const Props& props) {
  const PropValue* weight = props.find("fontWeight");
  if (weight == nullptr) return false;
  if (weight->isNumber()) return weight->asNumber() >= 600;
  const std::string text = weight->asString();
  return text == "bold" || text == "700" || text == "800" || text == "900";
}

/** Yoga 的 measure 回调：文本节点靠它问 Android 要尺寸 */
YGSize measureTextNode(
    YGNodeConstRef yogaNode,
    float width,
    YGMeasureMode widthMode,
    float height,
    YGMeasureMode heightMode) {
  const auto* node = static_cast<const ShadowNode*>(YGNodeGetContext(yogaNode));
  if (node == nullptr) return YGSize{0, 0};

  const Props& props = node->getProps();
  const std::string text = props.getString("text");
  const float fontSize = static_cast<float>(props.getNumber("fontSize", 14));
  const float maxWidth = widthMode == YGMeasureModeUndefined ? NAN : width;

  const TextSize size = TextMeasurement::measure(text, fontSize, isBoldWeight(props), maxWidth);
  const float measuredWidth = widthMode == YGMeasureModeExactly ? width : std::ceil(size.width);
  const float measuredHeight = heightMode == YGMeasureModeExactly ? height : std::ceil(size.height);
  return YGSize{measuredWidth, measuredHeight};
}

YGNodeRef buildYogaNode(
    const ShadowNode& node,
    const ComponentDescriptorRegistry& registry,
    YGConfigRef config,
    float density,
    std::map<int, YGNodeRef>& yogaNodes) {
  YGNodeRef yogaNode = YGNodeNewWithConfig(config);
  // 让 measure 回调能拿回 ShadowNode（props 里的 text / fontSize）
  YGNodeSetContext(yogaNode, const_cast<ShadowNode*>(&node));

  auto descriptor = registry.at(node.getComponentName());
  descriptor->applyLayoutProps(node, yogaNode, density);
  if (descriptor->needsMeasureFunction()) {
    YGNodeSetMeasureFunc(yogaNode, measureTextNode);
  }

  yogaNodes[node.getTag()] = yogaNode;
  for (const auto& child : node.getChildren()) {
    YGNodeRef childYoga = buildYogaNode(*child, registry, config, density, yogaNodes);
    YGNodeInsertChild(yogaNode, childYoga, YGNodeGetChildCount(yogaNode));
  }
  return yogaNode;
}

void collectFrames(
    const ShadowNode& node,
    YGNodeRef yogaNode,
    float parentX,
    float parentY,
    RectMap& frames) {
  const float x = parentX + YGNodeLayoutGetLeft(yogaNode);
  const float y = parentY + YGNodeLayoutGetTop(yogaNode);
  frames[node.getTag()] = Rect{
      x,
      y,
      YGNodeLayoutGetWidth(yogaNode),
      YGNodeLayoutGetHeight(yogaNode)};

  const auto& children = node.getChildren();
  for (size_t i = 0; i < children.size(); i++) {
    collectFrames(*children[i], YGNodeGetChild(yogaNode, static_cast<uint32_t>(i)), x, y, frames);
  }
}

} // namespace

RectMap ShadowTree::calculateLayout(const SharedShadowNode& root, LayoutConstraints constraints) {
  YGConfigRef config = YGConfigNew();
  // 让 dp → px 的取整和 Android 的密度一致（RN 里也是把 density 设成 pointScaleFactor）
  YGConfigSetPointScaleFactor(config, density_);

  std::map<int, YGNodeRef> yogaNodes;
  YGNodeRef rootYoga = buildYogaNode(*root, *registry_, config, density_, yogaNodes);
  YGNodeStyleSetWidth(rootYoga, constraints.width);
  YGNodeStyleSetHeight(rootYoga, constraints.height);

  YGNodeCalculateLayout(rootYoga, constraints.width, constraints.height, YGDirectionLTR);

  RectMap frames;
  collectFrames(*root, rootYoga, 0, 0, frames);

  YGNodeFreeRecursive(rootYoga);
  YGConfigFree(config);
  return frames;
}

std::unique_ptr<MountingTransaction> ShadowTree::commit(
    int surfaceId,
    int revision,
    SharedShadowNode newRoot,
    LayoutConstraints constraints) {
  const RectMap oldFrames = frames_;
  const SharedShadowNode oldRoot = root_;

  frames_ = calculateLayout(newRoot, constraints);
  root_ = std::move(newRoot);

  auto mutations = calculateShadowViewMutations(oldRoot, root_, oldFrames, frames_);

  // 和 RN 的 LayoutLogging 一样，把这一帧的树打出来，方便核对
  for (const auto& [tag, frame] : frames_) {
    __android_log_print(
        ANDROID_LOG_INFO,
        LOG_TAG,
        "  #%d frame=(%.0f,%.0f,%.0fx%.0f)",
        tag,
        frame.x,
        frame.y,
        frame.width,
        frame.height);
  }

  return std::make_unique<MountingTransaction>(surfaceId, revision, std::move(mutations));
}

} // namespace facebook::react
