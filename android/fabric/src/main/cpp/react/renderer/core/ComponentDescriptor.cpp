#include "react/renderer/core/ComponentDescriptor.h"

#include <cmath>
#include <cstdlib>
#include <stdexcept>

namespace facebook::react {

namespace {

/** 一个长度值可能是数字（dp）、"50%" 或 "auto" */
enum class LengthUnit { Point, Percent, Auto };

struct Length {
  LengthUnit unit{LengthUnit::Point};
  float value{0};
};

bool parseLength(const Props& props, const char* name, Length& length) {
  const PropValue* value = props.find(name);
  if (value == nullptr) return false;

  if (value->isNumber()) {
    length = Length{LengthUnit::Point, static_cast<float>(value->asNumber())};
    return true;
  }
  if (!value->isString()) return false;

  const std::string& text = value->asString();
  if (text == "auto") {
    length = Length{LengthUnit::Auto, 0};
    return true;
  }
  if (!text.empty() && text.back() == '%') {
    length = Length{LengthUnit::Percent, std::strtof(text.c_str(), nullptr)};
    return true;
  }
  return false;
}

using EdgeSetter = void (*)(YGNodeRef, YGEdge, float);
using EdgeAutoSetter = void (*)(YGNodeRef, YGEdge);

void setEdgeLength(
    YGNodeRef yogaNode,
    YGEdge edge,
    const Length& length,
    float density,
    EdgeSetter setPoint,
    EdgeSetter setPercent,
    EdgeAutoSetter setAuto) {
  switch (length.unit) {
    case LengthUnit::Point:
      setPoint(yogaNode, edge, length.value * density);
      break;
    case LengthUnit::Percent:
      setPercent(yogaNode, edge, length.value);
      break;
    case LengthUnit::Auto:
      if (setAuto != nullptr) setAuto(yogaNode, edge);
      break;
  }
}

/** 处理 margin / padding / position 的"某一条边" */
void applyEdge(
    YGNodeRef yogaNode,
    const Props& props,
    const char* name,
    YGEdge edge,
    float density,
    EdgeSetter setPoint,
    EdgeSetter setPercent,
    EdgeAutoSetter setAuto = nullptr) {
  Length length;
  if (!parseLength(props, name, length)) return;
  setEdgeLength(yogaNode, edge, length, density, setPoint, setPercent, setAuto);
}

void applyMargin(YGNodeRef yogaNode, const Props& props, float density) {
  applyEdge(yogaNode, props, "margin", YGEdgeAll, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
  applyEdge(yogaNode, props, "marginHorizontal", YGEdgeHorizontal, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
  applyEdge(yogaNode, props, "marginVertical", YGEdgeVertical, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
  applyEdge(yogaNode, props, "marginTop", YGEdgeTop, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
  applyEdge(yogaNode, props, "marginBottom", YGEdgeBottom, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
  applyEdge(yogaNode, props, "marginLeft", YGEdgeLeft, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
  applyEdge(yogaNode, props, "marginRight", YGEdgeRight, density,
            YGNodeStyleSetMargin, YGNodeStyleSetMarginPercent, YGNodeStyleSetMarginAuto);
}

void applyPadding(YGNodeRef yogaNode, const Props& props, float density) {
  applyEdge(yogaNode, props, "padding", YGEdgeAll, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
  applyEdge(yogaNode, props, "paddingHorizontal", YGEdgeHorizontal, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
  applyEdge(yogaNode, props, "paddingVertical", YGEdgeVertical, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
  applyEdge(yogaNode, props, "paddingTop", YGEdgeTop, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
  applyEdge(yogaNode, props, "paddingBottom", YGEdgeBottom, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
  applyEdge(yogaNode, props, "paddingLeft", YGEdgeLeft, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
  applyEdge(yogaNode, props, "paddingRight", YGEdgeRight, density,
            YGNodeStyleSetPadding, YGNodeStyleSetPaddingPercent);
}

void applyPosition(YGNodeRef yogaNode, const Props& props, float density) {
  applyEdge(yogaNode, props, "top", YGEdgeTop, density,
            YGNodeStyleSetPosition, YGNodeStyleSetPositionPercent, YGNodeStyleSetPositionAuto);
  applyEdge(yogaNode, props, "bottom", YGEdgeBottom, density,
            YGNodeStyleSetPosition, YGNodeStyleSetPositionPercent, YGNodeStyleSetPositionAuto);
  applyEdge(yogaNode, props, "left", YGEdgeLeft, density,
            YGNodeStyleSetPosition, YGNodeStyleSetPositionPercent, YGNodeStyleSetPositionAuto);
  applyEdge(yogaNode, props, "right", YGEdgeRight, density,
            YGNodeStyleSetPosition, YGNodeStyleSetPositionPercent, YGNodeStyleSetPositionAuto);
}

/** width / height / minWidth / maxHeight 这类没有"边"的尺寸 */
void applyDimension(
    YGNodeRef yogaNode,
    const Props& props,
    const char* name,
    float density,
    void (*setPoint)(YGNodeRef, float),
    void (*setPercent)(YGNodeRef, float),
    void (*setAuto)(YGNodeRef) = nullptr) {
  Length length;
  if (!parseLength(props, name, length)) return;

  switch (length.unit) {
    case LengthUnit::Point:
      setPoint(yogaNode, length.value * density);
      break;
    case LengthUnit::Percent:
      setPercent(yogaNode, length.value);
      break;
    case LengthUnit::Auto:
      if (setAuto != nullptr) setAuto(yogaNode);
      break;
  }
}

} // namespace

void ComponentDescriptor::applyLayoutProps(
    const ShadowNode& node,
    YGNodeRef yogaNode,
    float density) const {
  const Props& props = node.getProps();

  // flex 家族
  if (props.has("flex")) {
    YGNodeStyleSetFlex(yogaNode, static_cast<float>(props.getNumber("flex")));
  }
  if (props.has("flexGrow")) {
    YGNodeStyleSetFlexGrow(yogaNode, static_cast<float>(props.getNumber("flexGrow")));
  }
  if (props.has("flexShrink")) {
    YGNodeStyleSetFlexShrink(yogaNode, static_cast<float>(props.getNumber("flexShrink")));
  }
  applyDimension(yogaNode, props, "flexBasis", density,
                 YGNodeStyleSetFlexBasis, YGNodeStyleSetFlexBasisPercent, YGNodeStyleSetFlexBasisAuto);

  // 主轴 / 交叉轴
  const std::string flexDirection = props.getString("flexDirection");
  if (flexDirection == "row") YGNodeStyleSetFlexDirection(yogaNode, YGFlexDirectionRow);
  else if (flexDirection == "row-reverse") YGNodeStyleSetFlexDirection(yogaNode, YGFlexDirectionRowReverse);
  else if (flexDirection == "column") YGNodeStyleSetFlexDirection(yogaNode, YGFlexDirectionColumn);
  else if (flexDirection == "column-reverse") YGNodeStyleSetFlexDirection(yogaNode, YGFlexDirectionColumnReverse);

  const std::string justifyContent = props.getString("justifyContent");
  if (justifyContent == "flex-start") YGNodeStyleSetJustifyContent(yogaNode, YGJustifyFlexStart);
  else if (justifyContent == "flex-end") YGNodeStyleSetJustifyContent(yogaNode, YGJustifyFlexEnd);
  else if (justifyContent == "center") YGNodeStyleSetJustifyContent(yogaNode, YGJustifyCenter);
  else if (justifyContent == "space-between") YGNodeStyleSetJustifyContent(yogaNode, YGJustifySpaceBetween);
  else if (justifyContent == "space-around") YGNodeStyleSetJustifyContent(yogaNode, YGJustifySpaceAround);
  else if (justifyContent == "space-evenly") YGNodeStyleSetJustifyContent(yogaNode, YGJustifySpaceEvenly);

  const std::string alignItems = props.getString("alignItems");
  if (alignItems == "flex-start") YGNodeStyleSetAlignItems(yogaNode, YGAlignFlexStart);
  else if (alignItems == "flex-end") YGNodeStyleSetAlignItems(yogaNode, YGAlignFlexEnd);
  else if (alignItems == "center") YGNodeStyleSetAlignItems(yogaNode, YGAlignCenter);
  else if (alignItems == "stretch") YGNodeStyleSetAlignItems(yogaNode, YGAlignStretch);
  else if (alignItems == "baseline") YGNodeStyleSetAlignItems(yogaNode, YGAlignBaseline);

  const std::string alignSelf = props.getString("alignSelf");
  if (alignSelf == "flex-start") YGNodeStyleSetAlignSelf(yogaNode, YGAlignFlexStart);
  else if (alignSelf == "flex-end") YGNodeStyleSetAlignSelf(yogaNode, YGAlignFlexEnd);
  else if (alignSelf == "center") YGNodeStyleSetAlignSelf(yogaNode, YGAlignCenter);
  else if (alignSelf == "stretch") YGNodeStyleSetAlignSelf(yogaNode, YGAlignStretch);

  // 尺寸
  applyDimension(yogaNode, props, "width", density,
                 YGNodeStyleSetWidth, YGNodeStyleSetWidthPercent, YGNodeStyleSetWidthAuto);
  applyDimension(yogaNode, props, "height", density,
                 YGNodeStyleSetHeight, YGNodeStyleSetHeightPercent, YGNodeStyleSetHeightAuto);
  applyDimension(yogaNode, props, "minWidth", density,
                 YGNodeStyleSetMinWidth, YGNodeStyleSetMinWidthPercent);
  applyDimension(yogaNode, props, "minHeight", density,
                 YGNodeStyleSetMinHeight, YGNodeStyleSetMinHeightPercent);
  applyDimension(yogaNode, props, "maxWidth", density,
                 YGNodeStyleSetMaxWidth, YGNodeStyleSetMaxWidthPercent);
  applyDimension(yogaNode, props, "maxHeight", density,
                 YGNodeStyleSetMaxHeight, YGNodeStyleSetMaxHeightPercent);

  // 间距
  applyMargin(yogaNode, props, density);
  applyPadding(yogaNode, props, density);

  // 定位
  const std::string position = props.getString("position");
  if (position == "absolute") YGNodeStyleSetPositionType(yogaNode, YGPositionTypeAbsolute);
  else if (position == "relative") YGNodeStyleSetPositionType(yogaNode, YGPositionTypeRelative);
  applyPosition(yogaNode, props, density);

  if (props.has("aspectRatio")) {
    YGNodeStyleSetAspectRatio(yogaNode, static_cast<float>(props.getNumber("aspectRatio")));
  }
}

ComponentDescriptorRegistry::ComponentDescriptorRegistry() {
  registry_["RCTView"] = std::make_shared<const ViewComponentDescriptor>();
  registry_["RCTText"] = std::make_shared<const TextComponentDescriptor>();
  registry_["RCTSurfaceRoot"] = std::make_shared<const SurfaceRootComponentDescriptor>();
}

std::shared_ptr<const ComponentDescriptor> ComponentDescriptorRegistry::at(
    const std::string& componentName) const {
  auto it = registry_.find(componentName);
  if (it == registry_.end()) {
    throw std::runtime_error("未注册的组件类型: " + componentName);
  }
  return it->second;
}

SharedShadowNode ComponentDescriptorRegistry::createShadowNode(
    const std::string& componentName,
    int tag,
    Props props,
    ShadowNodeList children) const {
  return at(componentName)->createShadowNode(tag, std::move(props), std::move(children));
}

} // namespace facebook::react