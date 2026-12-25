#coding=utf-8
# 移植自 TVBoxOS-M3（https://github.com/peter-wins/TVBoxOS-M3，AGPL-3.0）：pyramid/src/python/app.py
# 宿主（Kotlin `PythonSpider`）通过 `app.callAttr("<函数名>", ...)` 调用这里的函数（规范 §7.13.9.4）。
# myBox 改动：
# - 插件由宿主用 OkHttp 下载好再交给 `registerPlugin`（失败时沿用旧缓存），依赖插件同理；
# - HTTPS → Java HTTP 兜底（§7.13.7）改走 `com.github.mytv.box.spider.py.PyHost.request`；
# - 补 `searchContentPage`（三参分页搜索）、`isVideoFormat` / `manualVideoCheck` / `action` 转发、`proxy` 别名。
import os
import requests
from urllib import parse
import json
import sys
import crypto_protocol_dh  # noqa: F401  PyCryptodome Crypto.Protocol.DH 垫片
sys.dont_write_bytecode = True

# Keep Python requests as the default and fall back to the app's configured
# Java HTTP client when an HTTPS endpoint rejects the embedded transport.
_session_request = requests.sessions.Session.request
try:
    from com.github.mytv.box.spider.py import PyHost as _PythonHttp
except Exception:
    _PythonHttp = None

class _JavaResponse:
    def __init__(self, payload, url):
        self.status_code = int(payload.get("status_code", 0))
        self.headers = requests.structures.CaseInsensitiveDict(payload.get("headers", {}))
        self.text = payload.get("text", "")
        self.content = self.text.encode("utf-8")
        self.encoding = "utf-8"
        self.url = payload.get("url", url)
        self.ok = 200 <= self.status_code < 400
        self.cookies = requests.cookies.RequestsCookieJar()

    def json(self, **kwargs):
        return json.loads(self.text, **kwargs)

    def raise_for_status(self):
        if not self.ok:
            raise requests.HTTPError("%s Error for url: %s" % (self.status_code, self.url), response=self)

    def close(self):
        pass

def _java_request(session, method, url, kwargs):
    params = kwargs.get("params")
    if params:
        query = parse.urlencode(params, doseq=True)
        url += ("&" if "?" in url else "?") + query
    headers = dict(session.headers)
    headers.update(kwargs.get("headers") or {})
    # Let OkHttp's transparent gzip interceptor decode the response.
    headers.pop("Accept-Encoding", None)
    cookies = getattr(session, "cookies", None)
    extra_cookies = kwargs.get("cookies")
    pairs = []
    if cookies:
        pairs += [str(key) + "=" + str(value) for key, value in cookies.items()]
    if isinstance(extra_cookies, dict):
        pairs += [str(key) + "=" + str(value) for key, value in extra_cookies.items()]
    if pairs:
        headers["Cookie"] = "; ".join(pairs)
    body = kwargs.get("json")
    if body is not None:
        body = json.dumps(body, ensure_ascii=False)
        headers.setdefault("Content-Type", "application/json")
    elif kwargs.get("data") is not None:
        body = kwargs.get("data")
        if isinstance(body, dict):
            body = parse.urlencode(body, doseq=True)
            headers.setdefault("Content-Type", "application/x-www-form-urlencoded")
        elif isinstance(body, bytes):
            body = body.decode("utf-8", "ignore")
        elif not isinstance(body, str):
            body = str(body)
    else:
        body = ""
    raw = _PythonHttp.request(
        method,
        url,
        json.dumps({str(k): str(v) for k, v in headers.items()}, ensure_ascii=False),
        body,
        bool(kwargs.get("allow_redirects", True)),
    )
    payload = json.loads(str(raw))
    if "error" in payload:
        raise requests.RequestException(payload["error"])
    response = _JavaResponse(payload, url)
    set_cookie = response.headers.get("Set-Cookie")
    if set_cookie and cookies is not None:
        for item in str(set_cookie).split(","):
            pair = item.split(";", 1)[0].strip()
            if "=" in pair:
                key, value = pair.split("=", 1)
                cookies.set(key.strip(), value.strip())
    return response

