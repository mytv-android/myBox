#!/usr/bin/env python3
"""myBox 手动测试用的 TVBox mock 服务（仅标准库，单文件）。

用法：
    python tools/mock/server.py                 # 监听 0.0.0.0:8800，响应里的绝对地址用 http://10.0.2.2:8800
    python tools/mock/server.py --port 8811 --host 127.0.0.1

模拟器内的配置地址：http://10.0.2.2:8800/config.json
运行组件（Python / BT / JS 引擎）：/components/ 下的文件来自 --components-dir（默认 build/mock-components/components，
用 tools/components.py collect 生成），app 用 -Pmybox.componentsUrl=http://10.0.2.2:8800/components/ 构建
真实媒体只用两个公网测试流（mux HLS、ExoPlayer MKV），本地路径最多 302 过去。
每个请求在 stdout 打一行：时间 方法 路径 状态码 ua=…
"""
from __future__ import annotations

import argparse
import base64
import colorsys
import hashlib
import json
import math
import random
import re
import socket
import struct
import sys
import tempfile
import threading
import time
import traceback
import urllib.parse
import urllib.request
import zlib
from datetime import date, datetime, timedelta, timezone
from functools import lru_cache
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from xml.sax.saxutils import escape, quoteattr

MUX_HLS = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
MKV = ("https://storage.googleapis.com/exoplayer-test-media-1/mkv/"
       "android-screens-lavf-56.36.100-aac-avc-main-1280x720.mkv")
TZ8 = timezone(timedelta(hours=8))
HOST = "10.0.2.2"
BASE = "http://10.0.2.2:8800"  # main() 按 --host/--port 改写
COMPONENTS_DIR = Path(__file__).resolve().parents[2] / "build" / "mock-components" / "components"

# ------------------------------------------------------------------ 频道与点播数据
# (tvg-id, 路径 id, 名称, 分组, 频道号, 节目单风格)
CHANNELS = [
    ("CCTV1", "cctv1", "CCTV-1 综合", "央视", 1, "news"),
    ("CCTV5", "cctv5", "CCTV-5 体育", "央视", 5, "sports"),
    ("CCTV13", "cctv13", "CCTV-13 新闻", "央视", 13, "news"),
    ("HUNAN", "hunan", "湖南卫视", "卫视", 21, "general"),
    ("ZHEJIANG", "zhejiang", "浙江卫视", "卫视", 22, "general"),
    ("DONGFANG", "dongfang", "东方卫视", "卫视", 23, "general"),
    ("BEIJING", "beijing", "北京卫视", "卫视", 24, "general"),
    ("GDSPORT", "gdsport", "广东体育", "体育", 31, "sports"),
    ("WXSPORT", "wxsport", "五星体育", "体育", 32, "sports"),
]
CLASSES = [{"type_id": 1, "type_name": "剧集"}, {"type_id": 2, "type_name": "电影"}]


# ------------------------------------------------------------------ BT（S11 磁力与迅雷）

BT_NAME = "冰河纪事"
BT_PIECE = 256 * 1024
BT_ED2K = "ed2k://|file|%E5%86%B0%E6%B2%B3%E7%BA%AA%E4%BA%8B.E01.mkv|17248329|0123456789ABCDEF0123456789ABCDEF|/"


def bencode(v) -> bytes:
    if isinstance(v, int):
        return b"i%de" % v
    if isinstance(v, str):
        v = v.encode("utf-8")
    if isinstance(v, bytes):
        return b"%d:%s" % (len(v), v)
    if isinstance(v, list):
        return b"l" + b"".join(bencode(x) for x in v) + b"e"
    if isinstance(v, dict):
        items = sorted((k.encode("utf-8") if isinstance(k, str) else k, x) for k, x in v.items())
        return b"d" + b"".join(bencode(k) + bencode(x) for k, x in items) + b"e"
    raise TypeError(type(v))


@lru_cache(maxsize=1)
def bt_video() -> bytes:
    """种子里的正片：ExoPlayer 的 MKV 测试片，第一次用时下载到系统临时目录。"""
    cache = Path(tempfile.gettempdir()) / "mybox-mock" / "screens.mkv"
    if not cache.is_file():
        cache.parent.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(MKV, timeout=120) as r:
            cache.write_bytes(r.read())
    return cache.read_bytes()


@lru_cache(maxsize=1)
def bt_files() -> list[tuple[str, bytes]]:
    video = bt_video()
    return [
        (f"{BT_NAME}.E01.mkv", video),
        ("Sample.mkv", video[: 3 * 1024 * 1024]),
        (f"{BT_NAME}.E01.chs.srt", srt()),
        ("种子说明.txt", "myBox BT 测试种子：内容来自 ExoPlayer 测试片。".encode("utf-8")),
    ]


@lru_cache(maxsize=1)
def bt_torrent() -> tuple[bytes, str]:
    """多文件种子（v1）+ Web 种子；返回（种子字节，info hash）。"""
    data = b"".join(b for _, b in bt_files())
    pieces = b"".join(hashlib.sha1(data[i:i + BT_PIECE]).digest() for i in range(0, len(data), BT_PIECE))
    info = {"name": BT_NAME, "piece length": BT_PIECE, "pieces": pieces,
            "files": [{"length": len(b), "path": [n]} for n, b in bt_files()]}
    torrent = {"info": info, "url-list": [f"{BASE}/bt/seed/"], "created by": "myBox mock"}
    return bencode(torrent), hashlib.sha1(bencode(info)).hexdigest()


def bt_torrent_url() -> str:
    return f"{BASE}/bt/bingheji.torrent"


def bt_thunder() -> str:
    return "thunder://" + base64.b64encode(f"AA{bt_torrent_url()}ZZ".encode("utf-8")).decode("ascii")


def bt_magnet() -> str:
    return f"magnet:?xt=urn:btih:{bt_torrent()[1]}&dn={urllib.parse.quote(BT_NAME)}"


