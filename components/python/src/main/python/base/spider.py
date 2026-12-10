# 移植自 TVBoxOS-M3（https://github.com/peter-wins/TVBoxOS-M3，AGPL-3.0）：pyramid/src/python/base/spider.py
# myBox 改动（规范 §7.13.4 / §7.13.6 的已知坑）：
# - fetch / post 不再无条件 `encoding = 'utf-8'`：响应头声明了 charset 时以它为准，没有才用 utf-8；
# - getCache / setCache / delCache 直接走宿主存储（PyHost），不依赖本地服务的 `/cache` 路由；
# - 单例按「类自身」缓存（FongMi 同款），插件继承另一个插件的 Spider 时不会拿到父类的实例；
# - getProxyUrl 带上 siteKey，宿主能把代理请求交给正确的实例。
import re
import os
import json
import time
import requests
from lxml import etree
from abc import abstractmethod, ABCMeta
from importlib.machinery import SourceFileLoader
from base.localProxy import Proxy

try:
    from com.github.mytv.box.spider.py import PyHost as _PyHost
except Exception:  # 脱离宿主（本机调试）时没有 Java 桥
    _PyHost = None


class Spider(metaclass=ABCMeta):
    _instance = None

    def __init__(self):
        self.extend = ''

    def __new__(cls, *args, **kwargs):
        if cls.__dict__.get('_instance') is None:
            cls._instance = super().__new__(cls)
        return cls._instance

    @abstractmethod
    def init(self, extend=""):
        pass

    def homeContent(self, filter):
        pass

    def homeVideoContent(self):
        pass

    def categoryContent(self, tid, pg, filter, extend):
        pass

    def detailContent(self, ids):
        pass

    def searchContent(self, key, quick, pg="1"):
        pass

    def playerContent(self, flag, id, vipFlags):
        pass

    def liveContent(self, url):
        pass

    def localProxy(self, param):
        pass

    def isVideoFormat(self, url):
        pass

    def manualVideoCheck(self):
        pass

    def action(self, action):
        pass

    def destroy(self):
        pass

    def getName(self):
        pass

    def getDependence(self):
        return []

    def setExtendInfo(self, extend):
        self.extend = extend

    def loadSpider(self, name):
        return self.loadModule(name).Spider()

    def loadModule(self, name, fileName=None):
        path = fileName if fileName else os.path.join(os.path.join("../plugin"), f'{name}.py')
        return SourceFileLoader(name, path).load_module()

    def regStr(self, src, reg=None, group=1):
        if reg is None:
            return ''
        match = None
        try:
            match = re.search(reg, src)
        except Exception:
            pass
        if not match:
            try:
                match = re.search(src, reg)
            except Exception:
                pass
        return match.group(group) if match else ''

    def removeHtmlTags(self, src):
        clean = re.compile('<.*?>')
        return re.sub(clean, '', src)

    def cleanText(self, src):
        clean = re.sub('[\U0001F600-\U0001F64F\U0001F300-\U0001F5FF\U0001F680-\U0001F6FF\U0001F1E0-\U0001F1FF]', '',
                       src)
        return clean

    @staticmethod
    def _encoding(rsp):
        # 响应头声明了 charset 就用它（GBK 站点不再乱码），否则按 utf-8
        content_type = rsp.headers.get('Content-Type', '') or ''
        if 'charset=' not in content_type.lower():
            rsp.encoding = 'utf-8'
        return rsp

    def fetch(self, url, headers=None, cookies=None, params=None, timeout=15, verify=True, stream=False,
              allow_redirects=True):
        rsp = requests.get(url, params=params, cookies=cookies, headers=headers, timeout=timeout, verify=verify,
                           stream=stream, allow_redirects=allow_redirects)
        return self._encoding(rsp)

    def _clean_header_value(self, value):
        cleaned = value.strip()
        if cleaned.startswith("<!DOCTYPE html>"):
            cleaned = "DefaultValue"  # 根据需求替换为合适的默认值
        return cleaned

    def post(self, url, data=None, headers=None, cookies=None, params=None, json=None, timeout=15, verify=True, stream=False, allow_redirects=True):
        # 如果 headers 不为 None，则对其进行预处理
        if headers:
            headers = {k: self._clean_header_value(v) for k, v in headers.items()}

        rsp = requests.post(url, params=params, data=data, json=json, cookies=cookies, headers=headers, timeout=timeout, verify=verify, stream=stream, allow_redirects=allow_redirects)
        return self._encoding(rsp)

    def postJson(self, url, json, headers=None, cookies=None):
        rsp = requests.post(url, json=json, headers=headers, cookies=cookies)
        return self._encoding(rsp)

    def html(self, content):
        return etree.HTML(content)

    def xpText(self, root, expr):
        ele = root.xpath(expr)
        if len(ele) == 0:
            return ''
        else:
            return ele[0]

    def str2json(self, content):
        return json.loads(content)

    def json2str(self, content):
        return json.dumps(content, ensure_ascii=False)

    def getProxyUrl(self, local=True):
        url = f'{Proxy.getUrl(self, local)}?do=py'
        site_key = getattr(self, 'siteKey', None)
        if site_key:
            url += '&siteKey=' + requests.utils.quote(str(site_key), safe='')
        return url

    def log(self, msg):
        if isinstance(msg, dict) or isinstance(msg, list):
            print(json.dumps(msg, ensure_ascii=False))
        else:
            print(f'{msg}')

    def getCache(self, key):
        value = str(_PyHost.cacheGet(str(key))) if _PyHost is not None else ''
        if len(value) > 0:
            if value.startswith('{') and value.endswith('}') or value.startswith('[') and value.endswith(']'):
                try:
                    value = json.loads(value)
                except ValueError:
                    return value
                if type(value) == dict:
                    if not 'expiresAt' in value or value['expiresAt'] >= int(time.time()):
                        return value
                    else:
                        self.delCache(key)
                        return None
            return value
        else:
            return None

    def setCache(self, key, value):
        if type(value) in [int, float]:
            value = str(value)
        if type(value) == dict or type(value) == list:
            value = json.dumps(value, ensure_ascii=False)
        if value is None or len(value) == 0 or _PyHost is None:
            return 'failed'
        _PyHost.cacheSet(str(key), str(value))
        return 'succeed'

    def delCache(self, key):
        if _PyHost is None:
            return 'failed'
        _PyHost.cacheDel(str(key))
        return 'succeed'
