# 移植自 TVBoxOS-M3（https://github.com/peter-wins/TVBoxOS-M3，AGPL-3.0）：pyramid/src/python/base/localProxy.py
from com.github.catvod import Proxy as CatVodProxy

class Proxy:
    # myBox：M3 在这里去掉了 `/proxy`，靠它的本地服务把根路径 `/` 也当作代理入口；myBox 的本地服务只在
    # `/proxy` 下挂爬虫代理，所以保留完整路径（`getProxyUrl()` → `http://127.0.0.1:<port>/proxy?do=py`）。
    def getUrl(self, local):
        return str(CatVodProxy.getUrl(local))

    def getPort(self):
        return int(CatVodProxy.getPort())