def r_bt_seed(h, m, q):
    """Web 种子：libtorrent 按 <url-list><种子名>/<文件路径> 带 Range 来取。"""
    parts = m.group(1).split("/")
    if len(parts) != 2 or parts[0] != BT_NAME:
        return h.send_body(404, "not found", "text/plain")
    body = dict(bt_files()).get(parts[1])
    if body is None:
        return h.send_body(404, "not found", "text/plain")
    rng = re.fullmatch(r"bytes=(\d*)-(\d*)", h.headers.get("Range", "") or "")
    if not rng:
        return h.send_body(200, body, "application/octet-stream")
    start = int(rng.group(1)) if rng.group(1) else len(body) - int(rng.group(2))
    end = int(rng.group(2)) if rng.group(1) and rng.group(2) else len(body) - 1
    end = min(end, len(body) - 1)
    chunk = body[start:end + 1]
    h.send_response(206)
    h.send_header("Content-Type", "application/octet-stream")
    h.send_header("Content-Range", f"bytes {start}-{end}/{len(body)}")
    h.send_header("Content-Length", str(len(chunk)))
    h.send_header("Accept-Ranges", "bytes")
    h.end_headers()
    if h.command != "HEAD":
        h.wfile.write(chunk)


def vods() -> list[dict]:
    def eps(n, f, prefix="第{}集"):
        return "#".join(f"{prefix.format(i)}${f(i)}" for i in range(1, n + 1))

    v1 = [("直连线路", lambda i: MUX_HLS),
          ("qiyi", lambda i: f"{BASE}/play/qiyi-{i}.html"),
          ("嗅探线路", lambda i: f"{BASE}/play/web-{i}.html"),
          ("slowline", lambda i: f"{BASE}/play/slow-{i}.html"),
          ("坏线路", lambda i: f"{BASE}/media/dead-{i}.m3u8")]
    items = [
        dict(vod_id=1, vod_name="解析测试剧", type_id=1, vod_remarks="全12集", vod_year="2026",
             vod_area="中国大陆", vod_actor="林小满,周北辰,许知意", vod_director="陈默",
             vod_content="五条线路分别覆盖直连、Json 解析、WebView 嗅探、慢接口超时与坏链。"
                         "用来验证解析回退、嗅探规则与播放器报错。",
             play=[(name, eps(12, f)) for name, f in v1]),
        dict(vod_id=2, vod_name="大兔子的一天", type_id=2, vod_remarks="HLS 多码率", vod_year="2008",
             vod_area="荷兰", vod_actor="大兔子,三只小坏蛋", vod_director="萨夏·戈德堡",
             vod_content="一只善良的大兔子被三只调皮的小动物捉弄，终于忍无可忍。"
                         "（Big Buck Bunny，自适应码率 HLS。）",
             play=[("直连HLS", "正片$" + MUX_HLS)]),
        dict(vod_id=3, vod_name="安卓屏幕录像", type_id=2, vod_remarks="MKV 720P", vod_year="2015",
             vod_area="美国", vod_actor="安卓机器人", vod_director="ExoPlayer 团队",
             vod_content="一段 1280×720 的 Matroska 屏幕录像，AVC + AAC，用于验证 MKV 容器。",
             play=[("直连MKV", "正片$" + MKV)]),
        dict(vod_id=4, vod_name="山河故梦", type_id=1, vod_remarks="更新至6集", vod_year="2025",
             vod_area="中国大陆", vod_actor="沈青禾,顾长风", vod_director="韩川",
             vod_content="乱世之中，少年与故国山河的约定。用于验证多集续播与进度记忆。",
             play=[("直连HLS", eps(6, lambda i: MUX_HLS))]),
        dict(vod_id=5, vod_name="长街烟火", type_id=1, vod_remarks="全4集", vod_year="2024",
             vod_area="中国香港", vod_actor="陈家乐,何晓晴", vod_director="梁一鸣",
             vod_content="老街小馆里的四段人间烟火。MKV 多集。",
             play=[("直连MKV", eps(4, lambda i: MKV))]),
        dict(vod_id=6, vod_name="跳转直链测试", type_id=2, vod_remarks="302 → HTTPS", vod_year="2026",
             vod_area="测试", vod_actor="无", vod_director="无",
             vod_content="本地 http 地址 302 跳到 https 的 HLS，检验播放器是否跟随跨协议跳转。",
             play=[("302跳转", "正片$" + f"{BASE}/media/redirect.m3u8")]),
        dict(vod_id=7, vod_name="点击嗅探测试", type_id=1, vod_remarks="需点击播放", vod_year="2026",
             vod_area="测试", vod_actor="无", vod_director="无",
             vod_content="页面不会自动创建 video，需要点击「点击播放」按钮后才出现可嗅探的媒体请求。",
             play=[("点击嗅探", eps(2, lambda i: f"{BASE}/play/web-{i}.html?needclick=1"))]),
        dict(vod_id=8, vod_name="冰河纪事", type_id=1, vod_remarks="BT 测试", vod_year="2026",
             vod_area="测试", vod_actor="无", vod_director="无",
             vod_content="种子文件、迅雷链接、磁力链接与 ed2k。种子带指向本服务的 Web 种子（BEP 19），不需要对等端；"
                         "种子里有两个视频、一个同名字幕和一个说明文件，验证文件选择页。磁力链接要先播过一次种子文件"
                         "（种子信息有缓存）才能离线打开。",
             play=[("种子文件", "第1集$" + bt_torrent_url()), ("迅雷链接", "第1集$" + bt_thunder()),
                   ("磁力", "第1集$" + bt_magnet()), ("电驴", "第1集$" + BT_ED2K)]),
    ]
    for v in items:
        play = v.pop("play")
        v["type_name"] = CLASSES[v["type_id"] - 1]["type_name"]
        v["vod_pic"] = f"{BASE}/poster/{v['vod_id']}.png"
        v["vod_time"] = "2026-12-01 20:00:00"
        v["vod_play_from"] = "$$$".join(p[0] for p in play)
        v["vod_play_url"] = "$$$".join(p[1] for p in play)
    return items


