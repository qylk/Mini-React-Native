/**
 * Demo App —— 一个色块 + 一行文字，点文字换背景色
 *
 * 界面故意做得极小，为的是把注意力全部放在"这一行 JSX 是怎么变成
 * 屏幕上的 Android View 的"这条链路上：
 *
 *   <View> / <Text>
 *     -> React Reconciler（Fabric HostConfig）建出 ShadowNode
 *     -> nativeFabricUIManager.createNode / appendChild（JSI，同步进 C++）
 *     -> completeRoot：C++ 用 Yoga 算 frame、diff 出 mutation
 *     -> MountingManager 在主线程改真实 Android View
 *
 * 点击这条链路是反着走的：
 *   手指 -> ReactSurfaceView.dispatchTouchEvent -> MountingManager 命中 tag
 *        -> Scheduler::dispatchEvent -> __fabricDispatchEvent
 *        -> JS 冒泡找到 Text 上的 onTouchEnd -> setState -> 一次新的 commit
 */
import React, { useState } from 'react';
import { AppRegistry, View, Text } from 'mini-rn';

/** 随机色：只随机色相，饱和度和亮度固定，保证白字一直看得清 */
function randomColor() {
  const hue = Math.floor(Math.random() * 360);
  return hslToHex(hue, 70, 55);
}

function hslToHex(h, s, l) {
  s /= 100;
  l /= 100;
  const k = (n) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n) => l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  const hex = (x) => Math.round(x * 255).toString(16).padStart(2, '0');
  return '#' + hex(f(0)) + hex(f(8)) + hex(f(4));
}

function App() {
  const [backgroundColor, setBackgroundColor] = useState('#3B6BFF');

  return (
    <View style={{ ...styles.box, backgroundColor }}>
      <Text style={styles.label} onTouchEnd={() => setBackgroundColor(randomColor())}>
        Hello MiniRN
      </Text>
    </View>
  );
}

const styles = {
  box: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  label: {
    color: '#FFFFFF',
    fontSize: 24,
    fontWeight: '700',
  },
};

AppRegistry.registerComponent('MiniRNApp', () => App);