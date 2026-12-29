// 文本测量的 JNI 桥 —— 对应 RN 里 ParagraphShadowNode 通过 TextLayoutManagerDelegate
// 回调 Java 的 TextLayoutManager.measureText。
//
// Fabric 的段落节点在 C++，但真正量文字还得靠 Android 的 StaticLayout，
// 所以 Yoga 的 measure 回调会跨一次 JNI 落到 Kotlin。
#pragma once

#include <jni.h>

#include <string>

namespace facebook::react {

struct TextSize {
  float width{0};
  float height{0};
};

class TextMeasurement {
 public:
  static void setJavaVM(JavaVM* javaVm);

  static TextSize measure(
      const std::string& text,
      float fontSizeSp,
      bool bold,
      float maxWidthPx);

 private:
  static JavaVM* javaVm_;
  static jclass helperClass_;
  static jmethodID measureMethod_;
};

} // namespace facebook::react
