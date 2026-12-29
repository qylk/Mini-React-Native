#include "react/fabric/FabricUIManagerBinding.h"

#include <android/log.h>

#include <algorithm>
#include <memory>
#include <string>

#include "jsi/jsi.h"
#include "react/renderer/core/Props.h"
#include "react/renderer/core/ShadowNode.h"
#include "react/renderer/scheduler/Scheduler.h"

#define LOG_TAG "MiniRN.Fabric"

namespace facebook::react {

namespace {

using facebook::jsi::Runtime;
using facebook::jsi::Value;

/**
 * JS 的 props 对象 → C++ 的 Props（只认 number / string / boolean / null）。
 * null 表示"这个属性被删掉了"（对应 RN 里 ReactNativeAttributePayload.diff 把值设成 null），
 * 记到 removedKeys 里由 mergeProps 处理。
 */
Props propsFromJsValue(Runtime& runtime, const Value& value, std::vector<std::string>* removedKeys) {
  Props props;
  if (!value.isObject()) return props;

  for (const auto& name : runtime.getOwnPropertyNames(value)) {
    Value property = runtime.getProperty(value, name);
    if (property.isNumber()) {
      props.setNumber(name, property.asNumber());
    } else if (property.isString()) {
      props.setString(name, property.asString());
    } else if (property.isBool()) {
      props.setBoolean(name, property.asBool());
    } else if (property.isNull() && removedKeys != nullptr) {
      removedKeys->push_back(name);
    }
    // undefined / 对象 / 函数（如 onTouchEnd）不进 Props —— 事件回调留在 JS 侧
  }
  return props;
}

/** 属性更新是"打补丁"：在旧 props 上覆盖新值，不是整体替换 */
Props mergeProps(const Props& base, Props patch, const std::vector<std::string>& removedKeys) {
  Props merged = base;
  for (const auto& name : removedKeys) {
    merged.erase(name);
  }
  for (const auto& [name, value] : patch.values()) {
    switch (value.type()) {
      case PropValue::Type::Number: merged.setNumber(name, value.asNumber()); break;
      case PropValue::Type::String: merged.setString(name, value.asString()); break;
      case PropValue::Type::Boolean: merged.setBoolean(name, value.asBoolean()); break;
      default: merged.erase(name); break;
    }
  }
  return merged;
}

SharedShadowNode nodeFromValue(Runtime& runtime, const Value& value) {
  auto payload = runtime.getHostObjectPayload(value);
  if (payload == nullptr) {
    throw std::runtime_error("ShadowNode 参数无效");
  }
  return std::static_pointer_cast<const ShadowNode>(payload);
}

Value valueFromNode(Runtime& runtime, SharedShadowNode node) {
  // shared_ptr<const ShadowNode> 不能直接转 shared_ptr<void>，去掉 const 再交给 JSI
  return runtime.createHostObject(std::const_pointer_cast<ShadowNode>(std::move(node)));
}

} // namespace

void installFabricUIManagerBinding(Runtime& runtime, Scheduler& scheduler) {
  Value uiManager = runtime.createObject();

  // createNode(tag, viewName, props, instanceHandle)
  runtime.setProperty(uiManager, "createNode", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        const int tag = static_cast<int>(args.at(0).asNumber());
        const std::string viewName = args.at(1).asString();
        Props props = propsFromJsValue(runtime, args.at(2), nullptr);
        auto node = scheduler.createNode(tag, viewName, std::move(props));
        return valueFromNode(runtime, std::move(node));
      }));

  // cloneNodeWithNewProps(node, props)
  runtime.setProperty(uiManager, "cloneNodeWithNewProps", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        auto node = nodeFromValue(runtime, args.at(0));
        std::vector<std::string> removedKeys;
        Props patch = propsFromJsValue(runtime, args.at(1), &removedKeys);
        auto cloned = node->cloneWithProps(mergeProps(node->getProps(), std::move(patch), removedKeys));
        scheduler.updateNode(cloned->getTag(), cloned);
        return valueFromNode(runtime, std::move(cloned));
      }));

  // cloneNodeWithNewChildren(node)
  runtime.setProperty(uiManager, "cloneNodeWithNewChildren", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        auto node = nodeFromValue(runtime, args.at(0));
        auto cloned = node->cloneWithChildren({});
        scheduler.updateNode(cloned->getTag(), cloned);
        return valueFromNode(runtime, std::move(cloned));
      }));

  // cloneNodeWithNewChildrenAndProps(node, props)
  runtime.setProperty(uiManager, "cloneNodeWithNewChildrenAndProps", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        auto node = nodeFromValue(runtime, args.at(0));
        std::vector<std::string> removedKeys;
        Props patch = propsFromJsValue(runtime, args.at(1), &removedKeys);
        auto cloned = node->cloneWithProps(mergeProps(node->getProps(), std::move(patch), removedKeys));
        scheduler.updateNode(cloned->getTag(), cloned);
        return valueFromNode(runtime, std::move(cloned));
      }));

  /**
   * appendChild(parentNode, childNode)
   * 官方实现返回新的 childSet，ReactFabric 并不用返回值 —— 它把节点放进 childSet 再 completeRoot。
   * 我们简化成"直接改父节点"：clone 父节点挂上新子节点，再把新节点写回父 wrapper 的 payload。
   */
  runtime.setProperty(uiManager, "appendChild", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        auto parent = nodeFromValue(runtime, args.at(0));
        auto child = nodeFromValue(runtime, args.at(1));

        auto children = parent->getChildren();
        children.push_back(std::move(child));
        auto newParent = parent->cloneWithChildren(std::move(children));
        scheduler.updateNode(newParent->getTag(), newParent);

        runtime.replaceHostObjectPayload(
            args.at(0), std::const_pointer_cast<ShadowNode>(newParent));
        return Value();
      }));

  // removeChild(parentNode, childNode)
  runtime.setProperty(uiManager, "removeChild", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        auto parent = nodeFromValue(runtime, args.at(0));
        auto child = nodeFromValue(runtime, args.at(1));

        auto children = parent->getChildren();
        children.erase(
            std::remove_if(
                children.begin(),
                children.end(),
                [&](const SharedShadowNode& node) { return node->getTag() == child->getTag(); }),
            children.end());

        auto newParent = parent->cloneWithChildren(std::move(children));
        scheduler.updateNode(newParent->getTag(), newParent);
        runtime.replaceHostObjectPayload(
            args.at(0), std::const_pointer_cast<ShadowNode>(newParent));
        return Value();
      }));

  // insertBefore(parentNode, childNode, beforeNode)
  runtime.setProperty(uiManager, "insertBefore", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        auto parent = nodeFromValue(runtime, args.at(0));
        auto child = nodeFromValue(runtime, args.at(1));
        auto before = nodeFromValue(runtime, args.at(2));

        auto children = parent->getChildren();
        children.erase(
            std::remove_if(
                children.begin(),
                children.end(),
                [&](const SharedShadowNode& node) { return node->getTag() == child->getTag(); }),
            children.end());

        auto position = std::find_if(
            children.begin(),
            children.end(),
            [&](const SharedShadowNode& node) { return node->getTag() == before->getTag(); });
        children.insert(position, std::move(child));

        auto newParent = parent->cloneWithChildren(std::move(children));
        scheduler.updateNode(newParent->getTag(), newParent);
        runtime.replaceHostObjectPayload(
            args.at(0), std::const_pointer_cast<ShadowNode>(newParent));
        return Value();
      }));

  // completeRoot(surfaceId, rootNode)
  runtime.setProperty(uiManager, "completeRoot", runtime.createHostFunction(
      [&scheduler](Runtime& runtime, const Runtime::Args& args) -> Value {
        const int surfaceId = static_cast<int>(args.at(0).asNumber());
        auto root = nodeFromValue(runtime, args.at(1));
        __android_log_print(
            ANDROID_LOG_INFO,
            LOG_TAG,
            "completeRoot surface=%d root=#%d(%s)",
            surfaceId,
            root->getTag(),
            root->getComponentName().c_str());
        scheduler.completeRoot(surfaceId, std::move(root));
        return Value();
      }));

  auto global = runtime.globalObject();
  runtime.setProperty(global, "nativeFabricUIManager", uiManager);
}

} // namespace facebook::react