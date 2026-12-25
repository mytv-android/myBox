#coding=utf-8
# FongMi 新版 Python 爬虫 SDK 的 net / local / js 适配（对齐 chaquo/src/main/python/runtime/net.py）。
# 宿主能力来自 myBox 已对齐 FongMi 签名的 com.github.catvod.net.Net / utils.Local / utils.Js；
# 这里只做 Python 值 <-> Java 调用的转换，流式读取、WebSocket 长连接等宿主尚未提供的接口保持报错。
import json
import threading


class NetAdapter:
    def __init__(self, native):
        self._native = native
        self._lock = threading.Lock()
        self._cache = {}
        self._closed = False

    def _check(self):
        if self._closed:
            raise RuntimeError("Java network owner closed")

    @staticmethod
    def _parts(parts, options):
        metadata, content = parts[0], parts[1]
        result = json.loads(str(metadata))
        if "error" not in result:
            if options.get("buffer") == 3:
                content = bytes(content)
            elif not isinstance(content, str):
                content = list(content)
        result["content"] = content
        return result

    def req(self, url, options=None):
        self._check()
        options = {} if options is None else options
        settings = json.dumps(options, ensure_ascii=False, separators=(",", ":"))
        return self._parts(self._native.reqParts(str(url), settings), options)

    def json(self, url, options=None):
        self._check()
        options = {} if options is None else options
        text = self._native.jsonText(str(url), json.dumps(options, ensure_ascii=False, separators=(",", ":")))
        return json.loads(str(text))

    def batch(self, requests, limit=4):
        self._check()
        if not isinstance(requests, list) or isinstance(limit, bool) or not isinstance(limit, int) or limit < 1:
            raise ValueError("batch requires a request list and positive limit")
        for item in requests:
            if not isinstance(item, dict) or not isinstance(item.get("url"), str) or (
                item.get("options") is not None and not isinstance(item["options"], dict)
            ):
                raise ValueError("Invalid batch request")
        settings = json.dumps(requests, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        values = self._native.batchParts(settings, limit)
        return [self._parts(values[i], requests[i].get("options") or {}) for i in range(len(requests))]

    def map(self, items, mapper, limit=4):
        self._check()
        if not isinstance(items, list) or not callable(mapper) or isinstance(limit, bool) or not isinstance(limit, int) or limit < 1:
            raise ValueError("map requires a list, callable mapper and positive limit")
        if not items:
            return []
        results = [None] * len(items)
        from concurrent.futures import ThreadPoolExecutor

        pool = ThreadPoolExecutor(max_workers=min(limit, len(items)))
        futures = [pool.submit(mapper, item, index) for index, item in enumerate(items)]
        try:
            for index, future in enumerate(futures):
                results[index] = future.result()
            return results
        except BaseException:
            for future in futures:
                future.cancel()
            pool.shutdown(wait=False)
            raise
        finally:
            pool.shutdown(wait=False)

    def sleep(self, ms):
        self._check()
        if isinstance(ms, bool) or not isinstance(ms, (int, float)) or ms < 0:
            raise ValueError("sleep requires nonnegative milliseconds")
        self._native.sleep(int(ms))

    def _store(self, key, options, value):
        ttl = options.get("ttl", 0) if isinstance(options, dict) else 0
        if isinstance(ttl, bool) or not isinstance(ttl, (int, float)) or ttl < 0:
            raise ValueError("Invalid cache TTL")
        expires = 0 if ttl == 0 else _now() + int(ttl)
        with self._lock:
            self._cache[str(key)] = (value, expires)

    def _peek_raw(self, key):
        with self._lock:
            entry = self._cache.get(str(key))
            if entry is None:
                return None
            value, expires = entry
            if expires and _now() > expires:
                self._cache.pop(str(key), None)
                return None
            return value

    def cached(self, key, options, loader):
        self._check()
        if not isinstance(key, str) or not key:
            raise ValueError("cached requires a nonempty string key")
        raw = self._peek_raw(key)
        if raw is not None:
            return json.loads(raw)
        value = loader()
        self._store(key, options, json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False))
        return value

    def cachedText(self, key, options, loader):
        self._check()
        if not isinstance(key, str) or not key:
            raise ValueError("cachedText requires a nonempty string key")
        raw = self._peek_raw(key)
        if raw is not None:
            return raw
        value = loader()
        text = json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        self._store(key, options, text)
        return text

    def peek(self, key):
        self._check()
        raw = self._peek_raw(key)
        return None if raw is None else json.loads(raw)

    def clearCache(self, key=None):
        self._check()
        with self._lock:
            if key is None:
                self._cache.clear()
            else:
                self._cache.pop(str(key), None)

    def refresh(self, key, options, loader):
        self._check()
        if not isinstance(key, str) or not key or not callable(loader):
            raise ValueError("refresh requires a key and callable loader")

        def run():
            try:
                value = loader()
                self._store(key, options, json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False))
            except Exception:
                pass

        threading.Thread(target=run, daemon=True).start()

    def session(self):
        self._check()
        return NetAdapter(self._native.session())

    def getUserAgent(self):
        return ""

    def getCookie(self, url):
        self._check()
        return str(self._native.getCookie(str(url)) or "")

    def setCookie(self, url, cookie):
        self._check()
        return bool(self._native.setCookie(str(url), str(cookie)))

    def download(self, url, path, options=None):
        self._check()
        from java.io import File

        settings = json.dumps({} if options is None else options, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        self._native.download(str(url), settings, File(str(path)))

    def ws(self, url, options=None):
        self._check()
        options = {} if options is None else options
        settings = json.dumps(options, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        return self._parts(self._native.wsParts(str(url), settings), options)

    def stream(self, source, options=None):
        raise NotImplementedError("当前客户端不支持 net.stream")

    def openStream(self, url, options=None):
        raise NotImplementedError("当前客户端不支持 net.openStream")

    def connect(self, url, options, callback):
        raise NotImplementedError("当前客户端不支持 net.connect")

    def close(self):
        if self._closed:
            return
        self._closed = True
        try:
            self._native.close()
        except Exception:
            pass

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        self.close()


class LocalAdapter:
    def __init__(self, native):
        self._native = native

    def get(self, key, default=None):
        value = self._native.get(str(key))
        if value is None:
            return default
        return json.loads(str(value))

    def set(self, key, value):
        self._native.set(str(key), json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False))

    def delete(self, key):
        self._native.delete(str(key))


class JsAdapter:
    def __init__(self, native):
        self._native = native

    def eval(self, source, options=None):
        if not isinstance(source, str) or (options is not None and not isinstance(options, dict)):
            raise TypeError("Script requires source and an options dict")
        settings = json.dumps({} if options is None else options, ensure_ascii=False, allow_nan=False)
        return json.loads(str(self._native.eval(source, settings)))


def _now():
    import time

    return int(time.time() * 1000)
