// 对应 RN 的 react/renderer/core/ComponentDescriptor.h
//
// 一个 ComponentDescriptor 管一种组件的"认识"：
//   · 怎么造 ShadowNode
//   · props 里的布局属性怎么映射到 YogaNode（对应 RN 的 ViewProps → YogaStylableProps）
#pragma once

#include <map>
#include <memory>
#include <string>

#include <yoga/Yoga.h>

#include "react/renderer/core/ShadowNode.h"

namespace facebook::react {

class ComponentDescriptor {
 public:
  virtual ~ComponentDescriptor() = default;

  virtual SharedShadowNode createShadowNode(int tag, Props props, ShadowNodeList children) const = 0;

  /** 把 props 里的布局属性灌进 YogaNode（对应 RN 的 YogaStylableProps::applyLayoutProps） */
  virtual void applyLayoutProps(const ShadowNode& node, YGNodeRef yogaNode, float density) const;

  /** 文本需要自定义测量函数，对应 RN 的 ParagraphShadowNode */
  virtual bool needsMeasureFunction() const { return false; }
};

class ViewComponentDescriptor : public ComponentDescriptor {
 public:
  SharedShadowNode createShadowNode(int tag, Props props, ShadowNodeList children) const override {
    return std::make_shared<ShadowNode>(tag, "RCTView", std::move(props), std::move(children));
  }
};

class TextComponentDescriptor : public ComponentDescriptor {
 public:
  SharedShadowNode createShadowNode(int tag, Props props, ShadowNodeList children) const override {
    return std::make_shared<ShadowNode>(tag, "RCTText", std::move(props), std::move(children));
  }
  bool needsMeasureFunction() const override { return true; }
};

/**
 * Surface 的容器节点（tag 1）。
 * RN 里它由 MountingCoordinator 直接持有，不来自 JS；这里也当成一个"组件"注册进来，
 * 这样布局阶段不用给它开特例。它永远不参与 Create/Delete（见 Differentiator）。
 */
class SurfaceRootComponentDescriptor : public ComponentDescriptor {
 public:
  SharedShadowNode createShadowNode(int tag, Props props, ShadowNodeList children) const override {
    return std::make_shared<ShadowNode>(tag, "RCTSurfaceRoot", std::move(props), std::move(children));
  }
};

/** 对应 RN 的 ComponentDescriptorRegistry：组件名 → 描述符 */
class ComponentDescriptorRegistry {
 public:
  ComponentDescriptorRegistry();

  std::shared_ptr<const ComponentDescriptor> at(const std::string& componentName) const;

  SharedShadowNode createShadowNode(
      const std::string& componentName,
      int tag,
      Props props,
      ShadowNodeList children) const;

 private:
  std::map<std::string, std::shared_ptr<const ComponentDescriptor>> registry_;
};

} // namespace facebook::react
