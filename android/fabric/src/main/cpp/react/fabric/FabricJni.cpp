#include <android/log.h>
#include <jni.h>

#include <memory>
#include <string>

#include "jsi/jsi.h"
#include "react/fabric/FabricUIManagerBinding.h"
#include "react/renderer/components/text/TextMeasurement.h"
#include "react/renderer/core/ComponentDescriptor.h"
#include "react/renderer/mounting/MountingManagerBridge.h"
#include "react/renderer/scheduler/Scheduler.h"

/**
 * JNI 入口 —— 对应 RN 的 ReactAndroid/src/main/jni/react/fabric/FabricJni.cpp
 *
 * 职责：
 *   1. 用一个 jlong 句柄持有 C++ 侧的"一整套 Fabric"（Runtime + Registry + Bridge + Scheduler）；
 *   2. 把 UI 线程的生命周期动作（startSurface / updateSurfaceConstraints / 触摸事件）
 *      转给 Scheduler；
 *   3. 把 C++ 抛的异常翻译成 Java 异常。
 */
#define LOG_TAG "MiniRN.Fabric"

using facebook::jsi::Runtime;
using facebook::react::ComponentDescriptorRegistry;
using facebook::react::MountingManagerBridge;
using facebook::react::Scheduler;
using facebook::react::TextMeasurement;

namespace {

std::string fromJavaString(JNIEnv* env, jstring text) {
  if (text == nullptr) return {};
  const char* chars = env->GetStringUTFChars(text, nullptr);
  std::string result(chars == nullptr ? "" : chars);
  if (chars != nullptr) {
    env->ReleaseStringUTFChars(text, chars);
  }
  return result;
}

jstring toJavaString(JNIEnv* env, const std::string& text) {
  return env->NewStringUTF(text.c_str());
}

void throwJavaException(JNIEnv* env, const std::string& message) {
  jclass clazz = env->FindClass("java/lang/RuntimeException");
  if (clazz != nullptr) {
    env->ThrowNew(clazz, message.c_str());
  }
}

/** 一次 ReactHost 对应一个 FabricRuntime */
struct FabricRuntime {
  std::unique_ptr<Runtime> runtime;
  std::shared_ptr<ComponentDescriptorRegistry> registry;
  std::unique_ptr<MountingManagerBridge> mountingManagerBridge;
  std::unique_ptr<Scheduler> scheduler;
  float density{1};

  /** 依赖齐了就建 Scheduler，并把 nativeFabricUIManager 挂到 JS global 上 */
  void ensureScheduler() {
    if (scheduler != nullptr || runtime == nullptr || mountingManagerBridge == nullptr) return;

    scheduler = std::make_unique<Scheduler>(registry, mountingManagerBridge.get(), runtime.get(), density);
    facebook::react::installFabricUIManagerBinding(*runtime, *scheduler);
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "Scheduler + nativeFabricUIManager 已就绪");
  }
};

FabricRuntime* toRuntime(jlong handle) {
  return reinterpret_cast<FabricRuntime*>(handle);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_minirn_fabric_FabricJni_nativeCreateRuntime(JNIEnv* env, jclass /*clazz*/) {
  try {
    JavaVM* javaVm = nullptr;
    env->GetJavaVM(&javaVm);
    TextMeasurement::setJavaVM(javaVm);

    auto* fabricRuntime = new FabricRuntime();
    fabricRuntime->runtime = std::make_unique<Runtime>();
    fabricRuntime->registry = std::make_shared<ComponentDescriptorRegistry>();

    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "QuickJS 运行时已创建");
    return reinterpret_cast<jlong>(fabricRuntime);
  } catch (const std::exception& e) {
    throwJavaException(env, std::string("创建 JS 运行时失败: ") + e.what());
    return 0;
  }
}

extern "C" JNIEXPORT void JNICALL
Java_com_minirn_fabric_FabricJni_nativeDestroyRuntime(JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
  delete toRuntime(handle);
}

extern "C" JNIEXPORT void JNICALL
Java_com_minirn_fabric_FabricJni_nativeSetPixelRatio(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jfloat density) {
  auto* fabricRuntime = toRuntime(handle);
  if (fabricRuntime == nullptr) return;

  fabricRuntime->density = density;
  __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "像素密度 = %.2f", density);
  fabricRuntime->ensureScheduler();
}

extern "C" JNIEXPORT void JNICALL
Java_com_minirn_fabric_FabricJni_nativeSetMountingManager(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jobject mountingManager) {
  auto* fabricRuntime = toRuntime(handle);
  if (fabricRuntime == nullptr) return;

  fabricRuntime->mountingManagerBridge =
      std::make_unique<MountingManagerBridge>(env, mountingManager);
  fabricRuntime->ensureScheduler();
}

extern "C" JNIEXPORT void JNICALL
Java_com_minirn_fabric_FabricJni_nativeStartSurface(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint surfaceId,
    jfloat width,
    jfloat height) {
  auto* fabricRuntime = toRuntime(handle);
  if (fabricRuntime == nullptr || fabricRuntime->scheduler == nullptr) return;
  fabricRuntime->scheduler->startSurface(surfaceId, width, height);
}

extern "C" JNIEXPORT void JNICALL
Java_com_minirn_fabric_FabricJni_nativeUpdateSurfaceConstraints(
    JNIEnv* /*env*/,
    jclass /*clazz*/,
    jlong handle,
    jint surfaceId,
    jfloat width,
    jfloat height) {
  auto* fabricRuntime = toRuntime(handle);
  if (fabricRuntime == nullptr || fabricRuntime->scheduler == nullptr) return;
  fabricRuntime->scheduler->updateSurfaceConstraints(surfaceId, width, height);
}

extern "C" JNIEXPORT void JNICALL
Java_com_minirn_fabric_FabricJni_nativeDispatchEvent(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jint tag,
    jstring eventName,
    jfloat x,
    jfloat y) {
  auto* fabricRuntime = toRuntime(handle);
  if (fabricRuntime == nullptr || fabricRuntime->scheduler == nullptr) return;
  fabricRuntime->scheduler->dispatchEvent(
      tag, fromJavaString(env, eventName), static_cast<float>(x), static_cast<float>(y));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_minirn_fabric_FabricJni_nativeEvaluate(
    JNIEnv* env,
    jclass /*clazz*/,
    jlong handle,
    jstring code,
    jstring sourceURL) {
  auto* fabricRuntime = toRuntime(handle);
  if (fabricRuntime == nullptr || fabricRuntime->runtime == nullptr) {
    throwJavaException(env, "JS 运行时未初始化");
    return nullptr;
  }
  try {
    auto result = fabricRuntime->runtime->evaluateJavaScript(
        fromJavaString(env, code), fromJavaString(env, sourceURL));
    return toJavaString(env, result.isUndefined() ? "" : result.asString());
  } catch (const std::exception& e) {
    throwJavaException(env, e.what());
    return nullptr;
  }
}