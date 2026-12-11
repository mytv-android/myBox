#!/usr/bin/env python3
"""运行组件（Python 运行时 / BT 引擎 / JS 引擎）的发布工具，CI（.github/workflows/build.yml）与本地测试共用。

组件按 ABI 打成独立 APK（components/<id>），发布在 GitHub Releases 的 components 标签下，清单 components.json：

    {"schema": "mybox.components", "updatedAt": "...", "mirrors": [],
     "components": [{"id": "python", "compat": "api1", "revision": 1, "version": "...",
                     "files": {"arm64-v8a": {"name": "python-api1-r1-arm64-v8a.apk", "size": 1, "sha256": "..."}}}]}

旧 compat 的条目一直保留：旧版 app 只认自己的 compat，照样能下载。

    ./gradlew -q componentsInfo > info.json
    python tools/components.py plan --info info.json [--published components.json]
        打印还没发布（或缺 ABI）的组件 id，每行一个
    python tools/components.py collect --info info.json --ids python torrent [--published components.json] --out dist
        把构建好的 APK 复制到 dist/，合并出 dist/components.json
"""
import argparse
import hashlib
import json
import os
import shutil
import sys
from datetime import datetime, timezone

SCHEMA = "mybox.components"
ABIS = {"armv7": "armeabi-v7a", "arm64": "arm64-v8a", "x86": "x86", "x86_64": "x86_64"}
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def load_info(path):
    with open(path, encoding="utf-8") as f:
        text = f.read()
    # gradle -q 偶尔会在前面打印别的行：取最后一个 JSON 数组
    start = text.rfind("[{")
    return json.loads(text[start:]) if start >= 0 else []


def load_published(path):
    if path and os.path.isfile(path) and os.path.getsize(path) > 0:
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        if data.get("schema") not in (None, "", SCHEMA):
            sys.exit(f"不认识的清单格式：{data.get('schema')}")
        return data
    return {"schema": SCHEMA, "mirrors": [], "components": []}


def published_entry(published, cid, compat, revision):
    for c in published.get("components", []):
        if c.get("id") == cid and c.get("compat") == compat and int(c.get("revision", 0)) == revision:
            return c
    return None


def expected_abis(info):
    """组件要发布的 ABI：默认全部；info 里带 abis（逗号分隔）时只发那几个。"""
    value = (info.get("abis") or "").strip()
    if not value:
        return list(ABIS.values())
    return [abi.strip() for abi in value.split(",") if abi.strip()]


def cmd_plan(args):
    published = load_published(args.published)
    for info in load_info(args.info):
        entry = published_entry(published, info["id"], info["compat"], int(info["revision"]))
        if entry is None or set(entry.get("files", {})) != set(expected_abis(info)):
            print(info["id"])


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def cmd_collect(args):
    published = load_published(args.published)
    infos = {i["id"]: i for i in load_info(args.info)}
    os.makedirs(args.out, exist_ok=True)
    components = [c for c in published.get("components", [])]
    for cid in args.ids:
        info = infos[cid]
        compat, revision = info["compat"], int(info["revision"])
        files = {}
        for flavor, abi in ABIS.items():
            if abi not in expected_abis(info):
                continue
            if args.abis and abi not in args.abis:
                continue
            name = f"{cid}-{compat}-r{revision}-{abi}.apk"
            src = os.path.join(ROOT, "components", cid, "build", "outputs", "apk", flavor, args.build_type, name)
            if not os.path.isfile(src):
                sys.exit(f"找不到构建产物：{src}")
            shutil.copyfile(src, os.path.join(args.out, name))
            files[abi] = {"name": name, "size": os.path.getsize(src), "sha256": sha256(src)}
            print(f"{name}  {files[abi]['size']} bytes")
        components = [c for c in components if not (c.get("id") == cid and c.get("compat") == compat and int(c.get("revision", 0)) == revision)]
        components.append({"id": cid, "compat": compat, "revision": revision, "version": info.get("version", ""), "files": files})
    components.sort(key=lambda c: (c.get("id", ""), c.get("compat", ""), int(c.get("revision", 0))))
    manifest = {
        "schema": SCHEMA,
        "updatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "mirrors": published.get("mirrors", []),
        "components": components,
    }
    with open(os.path.join(args.out, "components.json"), "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
        f.write("\n")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    plan = sub.add_parser("plan", help="列出需要构建的组件")
    plan.add_argument("--info", required=True)
    plan.add_argument("--published")
    plan.set_defaults(func=cmd_plan)
    collect = sub.add_parser("collect", help="收集 APK、合并清单")
    collect.add_argument("--info", required=True)
    collect.add_argument("--ids", nargs="+", required=True)
    collect.add_argument("--published")
    collect.add_argument("--out", required=True)
    collect.add_argument("--build-type", default="release")
    collect.add_argument("--abis", nargs="*", help="只收集这些 ABI（本地测试用）")
    collect.set_defaults(func=cmd_collect)
    args = p.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
