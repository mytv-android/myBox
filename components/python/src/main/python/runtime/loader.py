#coding=utf-8
# 每个 Python 爬虫一份的模块运行时。语义对齐 FongMi/TV 新版 Python 运行时
# （chaquo/src/main/python/runtime/loader.py）：
# - 入口脚本与同目录的辅助模块都按「源地址的相对路径」加载，`import M3U8Filter` 和
#   `self.loadModule("M3U8Filter")` 都能找到；
# - `getDependence()` / `import` 的模块是普通 Python 模块，不要求导出 Spider；
#   只有入口脚本与 `self.loadSpider()` 才查找并实例化 Spider；
# - http(s)、file://、普通路径都支持相对解析；content:// 按 SAF 文档树解析同目录文档（myBox 扩展）。
import builtins
import hashlib
import json
import os
import re
import sys
import types
import uuid
from importlib.machinery import ModuleSpec
from urllib.parse import quote, unquote, urljoin, urlsplit
from urllib.request import url2pathname


class SourceNotFoundError(FileNotFoundError):
    pass


_CONTENT_BASE = re.compile(r"^(content://[^/]+/tree/)([^/]+)/document/([^/?#]+)$", re.I)


def _remove_dots(path):
    segments = path.split("/")
    out = []
    for index, segment in enumerate(segments):
        last = index == len(segments) - 1
        if index == 0:
            out.append(segment)
        elif segment == ".":
            if last:
                out.append("")
        elif segment == "..":
            if len(out) > 1:
                out.pop()
            if last:
                out.append("")
        else:
            out.append(segment)
    return "/".join(out) if out else "/"


def _resolve_content(source, reference):
    base = source.split("?", 1)[0].split("#", 1)[0]
    match = _CONTENT_BASE.match(base)
    if not match:
        return reference
    cut = len(reference)
    for sep in ("?", "#"):
        index = reference.find(sep)
        if index >= 0:
            cut = min(cut, index)
    rel, suffix = reference[:cut], reference[cut:]
    root_id = unquote(match.group(2))
    document_id = unquote(match.group(3))
    parent = document_id.rsplit("/", 1)[0] + "/" if "/" in document_id else document_id.split(":", 1)[0] + ":"
    merged = (root_id + rel) if rel.startswith("/") else (parent + rel)
    resolved = _remove_dots("/" + merged.lstrip("/")).lstrip("/")
    tree = match.group(1) + match.group(2)
    return tree + "/document/" + quote(resolved, safe="") + suffix


