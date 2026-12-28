/**
 * 引擎 polyfill —— 在 bundle 最前面执行
 *
 * 1) console：裸 V8 运行时没有 console（j2v8 里 console.log 是个空函数，不会报错也不会有输出），
 *    所以把它接到 Native 注入的 __fbLog 上 —— RN 也是这么做的（它的 console 模块最后落到
 *    Native 的日志里）。
 * 2) 定时器：React 的调度器（scheduler 包）需要 setTimeout / setImmediate 来"让出"执行权，
 *    裸引擎里没有，这里补上。
 *
 * 简化点：真正的定时器需要像 RN 的 JSTimers 那样，把回调 id 交给 Native，
 * 由 Native 用 Handler.postDelayed 定时后再回调 JS 线程；我们这里退化成微任务，
 * 对"只关心首屏渲染"的 demo 足够用。
 */
(function (global) {
  /* ---------------- console -> Native 日志 ---------------- */
  var nativeLog = typeof global.__fbLog === 'function' ? global.__fbLog : null;

  function stringify(value) {
    if (typeof value === 'string') return value;
    try {
      return JSON.stringify(value);
    } catch (e) {
      return String(value);
    }
  }

  // 防止"宿主把 console.log 又转发回 __fbLog"造成无限递归
  var emitting = false;

  function emit(level, args) {
    if (emitting) return;
    emitting = true;
    try {
      var parts = Array.prototype.map.call(args, stringify).join(' ');
      var text = level === 'log' ? parts : level.toUpperCase() + ': ' + parts;
      if (nativeLog) nativeLog(text);
    } finally {
      emitting = false;
    }
  }

  if (!global.console) global.console = {};
  var levels = ['log', 'info', 'warn', 'error', 'debug'];
  for (var i = 0; i < levels.length; i++) {
    (function (level) {
      global.console[level] = function () {
        emit(level, arguments);
      };
    })(levels[i]);
  }

  /* ---------------- 定时器 ---------------- */
  if (typeof global.setTimeout === 'function') return;

  var nextId = 1;

  global.setTimeout = function (fn, _delay) {
    var args = Array.prototype.slice.call(arguments, 2);
    var id = nextId++;
    Promise.resolve().then(function () {
      fn.apply(null, args);
    });
    return id;
  };

  global.clearTimeout = function (_id) {};
  global.setInterval = function () { return 0; };
  global.clearInterval = function (_id) {};
  global.setImmediate = function (fn) { return global.setTimeout(fn, 0); };
  global.clearImmediate = function (id) { global.clearTimeout(id); };
})(typeof globalThis !== 'undefined' ? globalThis : this);