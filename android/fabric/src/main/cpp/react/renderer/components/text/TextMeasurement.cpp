#include "react/renderer/components/text/TextMeasurement.h"

#include <android/log.h>

#define LOG_TAG "MiniRN.Fabric"

namespace facebook::react {

JavaVM* TextMeasurement::javaVm_ = nullptr;
jclass TextMeasurement::helperClass_ = nullptr;
jmethodID TextMeasurement::measureMethod_ = nullptr;

void TextMeasurement::setJavaVM(JavaVM* javaVm) {
  javaVm_ = javaVm;
}

TextSize TextMeasurement::measure(
    const std::string& text,
    float fontSizeSp,
    bool bold,
    float maxWidthPx) {
  if (javaVm_ == nullptr) return {};

  JNIEnv* env = nullptr;
  bool attached = false;
  if (javaVm_->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
    if (javaVm_->AttachCurrentThread(&env, nullptr) != JNI_OK) {
      return {};
    }
    attached = true;
  }

  if (helperClass_ == nullptr) {
    jclass local = env->FindClass("com/minirn/fabric/TextMeasurementHelper");
    if (local == nullptr) {
      __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "找不到 TextMeasurementHelper");
      env->ExceptionClear();
      if (attached) javaVm_->DetachCurrentThread();
      return {};
    }
    helperClass_ = static_cast<jclass>(env->NewGlobalRef(local));
    env->DeleteLocalRef(local);
    measureMethod_ = env->GetStaticMethodID(helperClass_, "measure", "(Ljava/lang/String;FZF)[F");
    if (measureMethod_ == nullptr) {
      __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "找不到 TextMeasurementHelper.measure");
      env->ExceptionClear();
      if (attached) javaVm_->DetachCurrentThread();
      return {};
    }
  }

  jstring jText = env->NewStringUTF(text.c_str());
  auto* result = static_cast<jfloatArray>(
      env->CallStaticObjectMethod(helperClass_, measureMethod_, jText, fontSizeSp, bold, maxWidthPx));
  env->DeleteLocalRef(jText);

  TextSize size{};
  if (result != nullptr) {
    jfloat values[2] = {0, 0};
    env->GetFloatArrayRegion(result, 0, 2, values);
    env->DeleteLocalRef(result);
    size.width = values[0];
    size.height = values[1];
  }

  if (attached) javaVm_->DetachCurrentThread();
  return size;
}

} // namespace facebook::react
