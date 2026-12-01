#!/usr/bin/env python3
"""Packages a compiled Meridian plugin module into a `.mpk` archive (`manifest.json`,
`classes.dex`, and optional `assets/`) and updates the unified `catalog.json` (schema 2).
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(8192), b""):
            h.update(chunk)
    return h.hexdigest()


def find_sdk_tool(android_home: Path, subdir: str, tool_name: str) -> Path:
    candidates = sorted((android_home / subdir).glob(f"*/{tool_name}"))
    if not candidates:
        raise SystemExit(f"Could not find {tool_name} under {android_home / subdir}")
    return candidates[-1]


def package_plugin(args):
    android_home = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT", ""))
    if not android_home.is_dir():
        raise SystemExit("ANDROID_HOME is not set")

    d8 = find_sdk_tool(android_home, "build-tools", "d8")
    android_jar = find_sdk_tool(android_home, "platforms", "android.jar")

    module_dir = Path(args.module_dir).resolve()
    build_dir = module_dir / "build"
    classes_jar = build_dir / "intermediates/aar_main_jar/release/syncReleaseLibJars/classes.jar"
    if not classes_jar.is_file():
        found = sorted(build_dir.rglob("classes.jar"))
        if not found:
            raise SystemExit(f"No compiled classes.jar found under {build_dir}")
        classes_jar = found[0]

    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        aar_jars = tmp_dir / "aar-jars"
        aar_jars.mkdir()
        classpath_args = ["--lib", str(android_jar)]
        cp_file = build_dir / "plugin-classpath.txt"
        if cp_file.is_file():
            for idx, line in enumerate(cp_file.read_text(encoding="utf-8").splitlines()):
                line = line.strip()
                if not line:
                    continue
                p = Path(line)
                if not p.is_file():
                    continue
                if p.suffix == ".jar":
                    classpath_args.extend(["--classpath", str(p)])
                elif p.suffix == ".aar":
                    with zipfile.ZipFile(p) as zf:
                        if "classes.jar" in zf.namelist():
                            extracted = aar_jars / f"{idx}-{p.stem}.jar"
                            extracted.write_bytes(zf.read("classes.jar"))
                            classpath_args.extend(["--classpath", str(extracted)])

        dex_out = tmp_dir / "dex"
        dex_out.mkdir()
        cmd = [
            str(d8),
            "--release",
            "--min-api",
            "26",
            "--output",
            str(dex_out),
            *classpath_args,
            str(classes_jar),
        ]
        subprocess.check_call(cmd)
        dex_file = dex_out / "classes.dex"
        if not dex_file.is_file():
            raise SystemExit("d8 did not produce classes.dex")

        assets_dir = module_dir / "src/main/assets"
        asset_entries: dict[str, Path] = {}
        files_hashes: dict[str, str] = {}
        if assets_dir.is_dir():
            for p in sorted(assets_dir.rglob("*")):
                if p.is_file():
                    rel = "assets/" + p.relative_to(assets_dir).as_posix()
                    asset_entries[rel] = p
                    files_hashes[rel] = sha256_file(p)

        manifest = {
            "schema": 1,
            "id": args.plugin_id,
            "versionCode": args.version_code,
            "versionName": args.version_name,
            "minHostApi": args.min_host_api,
            "dex": "classes.dex",
            "dexSha256": sha256_file(dex_file),
            "files": files_hashes,
        }
        manifest_bytes = (json.dumps(manifest, indent=2) + "\n").encode("utf-8")

        out_dir = Path(args.output_dir)
        out_dir.mkdir(parents=True, exist_ok=True)
        mpk_name = f"{args.plugin_id}-{args.version_code}.mpk"
        mpk_path = out_dir / mpk_name
        with zipfile.ZipFile(mpk_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            zf.writestr("manifest.json", manifest_bytes)
            zf.write(dex_file, "classes.dex")
            for rel, p in sorted(asset_entries.items()):
                zf.write(p, rel)

        mpk_sha = sha256_file(mpk_path)
        mpk_size = mpk_path.stat().st_size
        print(f"Packaged {mpk_path} ({mpk_size} bytes, sha256={mpk_sha})")

        if args.catalog:
            cat_path = Path(args.catalog)
            if cat_path.is_file() and cat_path.read_text(encoding="utf-8").strip():
                catalog = json.loads(cat_path.read_text(encoding="utf-8"))
            else:
                catalog = {"schema": 2, "plugins": {}}
            if catalog.get("schema") != 2:
                catalog = {"schema": 2, "plugins": {}}
            catalog.setdefault("plugins", {})[args.plugin_id] = {
                "versionCode": args.version_code,
                "versionName": args.version_name,
                "minHostApi": args.min_host_api,
                "fileName": mpk_name,
                "bytes": mpk_size,
                "sha256": mpk_sha,
            }
            cat_path.parent.mkdir(parents=True, exist_ok=True)
            cat_path.write_text(json.dumps(catalog, indent=2) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--plugin-id", required=True)
    parser.add_argument("--module-dir", required=True)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--min-host-api", type=int, default=1)
    parser.add_argument("--output-dir", required=True)
    parser.add_argument("--catalog", default="")
    args = parser.parse_args()
    package_plugin(args)


if __name__ == "__main__":
    main()
