package com.github.mytv.box.spider.js

/**
 * 宿主注入 QuickJS 的脚本。
 *
 * - [NET]：M3 的 `assets/js/lib/net.js`（`req` 同步、`http` 异步，规范 §7.1.2），外加 `local` 双签名包装（§4.4.3 c）。
 * - [bootstrap]：M3 `JsSpider.SPIDER_STRING_CODE` 的扩展版：兼容三种入口（§7.1.3）与新旧两套方法名，
 *   统一包装成 home / homeVod / category / detail / search / play / live / action / proxy / sniffer / isVideo / destroy，
 *   内容类方法的返回值若为对象则 `JSON.stringify`（§4.4.1）。
 * - [CATVOD]：`import {Spider, net, local, …} from 'catvod'` 的精简实现（FongMi 新版 JS 源，§7.1）。
 */
internal object JsScripts {

    const val EMPTY_MODULE = """const empty = null;
export default empty;
export const JSEncrypt = empty;
export const NodeRSA = empty;
export const pako = empty;
export const JSON5 = empty;
export const mb = empty;
export const parse = empty;
export const stringify = empty;
export const inflate = empty;
export const deflate = empty;
export const gzip = empty;
export const ungzip = empty;
export const encrypt = empty;
export const decrypt = empty;"""

    /** 全局脚本（非模块）：在爬虫模块之前执行。 */
    const val NET = """
let req = (url, options) => http(url, Object.assign({ async: false }, options));

function http(url, options = {}) {
    if (options?.async === false) return _http(url, options);
    return new Promise(resolve => _http(url, Object.assign({
        complete: res => resolve(res)
    }, options))).catch(err => {
        console.error(String(err && err.message || err));
        return { ok: false, status: 500, url };
    });
}

globalThis.local = {
    get(...a) {
        if (a.length > 1) return __mybox_local_legacy('get', String(a[0]), String(a[1]), null);
        const v = __mybox_local('get', String(a[0]), null);
        if (v === null || v === undefined) return null;
        try { return JSON.parse(v); } catch (e) { return v; }
    },
    set(...a) {
        if (a.length > 2) return __mybox_local_legacy('set', String(a[0]), String(a[1]), a[2] == null ? '' : String(a[2]));
        return __mybox_local('set', String(a[0]), JSON.stringify(a[1] === undefined ? null : a[1]));
    },
    delete(...a) {
        if (a.length > 1) return __mybox_local_legacy('delete', String(a[0]), String(a[1]), null);
        return __mybox_local('delete', String(a[0]), null);
    }
};
"""

    /**
     * 启动模块：导入爬虫模块，取出实例并挂到 `globalThis[<key>]` 上的统一适配器。
     * [api] 已在 Kotlin 侧转义为 JS 字符串字面量。
     */
    fun bootstrap(apiLiteral: String, keyLiteral: String): String = """
import * as spider from $apiLiteral;
const g = globalThis;
let s = g.__JS_SPIDER__;
if (!s) {
    if (spider.__jsEvalReturn) {
        g.req = http;
        s = spider.__jsEvalReturn();
        g.__mybox_cat = true;
    } else if (spider.default) {
        const d = spider.default;
        if (typeof d === 'function') {
            const isClass = /^class[\s{]/.test(Function.prototype.toString.call(d));
            s = isClass ? new d() : d();
        } else {
            s = d;
        }
    }
}
if (s && s.is_cat) g.__mybox_cat = true;
const pick = (...names) => {
    for (const n of names) if (s && typeof s[n] === 'function') return s[n].bind(s);
    return null;
};
const text = v => (v === undefined || v === null) ? '' : (typeof v === 'string' ? v : JSON.stringify(v));
const run = async (fn, ...args) => fn ? await fn(...args) : undefined;
const bytes = v => {
    if (v instanceof ArrayBuffer) return Array.from(new Uint8Array(v));
    if (ArrayBuffer.isView(v)) return Array.from(new Uint8Array(v.buffer, v.byteOffset, v.byteLength));
    return v;
};
g[$keyLiteral] = {
    ok: !!s,
    init: async ext => { await run(pick('init'), ext); return ''; },
    home: async filter => text(await run(pick('home', 'homeContent'), filter)),
    homeVod: async () => text(await run(pick('homeVod', 'homeVideoContent'))),
    category: async (tid, pg, filter, ext) => text(await run(pick('category', 'categoryContent'), tid, pg, filter, ext)),
    detail: async id => {
        const old = pick('detail');
        return text(old ? await old(id) : await run(pick('detailContent'), [id]));
    },
    search: async (wd, quick, pg) => text(await run(pick('search', 'searchContent'), wd, quick, pg)),
    play: async (flag, id, flags) => text(await run(pick('play', 'playerContent'), flag, id, flags)),
    live: async url => text(await run(pick('live', 'liveContent'), url)),
    action: async a => text(await run(pick('action'), a)),
    proxy: async (...args) => {
        const fn = pick('proxy');
        if (!fn) return '';
        let r = await fn(...args);
        if (typeof r === 'string') return r;
        if (Array.isArray(r)) r = r.map((v, i) => i === 2 ? bytes(v) : v);
        return JSON.stringify(r);
    },
    sniffer: async () => !!(await run(pick('sniffer', 'manualVideoCheck'))),
    isVideo: async url => !!(await run(pick('isVideo', 'isVideoFormat'), url)),
    destroy: async () => { await run(pick('destroy')); return ''; }
};
"""

