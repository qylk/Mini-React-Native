/* MiniRN 业务包 —— built by scripts/bundle.mjs */
if (typeof metroRequire !== 'function') {
  throw new Error('业务包必须先加载公共依赖包（loader.android.bundle.js）');
}
define(function (module, exports, require) {
var __create = Object.create;
var __defProp = Object.defineProperty;
var __defProps = Object.defineProperties;
var __getOwnPropDesc = Object.getOwnPropertyDescriptor;
var __getOwnPropDescs = Object.getOwnPropertyDescriptors;
var __getOwnPropNames = Object.getOwnPropertyNames;
var __getOwnPropSymbols = Object.getOwnPropertySymbols;
var __getProtoOf = Object.getPrototypeOf;
var __hasOwnProp = Object.prototype.hasOwnProperty;
var __propIsEnum = Object.prototype.propertyIsEnumerable;
var __defNormalProp = (obj, key, value) => key in obj ? __defProp(obj, key, { enumerable: true, configurable: true, writable: true, value }) : obj[key] = value;
var __spreadValues = (a, b) => {
  for (var prop in b || (b = {}))
    if (__hasOwnProp.call(b, prop))
      __defNormalProp(a, prop, b[prop]);
  if (__getOwnPropSymbols)
    for (var prop of __getOwnPropSymbols(b)) {
      if (__propIsEnum.call(b, prop))
        __defNormalProp(a, prop, b[prop]);
    }
  return a;
};
var __spreadProps = (a, b) => __defProps(a, __getOwnPropDescs(b));
var __copyProps = (to, from, except, desc) => {
  if (from && typeof from === "object" || typeof from === "function") {
    for (let key of __getOwnPropNames(from))
      if (!__hasOwnProp.call(to, key) && key !== except)
        __defProp(to, key, { get: () => from[key], enumerable: !(desc = __getOwnPropDesc(from, key)) || desc.enumerable });
  }
  return to;
};
var __toESM = (mod, isNodeMode, target) => (target = mod != null ? __create(__getProtoOf(mod)) : {}, __copyProps(
  // If the importer is in node compatibility mode or this is not an ESM
  // file that has been converted to a CommonJS file using a Babel-
  // compatible transform (i.e. "__esModule" has not been set), then set
  // "default" to the CommonJS "module.exports" for node compatibility.
  isNodeMode || !mod || !mod.__esModule ? __defProp(target, "default", { value: mod, enumerable: true }) : target,
  mod
));

// app/index.js
var import_jsx_runtime = require("node_modules/react/jsx-runtime.js");
var import_react = __toESM(require("node_modules/react/index.js"));
var import_mini_rn = require("packages/mini-rn/index.js");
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
  const hex = (x) => Math.round(x * 255).toString(16).padStart(2, "0");
  return "#" + hex(f(0)) + hex(f(8)) + hex(f(4));
}
function App() {
  const [backgroundColor, setBackgroundColor] = (0, import_react.useState)("#3B6BFF");
  return /* @__PURE__ */ (0, import_jsx_runtime.jsx)(import_mini_rn.View, { style: __spreadProps(__spreadValues({}, styles.box), { backgroundColor }), children: /* @__PURE__ */ (0, import_jsx_runtime.jsx)(import_mini_rn.Text, { style: styles.label, onTouchEnd: () => setBackgroundColor(randomColor()), children: "Hello MiniRN" }) });
}
var styles = {
  box: {
    flex: 1,
    alignItems: "center",
    justifyContent: "center"
  },
  label: {
    color: "#FFFFFF",
    fontSize: 24,
    fontWeight: "700"
  }
};
import_mini_rn.AppRegistry.registerComponent("MiniRNApp", () => App);

}, "app/index.js", ["node_modules/react/jsx-runtime.js","node_modules/react/index.js","packages/mini-rn/index.js"]);
metroRequire("app/index.js");