def config() -> dict:
    return {
        "sites": [{"key": "mock", "name": "测试站（解析/嗅探）", "type": 1,
                   "api": f"{BASE}/api.php/provide/vod/", "searchable": 1, "quickSearch": 1},
                  # 运行组件的测试站：打开时才下载 Python 运行时 / JS 引擎
                  {"key": "py_mock", "name": "Python 测试站", "type": 3, "api": f"{BASE}/spider/py_mock.py",
                   "searchable": 1},
                  {"key": "js_mock", "name": "JS 测试站", "type": 3, "api": f"{BASE}/spider/js_mock.js",
                   "searchable": 1}],
        "flags": ["qiyi"],
        "parses": [
            {"name": "Json聚合", "type": 1, "url": f"{BASE}/jx/json?url=", "ext": {"flag": ["qiyi"]}},
            {"name": "Json空接口", "type": 1, "url": f"{BASE}/jx/empty?url="},
            {"name": "Json慢接口", "type": 1, "url": f"{BASE}/jx/slow?url=", "ext": {"flag": ["slowline"]}},
            {"name": "普通嗅探", "type": 0, "url": f"{BASE}/jx/web?url="},
        ],
        # 两行公告：验证首页公告卡片的分页点与左右滑动（设计稿 S20）
        "notice": "测试公告：线路二本周六凌晨维护 2 小时，期间请用线路一。\n新增「长风资源」站点，支持 4K。",
        "ads": ["/ads/", "ads.example.com"],
        "rules": [{"name": "测试规则", "hosts": [HOST], "regex": ["/media/sniffed"], "exclude": ["/ads/"]}],
        "danmaku": f"{BASE}/danmaku?name={{name}}&episode={{episode}}",
        "lives": [
            {"name": "演示直播 m3u", "url": f"{BASE}/live.m3u", "epg": f"{BASE}/epg.xml",
             "logo": f"{BASE}/logo/{{name}}.png"},
            {"name": "演示直播 txt", "url": f"{BASE}/live.txt", "ua": "myBox-live-test",
             "epg": f"{BASE}/epg?ch={{name}}&date={{date}}"},
            {"name": "内联分组", "groups": [
                {"group": "央视", "channels": [{"name": "CCTV-1 综合", "urls": [f"{BASE}/live/cctv1.m3u8"]}]},
                {"group": "付费体育_1234", "channels": [{"name": "体育高清", "urls": [f"{BASE}/live/sport.m3u8"]}]},
            ]},
        ],
    }


# ------------------------------------------------------------------ PNG 生成（zlib + struct）
def png(w: int, h: int, rows: list[bytes]) -> bytes:
    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + r for r in rows)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def hue(seed: str) -> float:
    return hashlib.md5(seed.encode("utf-8")).digest()[0] / 255.0


def rgb(h: float, s: float, v: float) -> tuple[int, int, int]:
    return tuple(int(c * 255) for c in colorsys.hsv_to_rgb(h % 1.0, s, v))


@lru_cache(maxsize=256)
def logo_png(name: str) -> bytes:
    h = hue(name)
    outer, inner = bytes(rgb(h, 0.65, 0.70)), bytes(rgb(h, 0.30, 0.95))
    edge, mid = outer * 128, outer * 32 + inner * 64 + outer * 32
    return png(128, 128, [mid if 32 <= y < 96 else edge for y in range(128)])


@lru_cache(maxsize=64)
def poster_png(n: str) -> bytes:
    h = hue("poster-" + n)
    top, bot = rgb(h, 0.70, 0.90), rgb(h + 0.12, 0.85, 0.22)
    rows = []
    for y in range(450):
        t = y / 449
        rows.append(bytes(int(a + (b - a) * t) for a, b in zip(top, bot)) * 300)
    return png(300, 450, rows)


GIF_1X1 = (b"GIF89a\x01\x00\x01\x00\x80\x00\x00\x00\x00\x00\xff\xff\xff!\xf9\x04\x01\x00\x00\x00\x00"
           b",\x00\x00\x00\x00\x01\x00\x01\x00\x00\x02\x02D\x01\x00;")

