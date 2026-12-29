#include "jsi/jsi.h"

#include <android/log.h>

#include <utility>

#define JS_LOG_TAG "MiniRN.Fabric"

namespace facebook {
namespace jsi {

namespace {

/** QuickJS 的 opaque 析构回调：JS 对象被 GC 时释放 C++ 那头持有的 shared_ptr */
void hostObjectFinalizer(JSRuntime* /*rt*/, JSValueConst value) {
  JSClassID classId = 0;
  auto* payload = static_cast<std::shared_ptr<void>*>(JS_GetAnyOpaque(value, &classId));
  delete payload;
}

/** 供 JS_NewCFunction2 使用的统一入口，magic 是 nativeFunctions_ 的下标 */
JSValue nativeFunctionTrampoline(
    JSContext* ctx,
    JSValueConst /*thisVal*/,
    int argc,
    JSValueConst* argv,
    int magic) {
  auto* runtime = static_cast<Runtime*>(JS_GetContextOpaque(ctx));
  if (runtime == nullptr) {
    return JS_UNDEFINED;
  }
  return runtime->invokeNativeFunction(magic, argc, argv);
}

} // namespace

// ------------------------------------------------------------------ Value

Value::Value(const Value& other) : ctx_(other.ctx_), value_(JS_UNDEFINED) {
  if (ctx_ != nullptr) {
    value_ = JS_DupValue(ctx_, other.value_);
  }
}

Value::Value(Value&& other) noexcept : ctx_(other.ctx_), value_(other.value_) {
  other.ctx_ = nullptr;
  other.value_ = JS_UNDEFINED;
}

Value& Value::operator=(const Value& other) {
  if (this == &other) return *this;
  if (ctx_ != nullptr) {
    JS_FreeValue(ctx_, value_);
  }
  ctx_ = other.ctx_;
  value_ = ctx_ != nullptr ? JS_DupValue(ctx_, other.value_) : JSValue{JS_UNDEFINED};
  return *this;
}

Value& Value::operator=(Value&& other) noexcept {
  if (this == &other) return *this;
  if (ctx_ != nullptr) {
    JS_FreeValue(ctx_, value_);
  }
  ctx_ = other.ctx_;
  value_ = other.value_;
  other.ctx_ = nullptr;
  other.value_ = JS_UNDEFINED;
  return *this;
}

Value::~Value() {
  if (ctx_ != nullptr) {
    JS_FreeValue(ctx_, value_);
  }
}

bool Value::asBool() const {
  if (ctx_ == nullptr) return false;
  return JS_ToBool(ctx_, value_) > 0;
}

double Value::asNumber() const {
  if (ctx_ == nullptr) return 0.0;
  double result = 0.0;
  if (JS_ToFloat64(ctx_, &result, value_) < 0) {
    return 0.0;
  }
  return result;
}

std::string Value::asString() const {
  if (ctx_ == nullptr) return {};
  const char* text = JS_ToCString(ctx_, value_);
  if (text == nullptr) {
    JS_GetException(ctx_); // 清掉异常，避免污染后续调用
    return {};
  }
  std::string result(text);
  JS_FreeCString(ctx_, text);
  return result;
}

// ------------------------------------------------------------------ Runtime

Runtime::Runtime() {
  jsRuntime_ = JS_NewRuntime();
  if (jsRuntime_ == nullptr) {
    throw JSError("JS_NewRuntime 失败");
  }
  JS_SetMaxStackSize(jsRuntime_, 2 * 1024 * 1024);

  ctx_ = JS_NewContext(jsRuntime_);
  if (ctx_ == nullptr) {
    throw JSError("JS_NewContext 失败");
  }
  JS_SetContextOpaque(ctx_, this);

  // 注册 ShadowNode 包装对象的 class，靠 finalizer 释放 shared_ptr
  hostObjectClassId_ = JS_NewClassID(jsRuntime_, &hostObjectClassId_);
  JSClassDef classDef{};
  classDef.class_name = "ShadowNodeWrapper";
  classDef.finalizer = hostObjectFinalizer;
  JS_NewClass(jsRuntime_, hostObjectClassId_, &classDef);

  // 裸引擎没有 console，接到 __fbLog（和 Paper 版一致）
  evaluateJavaScript(
      "globalThis.console = globalThis.console || {};\n"
      "['log','warn','error','info'].forEach(function (level) {\n"
      "  console[level] = function () {\n"
      "    var parts = [];\n"
      "    for (var i = 0; i < arguments.length; i++) {\n"
      "      var a = arguments[i];\n"
      "      parts.push(typeof a === 'string' ? a : JSON.stringify(a));\n"
      "    }\n"
      "    if (typeof __fbLog === 'function') __fbLog(parts.join(' '));\n"
      "  };\n"
      "});\n",
      "polyfill/console.js");
}

Runtime::~Runtime() {
  if (ctx_ != nullptr) {
    JS_FreeContext(ctx_);
  }
  if (jsRuntime_ != nullptr) {
    JS_FreeRuntime(jsRuntime_);
  }
}

void Runtime::checkException() {
  if (!JS_HasException(ctx_)) {
    return;
  }
  JSValue exception = JS_GetException(ctx_);
  std::string message = "JS 异常";
  if (JS_IsObject(exception)) {
    JSValue stack = JS_GetPropertyStr(ctx_, exception, "stack");
    JSValue msg = JS_GetPropertyStr(ctx_, exception, "message");
    std::string msgText = Value(ctx_, JS_DupValue(ctx_, msg)).asString();
    std::string stackText = Value(ctx_, JS_DupValue(ctx_, stack)).asString();
    if (!msgText.empty()) message = msgText;
    if (!stackText.empty()) message += "\n" + stackText;
    JS_FreeValue(ctx_, stack);
    JS_FreeValue(ctx_, msg);
  } else {
    message = Value(ctx_, JS_DupValue(ctx_, exception)).asString();
  }
  JS_FreeValue(ctx_, exception);
  throw JSError(message);
}

Value Runtime::evaluateJavaScript(const std::string& script, const std::string& sourceURL) {
  JSValue result = JS_Eval(
      ctx_,
      script.c_str(),
      script.size(),
      sourceURL.empty() ? "<eval>" : sourceURL.c_str(),
      JS_EVAL_TYPE_GLOBAL);
  Value value(ctx_, result);
  checkException();
  return value;
}

Value Runtime::globalObject() {
  return Value(ctx_, JS_GetGlobalObject(ctx_));
}

Value Runtime::createObject() {
  return Value(ctx_, JS_NewObject(ctx_));
}

Value Runtime::createString(const std::string& value) {
  return Value(ctx_, JS_NewStringLen(ctx_, value.c_str(), value.size()));
}

Value Runtime::createNumber(double value) {
  return Value(ctx_, JS_NewFloat64(ctx_, value));
}

Value Runtime::createBool(bool value) {
  return Value(ctx_, JS_NewBool(ctx_, value));
}

Value Runtime::createNull() {
  return Value(ctx_, JS_NULL);
}

Value Runtime::getProperty(const Value& object, const std::string& name) {
  return Value(ctx_, JS_GetPropertyStr(ctx_, object.raw(), name.c_str()));
}

void Runtime::setProperty(const Value& object, const std::string& name, const Value& value) {
  JS_SetPropertyStr(ctx_, object.raw(), name.c_str(), JS_DupValue(ctx_, value.raw()));
}

std::vector<std::string> Runtime::getOwnPropertyNames(const Value& object) {
  std::vector<std::string> names;
  JSPropertyEnum* props = nullptr;
  uint32_t count = 0;
  if (JS_GetOwnPropertyNames(
          ctx_, &props, &count, object.raw(), JS_GPN_STRING_MASK | JS_GPN_ENUM_ONLY) < 0) {
    checkException();
    return names;
  }
  names.reserve(count);
  for (uint32_t i = 0; i < count; i++) {
    const char* atom = JS_AtomToCString(ctx_, props[i].atom);
    if (atom != nullptr) {
      names.emplace_back(atom);
      JS_FreeCString(ctx_, atom);
    }
    JS_FreeAtom(ctx_, props[i].atom);
  }
  js_free(ctx_, props);
  return names;
}

Value Runtime::call(const Value& function, const std::vector<Value>& args) {
  std::vector<JSValue> rawArgs;
  rawArgs.reserve(args.size());
  for (const auto& arg : args) {
    rawArgs.push_back(arg.raw());
  }
  JSValue result = JS_Call(
      ctx_,
      function.raw(),
      JS_UNDEFINED,
      static_cast<int>(rawArgs.size()),
      rawArgs.empty() ? nullptr : rawArgs.data());
  Value value(ctx_, result);
  checkException();
  return value;
}

Value Runtime::createHostFunction(NativeFunction fn) {
  nativeFunctions_.push_back(std::move(fn));
  const int index = static_cast<int>(nativeFunctions_.size() - 1);
  JSValue function = JS_NewCFunctionMagic(
      ctx_,
      nativeFunctionTrampoline,
      "",
      0,
      JS_CFUNC_generic_magic,
      index);
  return Value(ctx_, function);
}

void Runtime::installGlobalFunction(const std::string& name, NativeFunction fn) {
  auto function = createHostFunction(std::move(fn));
  // JS_GetGlobalObject 返回的是新引用，交给 globalObject() 的 Value 管；
  // JS_SetPropertyStr 不接管对象引用，所以不能直接把临时量塞进去
  auto global = globalObject();
  JS_SetPropertyStr(ctx_, global.raw(), name.c_str(), JS_DupValue(ctx_, function.raw()));
}

JSValue Runtime::invokeNativeFunction(int index, int argc, JSValueConst* argv) {
  if (index < 0 || index >= static_cast<int>(nativeFunctions_.size())) {
    return JS_UNDEFINED;
  }
  Args args;
  args.reserve(argc);
  for (int i = 0; i < argc; i++) {
    args.emplace_back(Value(ctx_, JS_DupValue(ctx_, argv[i])));
  }
  try {
    Value result = nativeFunctions_[index](*this, args);
    return JS_DupValue(ctx_, result.raw());
  } catch (const std::exception& e) {
    __android_log_print(ANDROID_LOG_ERROR, JS_LOG_TAG, "原生函数异常: %s", e.what());
    return JS_ThrowInternalError(ctx_, "%s", e.what());
  }
}

Value Runtime::createHostObject(std::shared_ptr<void> payload) {
  JSValue object = JS_NewObjectClass(ctx_, static_cast<int>(hostObjectClassId_));
  auto* holder = new std::shared_ptr<void>(std::move(payload));
  JS_SetOpaque(object, holder);
  return Value(ctx_, object);
}

std::shared_ptr<void> Runtime::getHostObjectPayload(const Value& object) {
  auto* holder = static_cast<std::shared_ptr<void>*>(JS_GetOpaque(object.raw(), hostObjectClassId_));
  if (holder == nullptr) {
    return nullptr;
  }
  return *holder;
}

void Runtime::replaceHostObjectPayload(const Value& object, std::shared_ptr<void> payload) {
  auto* holder = static_cast<std::shared_ptr<void>*>(JS_GetOpaque(object.raw(), hostObjectClassId_));
  if (holder == nullptr) {
    return;
  }
  *holder = std::move(payload);
}

} // namespace jsi
} // namespace facebook