_JAVA_FALLBACK_STATUS = (403, 429, 495, 496, 497, 525, 526, 527)

if not getattr(_session_request, "_tvbox_java_http_fallback", False):
    def _tvbox_session_request(self, method, url, **kwargs):
        if _PythonHttp is None or not str(url).lower().startswith("https://") or kwargs.get("stream"):
            return _session_request(self, method, url, **kwargs)
        try:
            response = _session_request(self, method, url, **kwargs)
            if response.status_code not in _JAVA_FALLBACK_STATUS:
                return response
        except requests.RequestException:
            response = None
        fallback = _java_request(self, method, url, kwargs)
        return fallback if response is None or fallback.status_code < response.status_code else response
    _tvbox_session_request._tvbox_java_http_fallback = True
    requests.sessions.Session.request = _tvbox_session_request

def pluginName(url):
    return url.split('?')[0].split('/')[-1].split('.')[0]

def registerPlugin(path, url):
    """宿主已把 url 下载到 path（或 url 本身是 file://）；登记名字 → 路径与 URL 里的 extend 参数。"""
    name = pluginName(url)
    gParam['SpiderPath'][name] = path
    paramList = parse.parse_qs(parse.urlparse(url).query).get('extend')
    gParam['SpiderParam'][name] = paramList[0] if paramList else ''
    return name

def registerPluginAlias(alias,fileName):
    if alias == None or alias == '':
        return
    name = fileName.split('/')[-1].split('.')[0]
    sPath = gParam['SpiderPath']
    sPath[alias] = fileName
    sParam = gParam['SpiderParam']
    sParam[alias] = sParam[name] if name in sParam.keys() else ''

def loadFromDisk(fileName, source=None, siteKey=""):
    from runtime.loader import Runtime
    runtime = Runtime(source if source else fileName, siteKey)
    runtime.load_entry(fileName)
    module = runtime.modules.get(runtime.entry)
    cls = getattr(module, "Spider", None) if module is not None else None
    if cls is None:
        runtime.close()
        return None
    if not isinstance(cls, type):
        runtime.close()
        raise TypeError("Python source must export a Spider subclass")
    spider = runtime.bind(cls(), cls)
    name = os.path.basename(fileName).split('.')[0] or runtime.entry
    gParam['SpiderList'][name] = spider
    return spider


def bindRuntime(ru, siteKey):
    runtime = getattr(ru, 'runtime', None)
    if runtime is None:
        return
    runtime.site_key = siteKey or getattr(ru, 'siteKey', '') or runtime.site_key
    try:
        from com.github.mytv.box.spider.py import PyHost
        from runtime.net import NetAdapter, LocalAdapter, JsAdapter
        from runtime.dialog import DialogAdapter
    except Exception:
        return
    if runtime.net is None:
        try:
            runtime.net = NetAdapter(PyHost.newNet(runtime.site_key))
            ru.net = runtime.net
        except Exception as error:
            print("Python net 接口不可用：", error)
    if runtime.local is None:
        try:
            runtime.local = LocalAdapter(PyHost.newLocal(runtime.site_key))
            ru.local = runtime.local
        except Exception as error:
            print("Python local 接口不可用：", error)
    if runtime.js is None:
        try:
            runtime.js = JsAdapter(PyHost.newJs())
            ru.js = runtime.js
        except Exception as error:
            print("Python js 接口不可用：", error)
    if runtime.dialog is None:
        try:
            runtime.dialog = DialogAdapter()
            ru.dialog = runtime.dialog
        except Exception as error:
            print("Python dialog 接口不可用：", error)

def str2json(content):
    return json.loads(content)

def dumps(result):
    return json.dumps(result, ensure_ascii=False)

def getDependenceList(ru):
    get_dependence = getattr(ru, 'getDependence', None)
    if callable(get_dependence):
        result = get_dependence()
        return [str(item) for item in result] if result is not None else []
    return []

