// 对应 RN 的 react/renderer/core/ShadowNode.h
//
// 关键差别（也是 Fabric 的核心）：
//   ShadowNode 是**不可变**的。改 props / 加子节点都会 clone 出一个新节点，
//   JS 侧拿到的只是它的包装对象（ShadowNodeWrapper），C++ 这边靠 shared_ptr 共享旧树。
//   这样一次 commit 就有了"旧树 vs 新树"，diff 自然成立。
#pragma once

#include <memory>
#include <string>
#include <utility>
#include <vector>

#include "react/renderer/core/Props.h"

namespace facebook::react {

class ShadowNode;
using SharedShadowNode = std::shared_ptr<const ShadowNode>;
using ShadowNodeList = std::vector<SharedShadowNode>;

class ShadowNode {
 public:
  ShadowNode(int tag, std::string componentName, Props props, ShadowNodeList children = {})
      : tag_(tag),
        componentName_(std::move(componentName)),
        props_(std::move(props)),
        children_(std::move(children)) {}

  int getTag() const { return tag_; }
  const std::string& getComponentName() const { return componentName_; }
  const Props& getProps() const { return props_; }
  const ShadowNodeList& getChildren() const { return children_; }

  bool isText() const { return componentName_ == "RCTText"; }

  /** 不可变的"修改"：返回一个新节点，旧节点原样不动 */
  SharedShadowNode clone(Props props, ShadowNodeList children) const {
    return std::make_shared<ShadowNode>(tag_, componentName_, std::move(props), std::move(children));
  }

  SharedShadowNode cloneWithProps(Props props) const { return clone(std::move(props), children_); }
  SharedShadowNode cloneWithChildren(ShadowNodeList children) const { return clone(props_, std::move(children)); }

 private:
  int tag_;
  std::string componentName_;
  Props props_;
  ShadowNodeList children_;
};

} // namespace facebook::react
