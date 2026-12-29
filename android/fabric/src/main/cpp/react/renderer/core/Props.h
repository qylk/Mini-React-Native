// 对应 RN 的 react/renderer/core/Props.h + RawProps
//
// 简化：RN 的 Props 是每个组件一个强类型结构体（ViewProps / ParagraphProps），
// 由 Codegen 生成；这里只有一个通用 Map —— 组件名不同、props 集合不同，
// 就靠 ComponentDescriptor 在布局时各自解读。
#pragma once

#include <map>
#include <sstream>
#include <string>

namespace facebook::react {

class PropValue {
 public:
  enum class Type { Null, Number, String, Boolean };

  PropValue() = default;

  static PropValue makeNumber(double value) {
    PropValue prop;
    prop.type_ = Type::Number;
    prop.number_ = value;
    return prop;
  }
  static PropValue makeString(std::string value) {
    PropValue prop;
    prop.type_ = Type::String;
    prop.string_ = std::move(value);
    return prop;
  }
  static PropValue makeBoolean(bool value) {
    PropValue prop;
    prop.type_ = Type::Boolean;
    prop.boolean_ = value;
    return prop;
  }

  Type type() const { return type_; }
  bool isNumber() const { return type_ == Type::Number; }
  bool isString() const { return type_ == Type::String; }
  bool isBoolean() const { return type_ == Type::Boolean; }

  double asNumber() const { return number_; }
  const std::string& asString() const { return string_; }
  bool asBoolean() const { return boolean_; }

  bool operator==(const PropValue& other) const {
    if (type_ != other.type_) return false;
    switch (type_) {
      case Type::Number: return number_ == other.number_;
      case Type::String: return string_ == other.string_;
      case Type::Boolean: return boolean_ == other.boolean_;
      default: return true;
    }
  }

  /** 序列化成 JSON 片段，用于传给 Java 侧的 ReactStylesDiffMap */
  std::string toJson() const {
    switch (type_) {
      case Type::Number: {
        std::ostringstream out;
        if (number_ == static_cast<long long>(number_)) {
          out << static_cast<long long>(number_);
        } else {
          out << number_;
        }
        return out.str();
      }
      case Type::String: return quote(string_);
      case Type::Boolean: return boolean_ ? "true" : "false";
      default: return "null";
    }
  }

  static std::string quote(const std::string& text) {
    std::string out = "\"";
    for (char c : text) {
      switch (c) {
        case '"': out += "\\\""; break;
        case '\\': out += "\\\\"; break;
        case '\n': out += "\\n"; break;
        case '\r': out += "\\r"; break;
        case '\t': out += "\\t"; break;
        default: out += c;
      }
    }
    out += "\"";
    return out;
  }

 private:
  Type type_{Type::Null};
  double number_{0};
  std::string string_;
  bool boolean_{false};
};

class Props {
 public:
  using Map = std::map<std::string, PropValue>;

  Props() = default;
  explicit Props(Map values) : values_(std::move(values)) {}

  bool has(const std::string& name) const { return values_.find(name) != values_.end(); }

  const PropValue* find(const std::string& name) const {
    auto it = values_.find(name);
    return it == values_.end() ? nullptr : &it->second;
  }

  double getNumber(const std::string& name, double fallback = 0) const {
    const PropValue* value = find(name);
    return value != nullptr && value->isNumber() ? value->asNumber() : fallback;
  }

  std::string getString(const std::string& name, const std::string& fallback = "") const {
    const PropValue* value = find(name);
    if (value == nullptr) return fallback;
    if (value->isString()) return value->asString();
    if (value->isNumber()) {
      std::ostringstream out;
      out << value->asNumber();
      return out.str();
    }
    return fallback;
  }

  bool getBoolean(const std::string& name, bool fallback = false) const {
    const PropValue* value = find(name);
    return value != nullptr && value->isBoolean() ? value->asBoolean() : fallback;
  }

  const Map& values() const { return values_; }

  // 组装 Props 用（对应 RN 里 RawProps 解析完往 ViewProps 里塞的过程）
  void setNumber(const std::string& name, double value) {
    values_[name] = PropValue::makeNumber(value);
  }
  void setString(const std::string& name, std::string value) {
    values_[name] = PropValue::makeString(std::move(value));
  }
  void setBoolean(const std::string& name, bool value) {
    values_[name] = PropValue::makeBoolean(value);
  }
  void erase(const std::string& name) { values_.erase(name); }

  std::string toJson() const {
    std::string out = "{";
    bool first = true;
    for (const auto& [key, value] : values_) {
      if (!first) out += ",";
      first = false;
      out += PropValue::quote(key) + ":" + value.toJson();
    }
    out += "}";
    return out;
  }

  bool operator==(const Props& other) const { return values_ == other.values_; }
  bool operator!=(const Props& other) const { return !(*this == other); }

 private:
  Map values_;
};

} // namespace facebook::react