    /** `import … from 'catvod'`。网络走宿主 `_http`，存储走站点隔离的 `local`。 */
    const val CATVOD = """
const host = globalThis;
const siteKey = () => String(globalThis.__mybox_siteKey || '');

export function stringify(value) {
    const json = JSON.stringify(value);
    if (json === undefined) throw new TypeError('Value must be JSON');
    return json;
}

const cache = new Map();

function req(url, options = {}) {
    return http(url, Object.assign({}, options || {}, { async: true })).then(r => {
        if (r && r.ok === false && r.status === 500) return { code: '', headers: {}, content: '', error: 'Network request failed' };
        return r;
    });
}

async function json(url, options = {}) {
    if (options && options.buffer) throw new TypeError('JSON requests require text content');
    const r = await req(url, options);
    if (r.error) throw new Error(r.error);
    if (r.code < 200 || r.code >= 300) throw new Error('HTTP ' + r.code);
    return JSON.parse(r.content);
}

async function map(items, mapper, limit = 4) {
    const results = new Array(items.length);
    let index = 0;
    async function worker() {
        while (index < items.length) {
            const current = index++;
            results[current] = await mapper(items[current], current);
        }
    }
    await Promise.all(Array.from({ length: Math.max(1, Math.min(limit, items.length)) }, worker));
    return results;
}

function batch(requests, limit = 4) {
    return map(requests, item => req(item.url, item.options || {}), limit);
}

function sleep(ms) {
    return new Promise(resolve => setTimeout(resolve, ms));
}

async function cached(key, options, loader) {
    const hit = peek(key);
    if (hit !== null) return hit;
    const value = await loader();
    const ttl = options && options.ttl > 0 ? options.ttl : 0;
    cache.set(key, { value: JSON.parse(stringify(value)), expires: ttl ? Date.now() + ttl : Infinity });
    return value;
}

function peek(key) {
    const e = cache.get(key);
    if (!e) return null;
    if (Date.now() > e.expires) { cache.delete(key); return null; }
    return e.value;
}

function clearCache(key) {
    if (key == null) cache.clear(); else cache.delete(key);
}

function refresh(key, options, loader) {
    cache.delete(key);
    cached(key, options, loader).catch(e => console.error(String(e && e.message || e)));
}

export const net = {
    req, json, batch, map, sleep, cached, peek, clearCache, refresh,
    session: () => net,
    close() {},
    getCookie: url => __mybox_cookie('get', url, null),
    setCookie: (url, cookie) => __mybox_cookie('set', url, cookie),
    getUserAgent: () => 'okhttp/5',
    download() { return Promise.reject(new Error('当前客户端不支持 net.download')); },
    ws() { return Promise.reject(new Error('当前客户端不支持 net.ws')); },
    connect() { throw new Error('当前客户端不支持 net.connect'); },
    stream() { return Promise.reject(new Error('当前客户端不支持 net.stream')); },
    openStream() { return Promise.reject(new Error('当前客户端不支持 net.openStream')); }
};

export const local = {
    get(key, fallback = null) {
        const v = __mybox_local('get', String(key), null);
        if (v === null || v === undefined) return fallback;
        try { return JSON.parse(v); } catch (e) { return v; }
    },
    set(key, value) { __mybox_local('set', String(key), stringify(value)); },
    delete(key) { __mybox_local('delete', String(key), null); }
};

export const js = {
    eval(source, options = {}) { return __mybox_eval(String(source)); }
};

export const dialog = {
    show() { throw new Error('当前客户端不支持爬虫对话框'); }
};

export const wasm = undefined;
export const htmlQuery = undefined;

export function proxyUrl(params = {}, local = true) {
    return __mybox_proxyUrl(JSON.stringify(params || {}), local !== false);
}

export function danmakuUrl(id) {
    return 'spider://' + siteKey() + '/' + encodeURIComponent(String(id));
}

export function openWeb() {}

export function link(name, target) {
    return '[a=cr:' + stringify(target) + '/]' + name + '[/a]';
}

export function page(items, pg, limit, total) {
    pg = Math.max(1, Number(pg) || 1);
    limit = Math.max(1, Number(limit) || 20);
    if (total == null) {
        total = items.length;
        items = items.slice((pg - 1) * limit, pg * limit);
    }
    return { list: items, page: pg, pagecount: Math.max(1, Math.ceil(total / limit)), limit, total };
}

export const s2t = t => host.s2t(t);
export const t2s = t => host.t2s(t);
export const joinUrl = (a, b) => host.joinUrl(a, b);
export const md5X = t => host.md5X(t);
export const sha256X = t => host.sha256X(t);
export const randomX = n => host.randomX(n);
export const aesX = (...a) => host.aesX(...a);
export const desX = (...a) => host.desX(...a);
export const rsaX = (...a) => host.rsaX(...a);

function bindMethods(spider) {
    const names = new Set(['constructor', ...Object.getOwnPropertyNames(spider)]);
    for (let prototype = Object.getPrototypeOf(spider); prototype !== Object.prototype; prototype = Object.getPrototypeOf(prototype)) {
        for (const name of Object.getOwnPropertyNames(prototype)) {
            if (names.has(name)) continue;
            names.add(name);
            const method = Object.getOwnPropertyDescriptor(prototype, name).value;
            if (typeof method === 'function') Object.defineProperty(spider, name, { value: method.bind(spider), writable: true, configurable: true });
        }
    }
}

export class Spider {
    constructor() {
        this.siteKey = siteKey();
        this.net = net;
        this.local = local;
        this.js = js;
        this.wasm = wasm;
        this.dialog = dialog;
        bindMethods(this);
    }
    init(extend) {}
    homeContent(filter) { return { class: [] }; }
    homeVideoContent() { return { list: [] }; }
    categoryContent(tid, pg, filter, extend) { return { list: [] }; }
    detailContent(ids) { return { list: [] }; }
    searchContent(key, quick, pg = '1') { return { list: [] }; }
    playerContent(flag, id, vipFlags) { return {}; }
    liveContent(url) { return ''; }
    manualVideoCheck() { return false; }
    isVideoFormat(url) { return false; }
    proxy(params) { return [404, 'text/plain', '']; }
    action(action) { return {}; }
    danmaku(id, emit) { throw new Error('Spider does not support live danmaku'); }
    destroy() {}
    proxyUrl(params = {}, local = true) { return proxyUrl(params, local); }
    danmakuUrl(id) { return danmakuUrl(id); }
    link(name, target) { return link(name, target); }
    page(items, pg, limit, total) { return page(items, pg, limit, total); }
    log(message) { console.log(message); }
}

export default { Spider, net, local, js, dialog, wasm, proxyUrl, danmakuUrl, link, page, sha256X, randomX };
"""
}
