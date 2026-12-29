// 对应 RN 的 react/renderer/mounting/MountingManager（跨 JNI 的那一半）
//
// C++ 算完 mutation 后要交给 Java 去改真实 View。RN 是通过
// FabricUIManager 的 Binding 调 MountingManager 的 Java 方法，这里做法相同：
// 持一个 Java 侧 MountingManager 的全局引用，调用 enqueueMountingTransaction(String)。
#pragma once

#include <jni.h>

#include <string>

namespace facebook::react {

class MountingManagerBridge {
 public:
  /** @param mountingManager com.minirn.fabric.MountingManager 实例 */
  MountingManagerBridge(JNIEnv* env, jobject mountingManager);
  ~MountingManagerBridge();

  MountingManagerBridge(const MountingManagerBridge&) = delete;
  MountingManagerBridge& operator=(const MountingManagerBridge&) = delete;

  /** 把一次挂载事务推给 Java（内部 post 到主线程执行） */
  void enqueueMountingTransaction(const std::string& transactionJson);

 private:
  JavaVM* javaVm_{nullptr};
  jobject mountingManager_{nullptr};
  jmethodID enqueueMethod_{nullptr};
};

} // namespace facebook::react