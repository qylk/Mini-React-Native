#include "react/renderer/mounting/MountingManagerBridge.h"

#include <android/log.h>

#define LOG_TAG "MiniRN.Fabric"

namespace facebook::react {

namespace {

JNIEnv* attachCurrentThread(JavaVM* javaVm, bool& attached) {
  JNIEnv* env = nullptr;
  attached = false;
  if (javaVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
    if (javaVm->AttachCurrentThread(&env, nullptr) != JNI_OK) return nullptr;
    attached = true;
  }
  return env;
}

} // namespace

MountingManagerBridge::MountingManagerBridge(JNIEnv* env, jobject mountingManager) {
  env->GetJavaVM(&javaVm_);
  mountingManager_ = env->NewGlobalRef(mountingManager);

  jclass clazz = env->GetObjectClass(mountingManager);
  enqueueMethod_ =
      env->GetMethodID(clazz, "enqueueMountingTransaction", "(Ljava/lang/String;)V");
  env->DeleteLocalRef(clazz);

  if (enqueueMethod_ == nullptr) {
    __android_log_print(
        ANDROID_LOG_ERROR, LOG_TAG, "MountingManager 缺少 enqueueMountingTransaction(String)");
    env->ExceptionClear();
  }
}

MountingManagerBridge::~MountingManagerBridge() {
  if (mountingManager_ == nullptr) return;
  bool attached = false;
  JNIEnv* env = attachCurrentThread(javaVm_, attached);
  if (env != nullptr) env->DeleteGlobalRef(mountingManager_);
  if (attached) javaVm_->DetachCurrentThread();
}

void MountingManagerBridge::enqueueMountingTransaction(const std::string& transactionJson) {
  if (mountingManager_ == nullptr || enqueueMethod_ == nullptr) return;

  bool attached = false;
  JNIEnv* env = attachCurrentThread(javaVm_, attached);
  if (env == nullptr) return;

  jstring payload = env->NewStringUTF(transactionJson.c_str());
  env->CallVoidMethod(mountingManager_, enqueueMethod_, payload);
  env->DeleteLocalRef(payload);

  if (env->ExceptionCheck()) {
    env->ExceptionDescribe();
    env->ExceptionClear();
  }
  if (attached) javaVm_->DetachCurrentThread();
}

} // namespace facebook::react