# ------------------------------------------------------------------ 嗅探测试页
SNIFF_PAGE = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>测试解析页 第{n}集</title>
<style>
body{{background:#111;color:#eee;font-family:sans-serif;margin:0;padding:16px}}
h1{{font-size:20px}} #st{{color:#9c9}} video{{width:100%;background:#000;margin-top:12px}}
button{{font-size:18px;padding:10px 20px;border:0;border-radius:8px;background:#2a7;color:#fff}}
</style></head>
<body>
<h1>测试解析页 第{n}集</h1>
<p>来源：{src}</p>
<p id="st">页面已加载，1.5 秒后开始请求资源…</p>
<button id="play-btn">点击播放</button>
<div id="box"></div>
<script>
var ep = {n}, needClick = /[?&]needclick=1/.test(location.search);
function log(s) {{ document.getElementById('st').textContent = s; }}
function makeVideo() {{
  if (document.querySelector('video')) return;
  var v = document.createElement('video');
  v.src = '{base}/media/sniffed-{n}.m3u8';
  v.muted = true; v.controls = true; v.setAttribute('playsinline', '');
  document.getElementById('box').appendChild(v);
  var p = v.play();
  if (p && p.catch) p.catch(function (e) {{ log('play() 失败：' + e); }});
  log('已创建 video：' + v.src);
}}
document.getElementById('play-btn').onclick = makeVideo;
setTimeout(function () {{
  fetch('/ads/preroll.mp4').catch(function () {{}});
  var img = document.createElement('img'); img.src = '/ads/banner.gif'; document.body.appendChild(img);
  var s = document.createElement('script'); s.src = '/static/player.js'; document.head.appendChild(s);
  fetch('/api/getplay?ep=' + ep).then(function (r) {{ return r.json(); }})
    .then(function (j) {{ log('getplay：' + j.msg); }}).catch(function () {{}});
  if (needClick) log('needclick=1：请点击「点击播放」');
  else setTimeout(makeVideo, 2500);
}}, 1500);
</script>
</body></html>
"""


def sniff_page(n: int, src: str) -> str:
    return SNIFF_PAGE.format(n=n, src=escape(src), base=BASE)


# ------------------------------------------------------------------ 伪直播：mux VOD 循环成滑动窗口
class LiveSource:
    WINDOW = 30
    EPOCH = 1_700_000_000  # 固定纪元，让 media-sequence 只随墙钟增长

    def __init__(self):
        self.lock = threading.Lock()
        self.segs: list[tuple[float, str]] | None = None
        self.target = 10
        self.failed_at = 0.0

    @staticmethod
    def _fetch(url: str) -> tuple[str, str]:
        req = urllib.request.Request(url, headers={"User-Agent": "myBox-mock/1.0"})
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.read().decode("utf-8", "replace"), r.geturl()

    def _load(self):
        text, url = self._fetch(MUX_HLS)
        lines = [l.strip() for l in text.splitlines()]
        best = None
        for i, line in enumerate(lines):
            if line.startswith("#EXT-X-STREAM-INF"):
                bw_m = re.search(r"BANDWIDTH=(\d+)", line)
                bw = int(bw_m.group(1)) if bw_m else 0
                uri = next((x for x in lines[i + 1:] if x and not x.startswith("#")), None)
                if uri and (best is None or bw < best[0]):
                    best = (bw, urllib.parse.urljoin(url, uri))
        if best:
            text, url = self._fetch(best[1])
        segs, dur = [], None
        for line in text.splitlines():
            line = line.strip()
            if line.startswith("#EXTINF:"):
                dur = float(line[8:].split(",")[0])
            elif line and not line.startswith("#") and dur is not None:
                segs.append((dur, urllib.parse.urljoin(url, line)))
                dur = None
        if not segs:
            raise ValueError("变体播放列表里没有分片")
        self.segs, self.target = segs, math.ceil(max(d for d, _ in segs))
        print(f"[live] 已载入 {len(segs)} 个分片（{best[1] if best else url}），"
              f"总长 {sum(d for d, _ in segs):.0f}s", flush=True)

    def get(self):
        with self.lock:
            if self.segs is None and time.time() - self.failed_at > 60:
                try:
                    self._load()
                except Exception as e:  # 拉不到就 302 兜底，60 秒后再试
                    self.failed_at = time.time()
                    print(f"[live] 拉取 mux 失败，改用 302 兜底：{e!r}", flush=True)
            return self.segs

    def playlist(self, chan: str) -> str | None:
        segs = self.get()
        if not segs:
            return None
        n, total = len(segs), sum(d for d, _ in segs)
        offset = int(hashlib.md5(chan.encode("utf-8")).hexdigest(), 16) % int(total)  # 各频道错开
        cycles, rem = divmod(time.time() - self.EPOCH + offset, total)
        i, acc = 0, 0.0
        while i < n - 1 and acc + segs[i][0] <= rem:
            acc += segs[i][0]
            i += 1
        last = int(cycles) * n + i - 1  # 最后一个“已播完”的全局序号
        first = max(0, last - self.WINDOW + 1)
        out = ["#EXTM3U", "#EXT-X-VERSION:3", f"#EXT-X-TARGETDURATION:{self.target}",
               f"#EXT-X-MEDIA-SEQUENCE:{first}", f"#EXT-X-DISCONTINUITY-SEQUENCE:{first // n}"]
        for s in range(first, last + 1):
            if s % n == 0 and s != first:
                out.append("#EXT-X-DISCONTINUITY")  # VOD 回卷，时间戳重置
            d, u = segs[s % n]
            out += [f"#EXTINF:{d:.3f},", u]
        return "\n".join(out) + "\n"


LIVE = LiveSource()


def live_m3u() -> str:
    out = [f'#EXTM3U x-tvg-url="{BASE}/epg.xml" catchup="append" '
           'catchup-source="?playseek=${(b)yyyyMMddHHmmss}-${(e)yyyyMMddHHmmss}"']
    for tid, uid, name, group, chno, _ in CHANNELS:
        inf = (f'#EXTINF:-1 tvg-id="{tid}" tvg-name="{name}" tvg-logo="{BASE}/logo/{uid}.png" '
               f'tvg-chno="{chno}" group-title="{group}",{name}')
        if uid == "cctv1":  # 第一条线路是坏的，测自动换线
            out += [inf, f"{BASE}/live/dead.m3u8"]
        out += [inf, f"{BASE}/live/{uid}.m3u8"]
    return "\n".join(out) + "\n"


def live_txt() -> str:
    u = lambda uid: f"{BASE}/live/{uid}.m3u8"
    return "\n".join([
        "央视,#genre#",
        f"CCTV-1 综合,{BASE}/live/dead.m3u8#{u('cctv1')}",
        f"CCTV-5 体育,{u('cctv5')}",
        f"CCTV-13 新闻,{u('cctv13')}|user-agent=myBox-ua-test",
        "卫视,#genre#",
        f"湖南卫视,{u('hunan')}", f"浙江卫视,{u('zhejiang')}",
        f"东方卫视,{u('dongfang')}", f"北京卫视,{u('beijing')}",
        "体育,#genre#",
        f"广东体育,{u('gdsport')}", f"五星体育,{u('wxsport')}",
    ]) + "\n"


# ------------------------------------------------------------------ EPG
DRAMAS = ["山河故梦", "长街烟火", "南风知意", "云上人家", "海棠依旧"]
NEWS = ["新闻联播", "朝闻天下", "新闻30分", "晚间新闻", "天气预报", "焦点访谈", "午夜新闻"]
SPORTS = ["中超 江城对海城", "CBA 常规赛 北岸对南城", "体育新闻", "足球之夜",
          "网球公开赛 半决赛", "乒乓球世界杯 精选", "田径钻石联赛"]
SHOWS = ["欢乐周末", "城市之光", "纪录片 大河奔流", "动画剧场", "健康之路", "美食中国", "天气预报"]
PLOTS = ["沈青禾得知身世真相，决意北上。", "顾长风在渡口设伏，局势急转。", "旧友重逢，往事浮出水面。",
         "一封家书打乱了所有人的计划。", "大雪封山，众人被困古寺。"]
BLURBS = ["本期内容精彩纷呈，敬请收看。", "带您走近不一样的城市生活。", "现场直播，不容错过。",
          "权威发布，关注民生热点。", "精选集锦，回顾高光时刻。"]


def find_channel(name: str):
    norm = lambda s: re.sub(r"[\s\-_]", "", s).upper()
    k = norm(name)
    return next((c for c in CHANNELS if k in (norm(c[0]), norm(c[1]), norm(c[2]))), None)


def guess_kind(name: str) -> str:
    return "sports" if "体育" in name else "news" if "新闻" in name else "general"


def day_programmes(key: str, kind: str, day: date) -> list[tuple[datetime, datetime, str, str]]:
    rng = random.Random(f"{key}|{day.isoformat()}")
    t = datetime(day.year, day.month, day.day, tzinfo=TZ8)
    end_of_day = t + timedelta(days=1)
    drama, ep = rng.choice(DRAMAS), rng.randint(1, 30)
    out = []
    while t < end_of_day:
        e = min(t + timedelta(minutes=rng.randint(20, 90)), end_of_day)
        r = rng.random()
        pool = {"news": NEWS if r < .6 else SHOWS if r < .8 else None,
                "sports": SPORTS if r < .7 else NEWS if r < .85 else SHOWS}.get(
            kind, None if r < .5 else SHOWS if r < .75 else NEWS)
        if pool is None:
            ep += 1
            title, desc = f"{drama} 第 {ep} 集", f"第 {ep} 集：{rng.choice(PLOTS)}"
        else:
            title = rng.choice(pool)
            desc = f"{title}：{rng.choice(BLURBS)}"
        out.append((t, e, title, desc if rng.random() < 0.45 else ""))
        t = e
    return out


def epg_xml() -> str:
    today = datetime.now(TZ8).date()
    fmt = "%Y%m%d%H%M%S +0800"
    out = ['<?xml version="1.0" encoding="UTF-8"?>',
           '<!DOCTYPE tv SYSTEM "xmltv.dtd">', '<tv generator-info-name="myBox-mock">']
    for tid, uid, name, *_ in CHANNELS:
        out.append(f'  <channel id={quoteattr(tid)}><display-name lang="zh">{escape(name)}</display-name>'
                   f'<icon src={quoteattr(f"{BASE}/logo/{uid}.png")}/></channel>')
    for tid, _, _, _, _, kind in CHANNELS:
        for d in range(-7, 3):
            for s, e, title, desc in day_programmes(tid, kind, today + timedelta(days=d)):
                out.append(f'  <programme start="{s.strftime(fmt)}" stop="{e.strftime(fmt)}" channel={quoteattr(tid)}>'
                           f'<title lang="zh">{escape(title)}</title>'
                           + (f'<desc lang="zh">{escape(desc)}</desc>' if desc else "") + "</programme>")
    out.append("</tv>")
    return "\n".join(out) + "\n"


def epg_json(ch: str, day_s: str) -> dict:
    try:
        day = date.fromisoformat(day_s)
    except ValueError:
        day = datetime.now(TZ8).date()
    c = find_channel(ch)
    key, kind = (c[0], c[5]) if c else (ch, guess_kind(ch))
    data = [{"start": s.strftime("%H:%M"), "end": e.strftime("%H:%M") if e.date() == s.date() else "23:59",
             "title": title, "desc": desc} for s, e, title, desc in day_programmes(key, kind, day)]
    return {"epg_data": data, "channel_name": c[2] if c else ch, "date": day.isoformat()}


# ------------------------------------------------------------------ 弹幕
DM_WORDS = ["前方高能", "哈哈哈哈哈", "来了来了", "第一", "打卡", "名场面", "泪目了", "awsl", "666666",
            "这画质可以", "兔兔好可爱", "弹幕护体", "BGM 好评", "二刷报到", "有人吗？", "空降成功", "下饭神器",
            "前排围观", "这段笑死我了", "导演出来挨打", "特效经费在燃烧", "从片头看到这里的举手",
            "原来如此", "妙啊", "太真实了", "我直接好家伙", "这配色绝了", "保护我方兔兔", "高能预警！！！",
            "前方高能预警，非战斗人员请迅速撤离现场！！", "这一段我已经反复看了五遍了，每次都笑出声来",
            "有没有人和我一样是冲着这只兔子才点进来的？"]
DM_ESCAPED = ["A & B 联手了", "1 < 2 是常识", "<b>不是标签</b>", "猫&狗 大战", "左 << 右 >> 中"]
DM_COLORS = [16711680, 65280, 16776960, 52479, 16738740, 16744192]


def danmaku_xml(name: str, episode: str) -> str:
    rng = random.Random(f"{name}|{episode}")
    times = ([rng.uniform(0, 600) for _ in range(250)]
             + [min(600.0, max(0.0, rng.gauss(30, 4))) for _ in range(75)]
             + [min(600.0, max(0.0, rng.gauss(120, 5))) for _ in range(75)])
    rng.shuffle(times)
    out = ['<?xml version="1.0" encoding="UTF-8"?>', "<i>", "<chatserver>chat.bilibili.com</chatserver>",
           "<chatid>0</chatid>", "<mission>0</mission>", "<maxlimit>1000</maxlimit>", "<state>0</state>",
           "<real_name>0</real_name>", "<source>k-v</source>"]
    for idx, t in enumerate(times):
        mode = rng.choices([1, 4, 5], [80, 10, 10])[0]
        size = rng.choices([25, 18, 36], [80, 10, 10])[0]
        color = 16777215 if rng.random() < 0.8 else rng.choice(DM_COLORS)
        if idx < 3:
            # episode 已经是「第 N 集」这类名字，别再自己拼「第…集」
            text, t = f"《{name}》{episode} 打卡", 2.0 + idx * 1.5
        elif rng.random() < 0.04:
            text = rng.choice(DM_ESCAPED)
        else:
            text = rng.choice(DM_WORDS)
            if rng.random() < 0.3:
                text = (text + "，" + rng.choice(DM_WORDS))[:25]
        p = f"{t:.5f},{mode},{size},{color},{1764000000 + rng.randint(0, 3_000_000)},0,{rng.getrandbits(32):08x},{100000000000 + idx}"
        out.append(f'<d p="{p}">{escape(text)}</d>')
        if idx == 200:  # 故意放一条非法实体，测试宽松解析
            out.append('<d p="200.00000,1,25,16777215,1764000000,0,deadbeef,99999999999">A&B 非法实体</d>')
    out.append("</i>")
    return "\n".join(out) + "\n"


# ------------------------------------------------------------------ 字幕
SUB_CUES = ["【演示字幕】这是一条 GBK / UTF-8 字幕测试", "很久很久以前，森林里住着一只大兔子。",
            "它每天清晨都会出门，晒晒太阳，闻闻花香。", "林子里还住着三只调皮的小家伙。",
            "<i>“今天捉弄谁好呢？”</i>", "一只蝴蝶落在了大兔子的鼻尖上。",
            "大兔子笑了：真是美好的一天。", "可是，一颗松果从天而降——", "啪！正中脑门。",
            "第一行：双行字幕测试\n第二行：换行应正确显示", "大兔子揉了揉头，没有生气。",
            "小家伙们又扔来了第二颗、第三颗……", "蝴蝶被吓跑了。", "这一次，大兔子真的生气了。",
            "它转身走进树林深处。", "开始准备一个“小小的”计划。", "藤条、木棍、石块……",
            "特殊符号测试：<>&“”‘’《》【】", "计划完成，只等猎物上门。", "（未完待续）"]


def sub_cues():
    for i, text in enumerate(SUB_CUES):
        start = 2 + i * 9
        yield i + 1, start, start + (7 if i % 4 == 0 else 5), text


def ts(sec: float, sep: str) -> str:
    return f"{int(sec // 3600):02d}:{int(sec % 3600 // 60):02d}:{int(sec % 60):02d}{sep}{int(sec * 1000 % 1000):03d}"


def srt() -> bytes:
    body = "\r\n".join(f"{i}\r\n{ts(a, ',')} --> {ts(b, ',')}\r\n{t.replace(chr(10), chr(13) + chr(10))}\r\n"
                       for i, a, b, t in sub_cues())
    return body.encode("gbk")


def vtt() -> str:  # VTT 里 <>& 是标记字符：除 <i> 演示行外都转义（SRT 保留原样，测宽松解析）
    esc = lambda t: t if t.startswith("<i>") else escape(t)
    return "WEBVTT\n\n" + "\n".join(f"{i}\n{ts(a, '.')} --> {ts(b, '.')}\n{esc(t)}\n" for i, a, b, t in sub_cues())


# ------------------------------------------------------------------ 路由：处理函数签名统一为 (handler, match, query)
INDEX_LINKS = ["/config.json", "/api.php/provide/vod/", "/api.php/provide/vod/?ac=detail&ids=1,2",
               "/api.php/provide/vod/?t=1&pg=1", "/api.php/provide/vod/?wd=测试",
               "/jx/json?url=http://x/play/qiyi-1.html", "/jx/empty?url=x", "/jx/slow?url=x（25 秒）",
               "/jx/web?url=http://x/play/web-1.html", "/play/web-1.html", "/play/web-1.html?needclick=1",
               "/play/qiyi-1.html", "/play/slow-1.html", "/media/sniffed-1.m3u8", "/media/redirect.m3u8",
               "/media/dead-1.m3u8", "/live.m3u", "/live.txt", "/live/cctv1.m3u8", "/live/dead.m3u8",
               "/live/cctv1.m3u8?playseek=20261208190000-20261208193000", "/logo/cctv1.png", "/poster/1.png",
               "/epg.xml", "/epg?ch=CCTV-1 综合&date=", "/danmaku?name=解析测试剧&episode=1",
               "/subs/demo_gbk.srt", "/subs/demo_utf8.vtt"]
HTML = "text/html; charset=utf-8"
MP4_STUB = b"\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isom"


def r_index(h, m, q):
    today = datetime.now(TZ8).date().isoformat()
    items = "".join(f'<li><a href="{escape(l.split("（")[0] + (today if l.endswith("date=") else ""))}">'
                    f"{escape(l)}</a></li>" for l in INDEX_LINKS)
    h.send_body(200, f'<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">'
                     f"<title>myBox mock</title><h1>myBox mock 服务</h1><p>配置地址：{BASE}/config.json</p>"
                     f"<ul>{items}</ul>", HTML)


def r_vod(h, m, q):  # MacCMS JSON：ids → 详情；wd → 搜索；t/pg → 分类；无参 → 首页
    vs = vods()

    def page(res, pg=1):
        return {"code": 1, "msg": "数据列表", "page": pg, "pagecount": 1, "limit": "20",
                "total": len(res), "list": res if pg == 1 else []}
    if q.get("ids"):
        ids = {s.strip() for s in q["ids"].split(",")}
        return h.json(page([v for v in vs if str(v["vod_id"]) in ids]))
    if q.get("wd"):
        kw = q["wd"].strip().lower()
        return h.json(page([v for v in vs if kw in v["vod_name"].lower() or kw in v["vod_actor"].lower()]))
    if q.get("t"):
        pg = int(q["pg"]) if q.get("pg", "").isdigit() else 1
        return h.json(page([v for v in vs if str(v["type_id"]) == q["t"]], pg))
    keys = ("vod_id", "vod_name", "vod_pic", "vod_remarks", "type_id", "type_name")
    h.json({"code": 1, "class": CLASSES, "list": [{k: v[k] for k in keys} for v in vs]})


def r_jx_json(h, m, q):
    if "qiyi" in q.get("url", ""):
        h.json({"code": 200, "url": MUX_HLS, "header": {"User-Agent": "myBox-jx-test", "Referer": BASE + "/"}})
    else:
        h.json({"code": 404, "msg": "不支持", "url": ""})


def r_jx_slow(h, m, q):
    time.sleep(25)
    h.json({"code": 500, "url": ""})


def r_jx_web(h, m, q):
    u = q.get("url", "")
    n = re.search(r"-(\d+)\.html", u)
    h.send_body(200, sniff_page(int(n.group(1)) if n else 1, f"普通嗅探解析页，目标 {u}"), HTML)


def r_ads(h, m, q):
    name = m.group(1)
    if name.endswith(".gif"):
        h.send_body(200, GIF_1X1, "image/gif")
    elif name.endswith(".mp4"):
        h.send_body(200, MP4_STUB, "video/mp4")
    else:
        h.send_body(200, "ad", "text/plain")


def r_live(h, m, q):
    if m.group(1) == "dead":
        return h.send_body(404, "dead channel", "text/plain")
    pl = None if "playseek" in q else LIVE.playlist(m.group(1))  # 回看直接给 VOD
    if pl is None:
        return h.redirect(MUX_HLS)  # 回看，或拉不到 mux 分片表时的兜底
    h.send_body(200, pl, "application/vnd.apple.mpegurl")


# ------------------------------------------------------------------ 运行组件测试站（Python / JS 爬虫）
def py_spider() -> str:
    return f'''#coding=utf-8
import sys
sys.path.append('..')
from base.spider import Spider
from lxml import etree
import ujson
from Crypto.Hash import MD5


class Spider(Spider):
    def getName(self):
        return "Python 测试站"

    def init(self, extend=""):
        pass

    def _vod(self, n):
        ver = ".".join(str(x) for x in etree.LXML_VERSION[:3])
        return {{"vod_id": "py-%d" % n, "vod_name": "Python 影片 %d" % n, "vod_pic": "{BASE}/poster/%d.png" % n,
                "vod_remarks": "lxml " + ver + " · " + MD5.new(b"mybox").hexdigest()[:6]}}

    def homeContent(self, filter):
        return {{"class": [{{"type_id": "py", "type_name": "Python 分类"}}]}}

    def homeVideoContent(self):
        return {{"list": [self._vod(i) for i in range(1, 4)]}}

    def categoryContent(self, tid, pg, filter, extend):
        return {{"page": 1, "pagecount": 1, "limit": 20, "total": 3, "list": [self._vod(i) for i in range(1, 4)]}}

    def detailContent(self, ids):
        title = etree.HTML(self.fetch("{BASE}/").text).findtext(".//title") or ""
        v = self._vod(int(ids[0].split("-")[1]))
        v.update({{"vod_content": "首页标题：" + title + "；ujson " + ujson.dumps([1, 2]),
                  "vod_play_from": "Python", "vod_play_url": "第1集${MUX_HLS}"}})
        return {{"list": [v]}}

    def searchContent(self, key, quick, pg="1"):
        return {{"list": [self._vod(1)]}}

    def playerContent(self, flag, id, vipFlags):
        return {{"parse": 0, "url": id}}
'''


def js_spider() -> str:
    return """const BASE = "%s";
function vod(n) {
  return { vod_id: "js-" + n, vod_name: "JS 影片 " + n, vod_pic: BASE + "/poster/" + n + ".png", vod_remarks: "QuickJS" };
}
export default {
  init(ext) {},
  home(filter) { return JSON.stringify({ class: [{ type_id: "js", type_name: "JS 分类" }] }); },
  homeVod() { return JSON.stringify({ list: [vod(4), vod(5), vod(6)] }); },
  category(tid, pg, filter, extend) { return JSON.stringify({ page: 1, pagecount: 1, list: [vod(4), vod(5), vod(6)] }); },
  detail(id) {
    const v = vod(parseInt(id.split("-")[1]));
    v.vod_play_from = "JS";
    v.vod_play_url = "第1集$%s";
    return JSON.stringify({ list: [v] });
  },
  search(wd, quick, pg) { return JSON.stringify({ list: [vod(4)] }); },
  play(flag, id, flags) { return JSON.stringify({ parse: 0, url: id }); },
};
""" % (BASE, MUX_HLS)


def r_component(h, m, q):
    f = (COMPONENTS_DIR / m.group(1)).resolve()
    if COMPONENTS_DIR.resolve() not in f.parents or not f.is_file():
        return h.send_body(404, "no such component file", "text/plain")
    ctype = "application/json; charset=utf-8" if f.suffix == ".json" else "application/vnd.android.package-archive"
    h.send_body(200, f.read_bytes(), ctype)


ROUTES = [(re.compile(p), fn) for p, fn in [
    (r"/", r_index),
    (r"/config\.json", lambda h, m, q: h.json(config())),
    (r"/api\.php/provide/vod/?", r_vod),
    (r"/jx/json", r_jx_json),
    (r"/jx/empty", lambda h, m, q: h.json({"code": 200, "url": ""})),
    (r"/jx/slow", r_jx_slow),
    (r"/jx/web", r_jx_web),
    (r"/play/(qiyi|web|slow)-(\d+)\.html",
     lambda h, m, q: h.send_body(200, sniff_page(int(m.group(2)), f"{m.group(1)} 播放页"), HTML)),
    (r"/media/sniffed-\d+\.m3u8|/media/redirect\.m3u8", lambda h, m, q: h.redirect(MUX_HLS)),
    (r"/media/.*", lambda h, m, q: h.send_body(404, "dead link", "text/plain")),  # dead-<n>.m3u8 等
    (r"/ads/(.*)", r_ads),
    (r"/static/player\.js",
     lambda h, m, q: h.send_body(200, "console.log('player');\n", "application/javascript; charset=utf-8")),
    (r"/api/getplay", lambda h, m, q: h.json({"code": 200, "msg": "ok", "ep": q.get("ep", "")})),
    (r"/live\.m3u", lambda h, m, q: h.send_body(200, live_m3u(), "audio/x-mpegurl; charset=utf-8")),
    (r"/live\.txt", lambda h, m, q: h.send_body(200, live_txt(), "text/plain; charset=utf-8")),
    (r"/live/(.+)\.m3u8", r_live),
    (r"/logo/(.+)\.png", lambda h, m, q: h.send_body(200, logo_png(m.group(1)), "image/png", cache=True)),
    (r"/poster/(\d+)\.png", lambda h, m, q: h.send_body(200, poster_png(m.group(1)), "image/png", cache=True)),
    (r"/epg\.xml", lambda h, m, q: h.send_body(200, epg_xml(), "application/xml; charset=utf-8")),
    (r"/epg", lambda h, m, q: h.json(epg_json(q.get("ch") or q.get("name") or "", q.get("date", "")))),
    (r"/danmaku", lambda h, m, q: h.send_body(200, danmaku_xml(q.get("name", ""), q.get("episode", "")),
                                              "text/xml; charset=utf-8")),
    (r"/subs/demo_gbk\.srt", lambda h, m, q: h.send_body(200, srt(), "application/x-subrip")),
    (r"/bt/bingheji\.torrent", lambda h, m, q: h.send_body(200, bt_torrent()[0], "application/x-bittorrent")),
    (r"/bt/seed/(.+)", r_bt_seed),
    (r"/subs/demo_utf8\.vtt", lambda h, m, q: h.send_body(200, vtt(), "text/vtt; charset=utf-8")),
    (r"/spider/py_mock\.py", lambda h, m, q: h.send_body(200, py_spider(), "text/x-python; charset=utf-8")),
    (r"/spider/js_mock\.js", lambda h, m, q: h.send_body(200, js_spider(), "application/javascript; charset=utf-8")),
    (r"/components/([\w.\-]+)", r_component),
]]


# ------------------------------------------------------------------ HTTP 服务
class Handler(BaseHTTPRequestHandler):
    server_version = "myBoxMock/1.0"
    # HTTP/1.1 长连接：HTTP/1.0「写完就关」在 Windows + 模拟器 NAT 下偶发把响应尾部截断
    # （客户端报 unexpected end of stream），所有响应都带 Content-Length，长连接安全
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # 统一走 log_request
        pass

    def log_request(self, code="-", size="-"):
        ua = self.headers.get("User-Agent", "") if getattr(self, "headers", None) else ""
        short = ua if "myBox" in ua or len(ua) <= 40 else ua.split(" ")[0] + "..."
        code = int(code) if isinstance(code, int) else code
        print(f"{datetime.now():%H:%M:%S} {self.command} {self.path} {code} ua={short}", flush=True)

    def do_GET(self):
        u = urllib.parse.urlsplit(self.path)
        q = {k: v[0] for k, v in urllib.parse.parse_qs(u.query, keep_blank_values=True).items()}
        path = urllib.parse.unquote(u.path)
        for rx, fn in ROUTES:
            m = rx.fullmatch(path)
            if m:
                try:
                    fn(self, m, q)
                except ConnectionError:
                    pass
                except Exception:
                    traceback.print_exc()
                    try:
                        self.send_body(500, "internal error", "text/plain")
                    except Exception:
                        pass
                return
        self.send_body(404, "not found", "text/plain")

    do_HEAD = do_GET

    def send_body(self, code: int, body, ctype: str, cache: bool = False):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Cache-Control", "max-age=3600" if cache else "no-cache")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def json(self, obj, code: int = 200):
        self.send_body(code, json.dumps(obj, ensure_ascii=False, indent=1), "application/json; charset=utf-8")

    def redirect(self, url: str):
        self.send_response(302)
        self.send_header("Location", url)
        self.send_header("Content-Length", "0")
        self.end_headers()


class Server(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = sys.platform != "win32"  # Windows 上 SO_REUSEADDR 会允许两个实例抢同一端口

    def shutdown_request(self, request):
        # 先半关写端、等客户端读完自己关（lingering close）：直接 close 在 Windows + 模拟器 NAT 下会发 RST，
        # 把还在路上的响应尾部丢掉
        try:
            request.shutdown(socket.SHUT_WR)
            request.settimeout(2)
            while request.recv(4096):
                pass
        except OSError:
            pass
        self.close_request(request)

    def handle_error(self, request, client_address):
        if isinstance(sys.exc_info()[1], ConnectionError):
            return  # 客户端中途断开（播放器切线、WebView 关闭）很常见，不刷屏
        super().handle_error(request, client_address)


def main():
    global HOST, BASE, COMPONENTS_DIR
    ap = argparse.ArgumentParser(description="myBox TVBox mock server")
    ap.add_argument("--port", type=int, default=8800, help="监听端口（默认 8800）")
    ap.add_argument("--host", default="10.0.2.2", help="响应里绝对 URL 的主机名（模拟器看宿主机是 10.0.2.2）")
    ap.add_argument("--bind", default="0.0.0.0", help="监听地址（默认 0.0.0.0）")
    ap.add_argument("--components-dir", default=str(COMPONENTS_DIR), help="/components/ 下发的运行组件目录")
    a = ap.parse_args()
    HOST, BASE = a.host, f"http://{a.host}:{a.port}"
    COMPONENTS_DIR = Path(a.components_dir)
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="backslashreplace")  # 重定向到文件/管道时也用 UTF-8
    except Exception:
        pass
    srv = Server((a.bind, a.port), Handler)
    threading.Thread(target=LIVE.get, daemon=True).start()  # 预热直播分片表
    print(f"myBox mock 已启动：监听 {a.bind}:{a.port}，配置地址 {BASE}/config.json", flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        srv.server_close()


if __name__ == "__main__":
    main()
