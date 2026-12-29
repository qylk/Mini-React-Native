// 对应 RN 的 react/renderer/mounting/MountingTransaction.h + ShadowViewMutation.h
//
// C++ 把"树变了什么"翻译成一串 mutation，Java 侧照着改真实 View。
// 在 RN 里这些结构跨 JNI 传的是结构化对象，这里为了简单序列化成 JSON
// （JS 侧到 C++ 已经是 JSI 直连，不再有 JSON；只有 C++ → Java 这一跳用了 JSON）。
#pragma once

#include <map>
#include <string>
#include <vector>

#include "react/renderer/core/Props.h"

namespace facebook::react {

struct Rect {
  float x{0};
  float y{0};
  float width{0};
  float height{0};

  bool operator==(const Rect& other) const {
    return x == other.x && y == other.y && width == other.width && height == other.height;
  }
};

using RectMap = std::map<int, Rect>;

enum class MutationType {
  Create,       // 建真实 View
  Delete,       // 销毁真实 View
  Insert,       // 插进父 View 的指定位置
  Remove,       // 从父 View 移除
  UpdateProps,  // 改属性（背景色等）
  UpdateLayout  // 改位置尺寸
};

struct ShadowViewMutation {
  MutationType type;
  int tag{-1};
  int parentTag{-1};
  int index{-1};
  std::string componentName;
  Props props;
  Rect frame;
};

class MountingTransaction {
 public:
  MountingTransaction(int surfaceId, int revision, std::vector<ShadowViewMutation> mutations)
      : surfaceId_(surfaceId), revision_(revision), mutations_(std::move(mutations)) {}

  const std::vector<ShadowViewMutation>& mutations() const { return mutations_; }

  std::string toJson() const {
    std::string out = "{\"surfaceId\":" + std::to_string(surfaceId_) +
        ",\"revision\":" + std::to_string(revision_) + ",\"mutations\":[";
    bool first = true;
    for (const auto& mutation : mutations_) {
      if (!first) out += ",";
      first = false;
      out += mutationToJson(mutation);
    }
    out += "]}";
    return out;
  }

 private:
  static std::string mutationToJson(const ShadowViewMutation& mutation) {
    std::string out = "{\"op\":";
    switch (mutation.type) {
      case MutationType::Create: {
        out += "\"create\",\"tag\":" + std::to_string(mutation.tag) +
            ",\"name\":" + PropValue::quote(mutation.componentName) +
            ",\"props\":" + mutation.props.toJson() +
            ",\"frame\":[" + frameToJson(mutation.frame) + "]";
        break;
      }
      case MutationType::Delete:
        out += "\"delete\",\"tag\":" + std::to_string(mutation.tag);
        break;
      case MutationType::Insert:
        out += "\"insert\",\"parent\":" + std::to_string(mutation.parentTag) +
            ",\"child\":" + std::to_string(mutation.tag) +
            ",\"index\":" + std::to_string(mutation.index);
        break;
      case MutationType::Remove:
        out += "\"remove\",\"parent\":" + std::to_string(mutation.parentTag) +
            ",\"child\":" + std::to_string(mutation.tag);
        break;
      case MutationType::UpdateProps:
        out += "\"props\",\"tag\":" + std::to_string(mutation.tag) +
            ",\"name\":" + PropValue::quote(mutation.componentName) +
            ",\"props\":" + mutation.props.toJson();
        break;
      case MutationType::UpdateLayout:
        out += "\"layout\",\"tag\":" + std::to_string(mutation.tag) +
            ",\"frame\":[" + frameToJson(mutation.frame) + "]";
        break;
    }
    out += "}";
    return out;
  }

  static std::string frameToJson(const Rect& frame) {
    auto number = [](float value) {
      std::string text = std::to_string(value);
      return text;
    };
    return number(frame.x) + "," + number(frame.y) + "," + number(frame.width) + "," +
        number(frame.height);
  }

  int surfaceId_;
  int revision_;
  std::vector<ShadowViewMutation> mutations_;
};

} // namespace facebook::react