def setExtendInfo(ru, extend):
    setter = getattr(ru, 'setExtendInfo', None)
    if callable(setter):
        setter(extend)
    else:
        setattr(ru, 'extend', extend)

gParam = {
    "SpiderList":{},
    "SpiderPath":{},
    "SpiderParam":{}
}

def getDependence(ru):
    return getDependenceList(ru)

def getName(ru):
    result = ru.getName()
    return result

def init(ru,extend):
    spoList = []
    spList = gParam['SpiderList']
    sPath = gParam['SpiderPath']
    sParam = gParam['SpiderParam']
    runtime = getattr(ru, 'runtime', None)
    if runtime is not None:
        bindRuntime(ru, getattr(ru, 'siteKey', '') or '')
    depExtend = sParam.get(nameOf(runtime), '') if runtime is not None else ''
    if not depExtend and runtime is not None:
        depExtend = queryParam(runtime.source, 'extend')
    for key in getDependenceList(ru):
        sp = None
        if runtime is not None:
            name = runtime.declare(key)
            module = runtime.load_module(name)
            sp = runtime.spider_from_module(module, ru)
            if sp is not None:
                spList[name] = sp
        elif key in spList.keys():
            sp = spList[key]
        elif key in sPath.keys():
            sp = loadFromDisk(sPath[key])
        if sp != None:
            setExtendInfo(sp, sParam.get(key, depExtend))
            spoList.append(sp)
    setExtendInfo(ru, extend)
    ru.init(spoList if len(spoList) > 0 else extend)


def nameOf(runtime):
    if runtime is None:
        return ''
    source = runtime.source.split('?')[0].split('#')[0]
    return source.split('/')[-1].split('.')[0]


def queryParam(url, name):
    query = parse.parse_qs(parse.urlparse(str(url)).query)
    values = query.get(name)
    return values[0] if values else ''

def homeContent(ru,filter):
    return dumps(ru.homeContent(filter))

def homeVideoContent(ru):
    return dumps(ru.homeVideoContent())

def categoryContent(ru,tid, pg, filter, extend):
    return dumps(ru.categoryContent(tid, pg, filter, str2json(extend)))

def detailContent(ru,array):
    return dumps(ru.detailContent(str2json(array)))

def playerContent(ru,flag,id,vipFlags):
    return dumps(ru.playerContent(flag,id,str2json(vipFlags)))

def liveContent(ru,url):
    result = ru.liveContent(url)
    return result if isinstance(result, str) else dumps(result)

def searchContent(ru,key,quick):
    return dumps(ru.searchContent(key,quick))

def searchContentPage(ru,key,quick,pg):
    # 旧源只认两参（M3 宿主从不传 pg）：带 pg 调用失败时退回两参
    try:
        return dumps(ru.searchContent(key,quick,pg))
    except TypeError:
        return dumps(ru.searchContent(key,quick))

def localProxy(ru,param):
    params = str2json(param)
    handler = getattr(ru, 'localProxy', None)
    result = handler(params) if callable(handler) else None
    if result is None:
        # FongMi 新 SDK 的源实现的是 proxy(params)；基类自带的 proxy 不参与兜底
        alt = getattr(ru, 'proxy', None)
        if callable(alt):
            from base.spider import Spider as BaseSpider
            if getattr(alt, '__func__', None) is not getattr(BaseSpider, 'proxy', None):
                result = alt(params)
    return result

def isVideoFormat(ru,url):
    handler = getattr(ru, 'isVideoFormat', None)
    return bool(handler(url)) if callable(handler) else False

def manualVideoCheck(ru):
    handler = getattr(ru, 'manualVideoCheck', None)
    return bool(handler()) if callable(handler) else False

def action(ru,action):
    handler = getattr(ru, 'action', None)
    if not callable(handler):
        return None
    result = handler(action)
    if result is None or isinstance(result, str):
        return result
    return dumps(result)

def destroy(ru):
    runtime = getattr(ru, 'runtime', None)
    try:
        ru.destroy()
    finally:
        if runtime is not None:
            runtime.close()

def run():
    pass

if __name__ == '__main__':
    run()