class Runtime:
    def __init__(self, source, site_key=""):
        self.source = str(source or "")
        self.site_key = str(site_key or "")
        self.namespace = "_mybox_py_" + uuid.uuid4().hex
        self.modules = {}
        self.references = {}
        self.declared = set()
        self.loading = set()
        self.spiders = {}
        self.net = None
        self.local = None
        self.js = None
        self.dialog = None
        self._closed = False
        self.entry = self._entry_name(self.source)

    @staticmethod
    def _entry_name(source):
        parsed = urlsplit(source)
        path = parsed.path if parsed.scheme else source.split("?", 1)[0].split("#", 1)[0]
        base = path.rsplit("/", 1)[-1] if path else ""
        name = base[:-3] if base.endswith(".py") else base
        return name if name.isidentifier() else "spider"

    def _check_open(self):
        if self._closed:
            raise RuntimeError("Python spider runtime is closed")

    def _full(self, name):
        return self.namespace + ("." + name if name else "")

    def _name(self, name):
        reference = str(name).strip()
        if reference.startswith("./"):
            reference = reference[2:]
        if reference.endswith(".py"):
            reference = reference[:-3]
        if not reference:
            raise ValueError("invalid Python dependency name")
        module = reference.replace("/", ".")
        if any(not part.isidentifier() for part in reference.split("/")):
            module = "_file_" + hashlib.sha256(reference.encode("utf-8")).hexdigest()
            self.references[module] = reference + ".py"
        return module

    def _reference(self, name):
        return self.references.get(name, name.replace(".", "/") + ".py")

    def _resolve(self, reference):
        if reference.startswith(("http://", "https://", "file://", "content://", "content:")):
            return reference
        if reference.startswith("/"):
            return reference
        source = self.source
        if not source:
            return reference
        scheme = urlsplit(source).scheme.lower() if "://" in source else ""
        if scheme in ("http", "https", "file"):
            return urljoin(source, reference)
        if scheme == "content":
            return _resolve_content(source, reference)
        return os.path.join(os.path.dirname(os.path.abspath(source)), reference)

    def _read_http(self, url):
        host = _host()
        if host is not None:
            try:
                raw = host.request("GET", url, None, None, True)
                payload = json.loads(str(raw))
            except Exception as error:
                raise IOError(str(error))
            if payload.get("error"):
                raise IOError(str(payload["error"]))
            code = int(payload.get("status_code", 0))
            if code < 200 or code >= 300:
                raise IOError("HTTP %d" % code)
            text = str(payload.get("text", "")).lstrip("\ufeff")
            return text.encode("utf-8")
        try:
            import requests

            response = requests.get(url, timeout=15)
        except Exception as error:
            raise IOError(str(error))
        if response.status_code < 200 or response.status_code >= 300:
            raise IOError("HTTP %d" % response.status_code)
        content = response.content
        if isinstance(content, str):
            content = content.encode("utf-8")
        return bytes(content)

    def _read_local(self, address):
        host = _host()
        if host is not None:
            try:
                text = host.readText(address)
            except AttributeError:
                text = None
            except Exception:
                text = None
            if text is not None:
                return str(text).encode("utf-8")
        if address.startswith("content:"):
            raise SourceNotFoundError(address)
        path = address
        if address.startswith("file:"):
            parsed = urlsplit(address)
            path = url2pathname(parsed.path)
            if parsed.netloc:
                path = "//" + parsed.netloc + path
        try:
            with open(path, "rb") as stream:
                return stream.read()
        except FileNotFoundError as error:
            raise SourceNotFoundError(error.errno, error.strerror, path) from error

    def _read(self, address):
        if address.startswith(("http://", "https://")):
            return self._read_http(address)
        return self._read_local(address)

    def _new_module(self, name, package, address=None):
        full = self._full(name)
        module = types.ModuleType(full)
        module.__package__ = full if package else full.rpartition(".")[0]
        module.__spec__ = ModuleSpec(full, loader=None, is_package=package)
        if address is not None:
            module.__file__ = address
        if package:
            module.__path__ = []
        module.__dict__["__builtins__"] = dict(vars(builtins), __import__=self._import)
        return module

    def _register(self, name, module):
        self.modules[name] = module
        sys.modules[module.__name__] = module
        if name:
            parent, _, child = name.rpartition(".")
            parent_module = self.modules.get(parent)
            if parent_module is not None:
                setattr(parent_module, child, module)

    def _unregister(self, name, module):
        if self.modules.get(name) is not module:
            return
        self.modules.pop(name, None)
        if sys.modules.get(module.__name__) is module:
            sys.modules.pop(module.__name__, None)
        parent, _, child = name.rpartition(".")
        parent_module = self.modules.get(parent)
        if parent_module is not None and getattr(parent_module, child, None) is module:
            delattr(parent_module, child)

    def _ensure_parent(self, name):
        parts = name.split(".")
        for index in range(1, len(parts)):
            parent = ".".join(parts[:index])
            if parent in self.modules:
                continue
            address = self._resolve(parent.replace(".", "/") + "/__init__.py")
            payload = None
            try:
                payload = self._read(address)
            except (SourceNotFoundError, IOError, OSError):
                payload = None
            module = self._new_module(parent, True, address if payload is not None else None)
            self._register(parent, module)
            if payload is not None:
                self.loading.add(parent)
                try:
                    exec(compile(payload, address, "exec"), module.__dict__)
                except BaseException:
                    self._unregister(parent, module)
                    raise
                finally:
                    self.loading.discard(parent)

    def _execute(self, name, payload, address, package=False):
        module = self._new_module(name, package, address)
        self.loading.add(name)
        self._register(name, module)
        try:
            exec(compile(payload, address, "exec"), module.__dict__)
        except BaseException:
            self._unregister(name, module)
            raise
        finally:
            self.loading.discard(name)
        return module

    def _root_package(self):
        module = self.modules.get("")
        if module is None:
            module = self._new_module("", True)
            self._register("", module)
        return module

    def _has_children(self, name):
        prefix = name + "."
        return any(item.startswith(prefix) for item in list(self.modules.keys()) + list(self.declared))

    def load_module(self, name):
        self._check_open()
        if name in self.modules:
            return self.modules[name]
        if name in self.loading:
            raise ImportError("Circular Python source loading")
        self._ensure_parent(name)
        address = self._resolve(self._reference(name))
        try:
            payload = self._read(address)
        except SourceNotFoundError:
            if self._has_children(name):
                module = self._new_module(name, True, address)
                self._register(name, module)
                return module
            raise
        return self._execute(name, payload, address)

    def load_reference(self, reference):
        return self.load_module(self._name(reference))

    def declare(self, reference):
        name = self._name(reference)
        self.declared.add(name)
        return name

    def load_entry(self, file_name):
        try:
            with open(file_name, "rb") as stream:
                payload = stream.read()
        except FileNotFoundError as error:
            raise SourceNotFoundError(error.errno, error.strerror, file_name) from error
        return self._execute(self.entry, payload, file_name)

    def _import(self, name, globals=None, locals=None, fromlist=(), level=0):
        self._check_open()
        if level:
            package = (globals or {}).get("__package__", "") or ""
            prefix = package.split(".")
            if level > len(prefix) or prefix[0] != self.namespace:
                raise ImportError("relative import outside Python spider runtime")
            parts = prefix[1:len(prefix) - level + 1]
            local_name = ".".join(filter(None, (".".join(parts), name)))
            module = self.load_module(local_name) if local_name else self._root_package()
        else:
            known = any(
                item == name or item.startswith(name + ".")
                for item in (list(self.modules.keys()) + list(self.declared))
            )
            if known:
                module = self.load_module(name)
            else:
                try:
                    return builtins.__import__(name, globals, locals, fromlist, level)
                except ModuleNotFoundError as error:
                    if error.name != name.split(".")[0]:
                        raise
                    try:
                        module = self.load_module(name)
                    except SourceNotFoundError:
                        raise error from None
        if fromlist:
            self._import_children(module, fromlist)
            return module
        if level:
            return module
        return self.modules.get(name.split(".")[0], module)

    def _import_children(self, module, fromlist, recursive=False):
        for item in fromlist:
            if not isinstance(item, str):
                raise TypeError("Import names must be strings")
            if item == "*":
                if not recursive and hasattr(module, "__all__"):
                    self._import_children(module, module.__all__, True)
            else:
                self._import_child(module, item)

    def _import_child(self, module, item):
        if not hasattr(module, "__path__"):
            return
        full = getattr(module, "__name__", "")
        relative = full[len(self.namespace):].lstrip(".") if full.startswith(self.namespace) else ""
        if not hasattr(module, item):
            self.load_module(".".join(filter(None, (relative, item))))

    def bind(self, spider, cls=None):
        self._check_open()
        spider.runtime = self
        spider.siteKey = self.site_key
        if cls is not None:
            cls.runtime = self
            cls.siteKey = self.site_key
        self.spiders[id(spider)] = spider
        return spider

    def spider_from_module(self, module, parent=None):
        from base.spider import Spider as BaseSpider

        cls = getattr(module, "Spider", None) if module is not None else None
        if not isinstance(cls, type) or cls is BaseSpider:
            return None
        spider = self.bind(cls())
        if parent is not None:
            for name in ("net", "local", "js", "dialog"):
                if hasattr(parent, name):
                    setattr(spider, name, getattr(parent, name))
        return spider

    def spider(self, name=None):
        from base.spider import Spider as BaseSpider

        key = self.entry if name is None else self._name(name)
        module = self.load_module(key)
        cls = getattr(module, "Spider", None)
        if not isinstance(cls, type) or cls is BaseSpider or not issubclass(cls, BaseSpider):
            raise TypeError("Python source must export a Spider subclass")
        return self.bind(cls(), cls)

    def close(self):
        if self._closed:
            return
        self._closed = True
        for module in list(self.modules.values()):
            full = getattr(module, "__name__", None)
            if full and sys.modules.get(full) is module:
                sys.modules.pop(full, None)
        self.modules.clear()
        self.references.clear()
        self.declared.clear()
        self.loading.clear()
        self.spiders.clear()
        for helper in (self.dialog, self.js, self.net):
            if helper is not None:
                try:
                    helper.close()
                except Exception:
                    pass


_host_cache = []


def _host():
    if _host_cache:
        return _host_cache[0]
    try:
        from com.github.mytv.box.spider.py import PyHost
    except Exception:
        PyHost = None
    _host_cache.append(PyHost)
    return PyHost
