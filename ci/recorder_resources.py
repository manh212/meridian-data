from collections import defaultdict
from pathlib import Path
import re


resources = defaultdict(set)
for path in Path("src/main/java").rglob("*.java"):
    source = path.read_text(encoding="utf-8")
    if "com.google.android.accessibility.talkback.R" in source:
        for kind, name in re.findall(r"(?<!android\.)\bR\.(\w+)\.(\w+)", source):
            resources[kind].add(name)
print("package com.google.android.accessibility.talkback;")
print("public final class R {")
index = 0x7F010000
for kind, names in sorted(resources.items()):
    print(f"    public static final class {kind} {{")
    for name in sorted(names):
        index += 1
        print(f"        public static int {name} = {index};")
    print("    }")
print("}")
