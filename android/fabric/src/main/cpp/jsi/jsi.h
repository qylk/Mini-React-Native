// 迷你 JSI —— 对齐 RN 的 jsi 词汇（Runtime / Value / Object / Function / PropNameID），
// 但内部只包了 QuickJS 的一小部分能力，够 Fabric 用就行。
//
// 和官方 JSI 的差别（刻意的简化）：
//   1. 没有 HostObject 的属性陷阱，nativeFabricUIManager 用 JS_NewCFunction 直接挂方法；
//   2. ShadowNode 的包装用「带 opaque 指针的对象」（对应 RN 的 ShadowNodeWrapper）；
//   3. 没有 ArrayBuffer / BigInt / 多 Runtime 共享。
#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

extern "C" {
#include "quickjs.h"
}

namespace facebook {
namespace jsi {

class Runtime;
class Value;

/** JS 执行抛错时抛这个，JNI 层翻译成 Java 异常 */
class JSError : public std::runtime_error {
 public:
  explicit JSError(const std::string& message) : std::runtime_error(message) {}
};

/**
 * 一个 JS 值（引用计数由 QuickJS 管，这里做 RAII）。
 * 对应官方 jsi::Value —— 但它同时能当 Object / Function 用，省掉一堆子类。
 */
class Value {
 public:
  Value() = default;
  Value(const Value& other);
  Value(Value&& other) noexcept;
  Value& operator=(const Value& other);
  Value& operator=(Value&& other) noexcept;
  ~Value();

  bool isUndefined() const { return ctx_ == nullptr || JS_IsUndefined(value_); }
  bool isNull() const { return ctx_ != nullptr && JS_IsNull(value_); }
  bool isBool() const { return ctx_ != nullptr && JS_IsBool(value_); }
  bool isNumber() const { return ctx_ != nullptr && JS_IsNumber(value_); }
  bool isString() const { return ctx_ != nullptr && JS_IsString(value_); }
  bool isObject() const { return ctx_ != nullptr && JS_IsObject(value_); }

  bool asBool() const;
  double asNumber() const;
  std::string asString() const;

  JSValue raw() const { return value_; }
  JSContext* context() const { return ctx_; }

 private:
  friend class Runtime;
  Value(JSContext* ctx, JSValue value) : ctx_(ctx), value_(value) {}

  JSContext* ctx_{nullptr};
  JSValue value_{JS_UNDEFINED};
};

/**
 * 对应官方 jsi::Runtime：一个 JS 世界。
 * RN 里 Runtime 是纯虚接口（HermesRuntime / JSCRuntime / V8Runtime），
 * 这里只有 QuickJS 一个实现，所以直接做成具体类。
 */
class Runtime {
 public:
  using Args = std::vector<Value>;
  using NativeFunction = std::function<Value(Runtime&, const Args&)>;

  Runtime();
  ~Runtime();
  Runtime(const Runtime&) = delete;
  Runtime& operator=(const Runtime&) = delete;

  /** 对应 JSIExecutor::loadApplicationScript / evaluateJavaScript */
  Value evaluateJavaScript(const std::string& script, const std::string& sourceURL);

  Value globalObject();
  Value createObject();
  Value createString(const std::string& value);
  Value createNumber(double value);
  Value createBool(bool value);
  Value createUndefined() { return Value(); }
  Value createNull();

  Value getProperty(const Value& object, const std::string& name);
  void setProperty(const Value& object, const std::string& name, const Value& value);
  std::vector<std::string> getOwnPropertyNames(const Value& object);

  /** 调用 JS 函数：对应官方 jsi::Function::call */
  Value call(const Value& function, const std::vector<Value>& args);

  /** 造一个 C++ 实现的原生函数（RN 里是 jsi::Function::createFromHostFunction） */
  Value createHostFunction(NativeFunction fn);

  /** 往 global 上挂一个原生函数 */
  void installGlobalFunction(const std::string& name, NativeFunction fn);

  /** 把一个 C++ 指针塞进 JS 对象（对应 RN 的 ShadowNodeWrapper） */
  Value createHostObject(std::shared_ptr<void> payload);
  std::shared_ptr<void> getHostObjectPayload(const Value& object);

  /**
   * 原地换掉 host object 里挂的指针。
   * 官方 Fabric 的 ShadowNode 包装是"每次都 clone 出新 wrapper"，
   * 但 ReactFabric 的 appendChild 丢弃返回值（它靠 childSet 收集子节点），
   * 所以这里直接把父节点的 payload 换成 clone 后的新节点。
   */
  void replaceHostObjectPayload(const Value& object, std::shared_ptr<void> payload);

  JSRuntime* jsRuntime() { return jsRuntime_; }
  JSContext* jsContext() { return ctx_; }

  // 由 C 函数回调进入，不该直接调用
  JSValue invokeNativeFunction(int index, int argc, JSValueConst* argv);

 private:
  void checkException();

  JSRuntime* jsRuntime_{nullptr};
  JSContext* ctx_{nullptr};
  std::vector<NativeFunction> nativeFunctions_;
  JSClassID hostObjectClassId_{0};
};

} // namespace jsi
} // namespace facebook
