/**
 * components/View.js —— 对应 RN 的 Libraries/Components/View/ViewNativeComponent.js
 * 也就是 RN 里那句 `requireNativeComponent('RCTView')`。
 *
 * 它只是转发：真正干活的是渲染器 HostConfig 里 type === 'RCTView' 那条路径。
 */
import { requireNativeComponent } from '../requireNativeComponent';

export const View = requireNativeComponent('RCTView');

export default View;