package com.github.mytv.box.conflux

/**
 * 注入扩展运行时的 JavaScript 垫片：`definePackage`、`ExtensionError`、`ctx` 的构造，
 * 以及一层 cheerio 风格的 DOM 包装（真正的解析与选择由 [ConfluxHtml] / Jsoup 完成）。
 *
 * 注意：这是原样执行的脚本，不是 Kotlin 模板；`$` 后不要跟 `{`，避免 Kotlin 字符串插值。
 */
internal object ConfluxShim {

    val SCRIPT: String = """
(function () {
  'use strict';

  var pkg = null;

  function definePackage(value) {
    if (pkg) throw new Error('definePackage 只能调用一次');
    if (!value || typeof value !== 'object') throw new Error('definePackage 需要一个对象');
    pkg = value;
    globalThis.__conflux_pkg = value;
    __conflux_manifest(JSON.stringify(value));
  }
  globalThis.definePackage = definePackage;

  function ExtensionError(options) {
    options = options || {};
    var message = options.message != null ? String(options.message) : String(options.code || 'ExtensionError');
    var error = new Error(message);
    error.name = 'ExtensionError';
    error.code = options.code != null ? String(options.code) : 'internal';
    error.retryable = options.retryable === true;
    return error;
  }
  globalThis.ExtensionError = ExtensionError;

  function httpCall(method, url, body, options) {
    var payload = null;
    if (body !== undefined && body !== null) {
      payload = typeof body === 'string' ? body : JSON.stringify(body);
    }
    var raw = __conflux_http(method, String(url), payload, JSON.stringify(options || {}));
    var response = JSON.parse(raw);
    return {
      status: response.status,
      headers: response.headers || {},
      data: response.data == null ? '' : response.data
    };
  }

  function storageGet(key) {
    var raw = __conflux_storage_get(String(key));
    if (raw === null || raw === undefined) return undefined;
    return JSON.parse(raw);
  }

  function storageSet(key, value, options) {
    var ttl = options && options.ttlSeconds != null ? Number(options.ttlSeconds) : -1;
    __conflux_storage_set(String(key), JSON.stringify(value === undefined ? null : value), ttl);
  }

  function storageRemove(key) {
    __conflux_storage_remove(String(key));
  }

  // ---- cheerio 包装 ----

  function Node(id) { this._id = id; }

  Object.defineProperty(Node.prototype, 'length', {
    get: function () { return __cfx_count(this._id); }
  });

  Node.prototype.find = function (selector) { return new Node(__cfx_select(this._id, String(selector))); };
  Node.prototype.filter = function (selector) { return new Node(__cfx_filter(this._id, String(selector))); };
  Node.prototype.text = function () { return __cfx_text(this._id); };
  Node.prototype.html = function () { return __cfx_html(this._id); };
  Node.prototype.attr = function (name, value) {
    if (arguments.length > 1) {
      __cfx_attr_set(this._id, String(name), value === null || value === undefined ? null : String(value));
      return this;
    }
    var result = __cfx_attr(this._id, String(name));
    return result === null || result === undefined ? undefined : result;
  };
  Node.prototype.prop = Node.prototype.attr;
  Node.prototype.val = function () {
    var result = __cfx_val(this._id);
    return result === null || result === undefined ? undefined : result;
  };
  Node.prototype.children = function (selector) {
    return new Node(__cfx_children(this._id, selector === undefined || selector === null ? null : String(selector)));
  };
  Node.prototype.parent = function () { return new Node(__cfx_parent(this._id)); };
  Node.prototype.next = function (selector) {
    return new Node(__cfx_next(this._id, selector === undefined || selector === null ? null : String(selector)));
  };
  Node.prototype.prev = function (selector) {
    return new Node(__cfx_prev(this._id, selector === undefined || selector === null ? null : String(selector)));
  };
  Node.prototype.closest = function (selector) { return new Node(__cfx_closest(this._id, String(selector))); };
  Node.prototype.eq = function (index) { return new Node(__cfx_eq(this._id, Number(index))); };
  Node.prototype.first = function () { return this.eq(0); };
  Node.prototype.last = function () { return this.eq(__cfx_count(this._id) - 1); };
  Node.prototype.is = function (selector) { return __cfx_is(this._id, String(selector)); };
  Node.prototype.hasClass = function (name) { return __cfx_has_class(this._id, String(name)); };
  Node.prototype.remove = function () { __cfx_remove(this._id); return this; };
  Node.prototype.each = function (fn) {
    var size = __cfx_count(this._id);
    for (var i = 0; i < size; i++) {
      var node = new Node(__cfx_eq(this._id, i));
      if (fn.call(node, i, node) === false) break;
    }
    return this;
  };
  Node.prototype.map = function (fn) {
    var out = [];
    this.each(function (i, node) { out.push(fn.call(node, i, node)); });
    out.get = function (index) { return index == null ? this : this[Number(index)]; };
    out.toArray = function () { return this.slice(); };
    return out;
  };
  Node.prototype.get = function (index) {
    if (index == null) {
      var all = [];
      var size = __cfx_count(this._id);
      for (var i = 0; i < size; i++) all.push(new Node(__cfx_eq(this._id, i)));
      return all;
    }
    return new Node(__cfx_eq(this._id, Number(index)));
  };
  Node.prototype.toArray = function () { return this.get(); };
  Node.prototype.toString = function () { return __cfx_html(this._id); };

  function makeLoader(rootId) {
    function loader(selector, context) {
      if (selector === undefined || selector === null) return new Node(rootId);
      if (selector instanceof Node) return selector;
      if (typeof selector === 'function') {
        selector({}, loader);
        return null;
      }
      var text = String(selector);
      if (text.length > 0 && text.charAt(0) === '<') return makeLoader(__cfx_parse(text));
      if (context instanceof Node) return context.find(text);
      return new Node(__cfx_select(rootId, text));
    }
    loader.root = function () { return new Node(rootId); };
    loader.load = function (html) { return makeLoader(__cfx_parse(String(html))); };
    loader.html = function () { return new Node(rootId).html(); };
    loader.parseHTML = function (html) { return new Node(__cfx_parse(String(html))); };
    return loader;
  }

  function makeContext(settings, locale) {
    return {
      locale: locale,
      settings: settings || {},
      http: {
        get: function (url, options) { return Promise.resolve(httpCall('GET', url, null, options)); },
        post: function (url, body, options) { return Promise.resolve(httpCall('POST', url, body, options)); }
      },
      storage: { get: storageGet, set: storageSet, remove: storageRemove },
      html: { load: function (html) { return makeLoader(__cfx_parse(String(html))); } }
    };
  }

  globalThis.__conflux_make_loader = makeLoader;

  globalThis.__conflux_invoke = async function (index, method, inputJson, settingsJson, locale) {
    if (!pkg) throw new ExtensionError({ code: 'internal', message: '扩展包没有调用 definePackage' });
    var extension = pkg.extensions && pkg.extensions[index];
    if (!extension) throw new ExtensionError({ code: 'internal', message: '扩展不存在：' + index });
    var fn = extension[method];
    if (typeof fn !== 'function') throw new ExtensionError({ code: 'internal', message: '扩展没有实现 ' + method });
    var ctx = makeContext(settingsJson ? JSON.parse(settingsJson) : {}, locale);
    var input = inputJson ? JSON.parse(inputJson) : {};
    var result = await fn(ctx, input);
    if (result === undefined) return 'null';
    return JSON.stringify(result);
  };

  globalThis.__conflux_has_package = function () { return pkg !== null; };
})();
""".trimIndent()
}
