"""把真机记下的使用记录还原成源码名字，生成 app/src/main/baselineProfiles/ 下的两个文件。

用法：python tools/perf/profile.py <mapping.txt> <启动记录> <完整记录>

1. ./gradlew :app:assemblePerf，装到真机，mapping.txt 在 app/build/outputs/mapping/perf/；
2. 每走完一段就让系统存盘并按记录编译：
   adb shell am force-stop <包名>; adb shell cmd package bg-dexopt-job <包名>
   （有的系统会悄悄跳过 cmd package compile -m speed-profile -f，bg-dexopt-job 走的是夜里那套真流程）
   只冷启动几次就导出的是「启动记录」；首页 / 发现滚动、搜索、详情、播放、电视换行都走过再导出的是「完整记录」；
3. 导出：adb shell pm dump-profiles <包名>，再 adb pull /data/misc/profman/<包名>-primary.prof.txt。

类名比方法更要紧：系统把记录里的类预先放进应用映像，冷启动不用现场加载和校验。
"""
import collections
import re
import sys
from pathlib import Path

MAIN = Path(__file__).resolve().parents[2] / "app/src/main"
PRIMITIVES = dict(void="V", boolean="Z", byte="B", short="S", char="C", int="I", long="J", float="F", double="D")
FLAGS = {"hot methods": "H", "startup methods": "S", "post startup methods": "P"}
HEAD = """# 自动生成，不要手改：真机上%s。
# 重新生成见 tools/perf/profile.py；手写的通配规则在 ../baseline-prof.txt
"""


def read_mapping(path):
    """混淆名 → 原类名；（混淆类, 混淆方法）→ 可能的原方法（返回类型, 全名, 参数）。"""
    classes, methods, current, last = {}, collections.defaultdict(list), None, None

    def flush():
        if last:
            methods[(current, last[0][0])].append(last[1])

    for line in Path(path).open(encoding="utf-8"):
        if line.lstrip().startswith("#"):
            continue
        if not line.startswith(" "):
            flush()
            last = None
            if m := re.match(r"^(\S+) -> (\S+):$", line):
                current = m[2]
                classes[current] = m[1]
        elif m := re.match(r"^\s+(?:(\d+:\d+):)?(\S+) (\S+)\((.*?)\)(?::\d+(?::\d+)?)? -> (\S+)$", line):
            key = (m[5], m[1])
            if last and (last[0] != key or m[1] is None):
                flush()
            last = (key, (m[2], m[3], m[4]))  # 同一段行号里最后一条是最外层方法，前面的是被内联进来的
    flush()
    return classes, methods


def descriptor(java):
    base = java.replace("[]", "").strip()
    return "[" * java.count("[]") + (PRIMITIVES.get(base) or "L" + base.replace(".", "/") + ";")


def rules(dump, classes, methods):
    """一份记录 → （类规则, 方法规则）。"""

    def original(java):
        base = java.replace("[]", "").strip()
        return classes.get(base, base) + java[len(base):]

    used, flags = set(), collections.defaultdict(set)
    for part in Path(dump).read_text(encoding="utf-8").split("=== ")[1:]:
        for dex in re.split(r"\n(?=\S+ \[index=)", part)[1:]:
            pieces = re.split(r"\n\t(hot methods|startup methods|post startup methods|classes): ", dex)
            for kind, body in zip(pieces[1::2], pieces[2::2]):
                if kind == "classes":
                    used |= {classes.get(c, c) for c in body.replace(",", " ").split() if re.fullmatch(r"[\w$.\-]+", c)}
                else:
                    for m in re.finditer(r"(\S+) (\S+)\.([\w$<>\-]+)\(([^)]*)\)\[", body):
                        flags[m.groups()].add(FLAGS[kind])
    found = set()
    for (returns, owner, name, params) in flags:
        args = [original(a.strip()) for a in params.split(",") if a.strip()]
        same = [x for x in set(methods.get((owner, name), [])) if len([a for a in x[2].split(",") if a]) == len(args)]
        exact = [x for x in same if [a for a in x[2].split(",") if a] == args]
        for ret, full, arg in exact or same:
            holder, _, simple = full.rpartition(".")
            home = classes.get(owner, owner)
            holder = holder or home
            if "." not in holder and "." in home:
                holder = home.rpartition(".")[0] + "." + holder  # 同包的类在映射里省略包名
            found.add(f"{descriptor(holder)}->{simple}({''.join(descriptor(a) for a in arg.split(',') if a)}){descriptor(ret)}")
        if not same and classes.get(owner, owner) == owner:
            found.add(f"{descriptor(owner)}->{name}({''.join(map(descriptor, args))}){descriptor(original(returns))}")
    return {descriptor(c) for c in used}, found


def stable(rule):
    """编译器生成的类每次构建编号都不同，写进去也对不上。"""
    return not any(x in rule for x in ("$$ExternalSynthetic", "$$InternalSynthetic", "$-CC")) and not rule.startswith("Lj$/")


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    names = read_mapping(sys.argv[1])
    start_classes, _ = rules(sys.argv[2], *names)
    all_classes, all_methods = rules(sys.argv[3], *names)
    # 手写的通配规则已经盖住的方法不再重复
    wild = re.findall(r"^[HSP]*(L.*?;)->\*\*\(", (MAIN / "baseline-prof.txt").read_text(encoding="utf-8"), re.M)
    covered = re.compile("|".join(re.escape(w).replace(r"\*\*", ".*").replace(r"\*", "[^/]*") + "->" for w in wild) or "$^")
    # 系统只在启动那一段记类；详情、搜索、播放这些后来才打开的页面只留下方法，所属的类要自己补上，否则第一次打开仍要现场加载
    owners = {m.split("->")[0] for m in all_methods}
    classes = sorted(filter(stable, start_classes | all_classes | owners))
    methods = sorted("HSP" + m for m in all_methods if stable(m) and not covered.match(m))
    startup = sorted(filter(stable, start_classes))
    out = MAIN / "baselineProfiles"
    out.mkdir(exist_ok=True)
    head = HEAD % "冷启动、首页 / 发现滚动、搜索、详情、播放、电视换行各走一遍后，系统记下的类和热点方法"
    (out / "baseline-prof.txt").write_text(head + "\n".join(classes + methods) + "\n", encoding="utf-8", newline="\n")
    head = HEAD % "冷启动时用到的类（R8 据此把它们排进主 dex）"
    (out / "startup-prof.txt").write_text(head + "\n".join(startup) + "\n", encoding="utf-8", newline="\n")
    print(f"类 {len(classes)}，方法 {len(methods)}，启动类 {len(startup)}")


if __name__ == "__main__":
    main()
