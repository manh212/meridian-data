#!/usr/bin/env python3
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import tempfile
import zipfile


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def find_sdk_tool(android_home: Path, subdir: str, tool_name: str) -> Path:
    candidates = sorted((android_home / subdir).glob(f"*/{tool_name}"))
    if not candidates:
        raise SystemExit(f"Could not find {tool_name} under {android_home / subdir}")
    return candidates[-1]


def load_meta(meta_path: str) -> dict:
    if not meta_path:
        return {}
    p = Path(meta_path)
    if not p.is_file():
        return {}
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return {}


def update_catalog(
    catalog_path: str,
    plugin_id: str,
    plugin_type: str,
    version_code: int,
    version_name: str,
    min_host_api: int,
    mpk_name: str,
    mpk_size: int,
    mpk_sha: str,
    meta: dict,
):
    if not catalog_path:
        return
    cat_path = Path(catalog_path)
    if cat_path.is_file() and cat_path.read_text(encoding="utf-8").strip():
        catalog = json.loads(cat_path.read_text(encoding="utf-8"))
    else:
        catalog = {"schema": 2, "plugins": {}}
    if catalog.get("schema") != 2:
        catalog = {"schema": 2, "plugins": {}}
    plugins = catalog.setdefault("plugins", {})
    existing = dict(plugins.get(plugin_id) or {})
    existing.update(
        {
            "type": plugin_type,
            "versionCode": version_code,
            "versionName": version_name,
            "minHostApi": min_host_api,
            "fileName": mpk_name,
            "bytes": mpk_size,
            "sha256": mpk_sha,
        }
    )
    for field in ("name", "author", "summary", "description", "highlights", "changelog"):
        val = str(meta.get(field) or "").strip()
        if val:
            existing[field] = val
    plugins[plugin_id] = existing
    cat_path.parent.mkdir(parents=True, exist_ok=True)
    cat_path.write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def write_mpk(
    out_dir: Path,
    plugin_id: str,
    plugin_type: str,
    version_code: int,
    version_name: str,
    min_host_api: int,
    dex_file: Path | None,
    extra_entries: dict[str, Path],
    meta: dict,
    entry_class: str,
    entry_asset: str,
) -> tuple[Path, str, int, str]:
    files_hashes = {rel: sha256_file(p) for rel, p in sorted(extra_entries.items())}
    manifest = {
        "schema": 1,
        "id": plugin_id,
        "type": plugin_type,
        "versionCode": version_code,
        "versionName": version_name,
        "minHostApi": min_host_api,
        "files": files_hashes,
    }
    name = str(meta.get("name") or "").strip()
    if name:
        manifest["name"] = name
    if dex_file is not None:
        manifest["dex"] = "classes.dex"
        manifest["dexSha256"] = sha256_file(dex_file)
    resolved_entry_class = entry_class or str(meta.get("entryClass") or "").strip()
    resolved_entry_asset = entry_asset or str(meta.get("entryAsset") or "").strip()
    if resolved_entry_class:
        manifest["entryClass"] = resolved_entry_class
    if resolved_entry_asset:
        manifest["entryAsset"] = resolved_entry_asset
    if plugin_type in ("app", "webapp"):
        for field in ("showOnHome", "showInTools"):
            if field in meta:
                if not isinstance(meta[field], bool):
                    raise ValueError(f"{plugin_id}: {field} must be a boolean")
                manifest[field] = meta[field]
    if isinstance(meta.get("commands"), list) and meta["commands"]:
        manifest["commands"] = meta["commands"]

    manifest_bytes = (json.dumps(manifest, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
    out_dir.mkdir(parents=True, exist_ok=True)
    mpk_name = f"{plugin_id}-{version_code}.mpk"
    mpk_path = out_dir / mpk_name
    with zipfile.ZipFile(mpk_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("manifest.json", manifest_bytes)
        if dex_file is not None:
            zf.write(dex_file, "classes.dex")
        for rel, p in sorted(extra_entries.items()):
            zf.write(p, rel)

    mpk_sha = sha256_file(mpk_path)
    mpk_size = mpk_path.stat().st_size
    print(f"Packaged {mpk_path} ({mpk_size} bytes, sha256={mpk_sha})")
    return mpk_path, mpk_name, mpk_size, mpk_sha


def package_from_module(args, meta: dict):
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

        extra_entries: dict[str, Path] = {}
        assets_dir = module_dir / "src/main/assets"
        if assets_dir.is_dir():
            for p in sorted(assets_dir.rglob("*")):
                if p.is_file():
                    rel = "assets/" + p.relative_to(assets_dir).as_posix()
                    extra_entries[rel] = p

        jni_dir = module_dir / "src/main/jniLibs"
        if jni_dir.is_dir():
            for p in sorted(jni_dir.rglob("*")):
                if p.is_file():
                    rel = "lib/" + p.relative_to(jni_dir).as_posix()
                    extra_entries[rel] = p

        plugin_type = args.type or str(meta.get("type") or "keyboard")
        _, mpk_name, mpk_size, mpk_sha = write_mpk(
            Path(args.output_dir),
            args.plugin_id,
            plugin_type,
            args.version_code,
            args.version_name,
            args.min_host_api,
            dex_file,
            extra_entries,
            meta,
            args.entry_class,
            args.entry_asset,
        )
        update_catalog(
            args.catalog,
            args.plugin_id,
            plugin_type,
            args.version_code,
            args.version_name,
            args.min_host_api,
            mpk_name,
            mpk_size,
            mpk_sha,
            meta,
        )


def package_from_apk(args, meta: dict):
    apk_path = Path(args.apk).resolve()
    if not apk_path.is_file():
        raise SystemExit(f"APK not found: {apk_path}")

    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        dex_file = None
        extra_entries: dict[str, Path] = {}
        with zipfile.ZipFile(apk_path, "r") as zf:
            resource_entries = []
            for info in zf.infolist():
                name = info.filename
                if info.is_dir() or ".." in Path(name).parts or name.startswith("/"):
                    continue
                if name == "classes.dex":
                    dex_file = tmp_dir / "classes.dex"
                    dex_file.write_bytes(zf.read(info))
                elif (
                    name.startswith("lib/")
                    or not args.isolated_sdk and name.startswith("assets/")
                    or args.isolated_sdk and re.fullmatch(r"classes(?:[2-9]|[1-9][0-9]+)\.dex", name)
                ):
                    dest = tmp_dir / name
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    dest.write_bytes(zf.read(info))
                    extra_entries[name] = dest
                if args.isolated_sdk and (
                    name in {"AndroidManifest.xml", "resources.arsc"}
                    or name.startswith(("assets/", "res/"))
                ):
                    resource_entries.append(info)
            if args.isolated_sdk:
                resource_archive = tmp_dir / "feature-resources.apk"
                with zipfile.ZipFile(resource_archive, "w") as resources:
                    for info in resource_entries:
                        resources.writestr(info.filename, zf.read(info), compress_type=info.compress_type)
                extra_entries["feature-resources.apk"] = resource_archive

        if args.offline_assets:
            assets = Path(args.offline_assets)
            for path in sorted(assets.rglob("*")):
                if path.is_file():
                    name = "assets/" + path.relative_to(assets).as_posix()
                    if name in extra_entries:
                        raise SystemExit(f"Duplicate feature asset: {name}")
                    extra_entries[name] = path

        if dex_file is None:
            raise SystemExit(f"APK {apk_path} does not contain classes.dex")

        plugin_type = args.type or str(meta.get("type") or "app")
        _, mpk_name, mpk_size, mpk_sha = write_mpk(
            Path(args.output_dir),
            args.plugin_id,
            plugin_type,
            args.version_code,
            args.version_name,
            args.min_host_api,
            dex_file,
            extra_entries,
            meta,
            args.entry_class,
            args.entry_asset,
        )
        update_catalog(
            args.catalog,
            args.plugin_id,
            plugin_type,
            args.version_code,
            args.version_name,
            args.min_host_api,
            mpk_name,
            mpk_size,
            mpk_sha,
            meta,
        )


def package_from_webapp(args, meta: dict):
    web_dir = Path(args.webapp_dir).resolve()
    if not web_dir.is_dir():
        raise SystemExit(f"Webapp directory not found: {web_dir}")

    extra_entries: dict[str, Path] = {}
    ignored = {"store-meta.json", "manifest.json", ".DS_Store"}
    for p in sorted(web_dir.rglob("*")):
        if not p.is_file():
            continue
        rel_posix = p.relative_to(web_dir).as_posix()
        if rel_posix in ignored or rel_posix.startswith(".git/"):
            continue
        asset_rel = rel_posix if rel_posix.startswith("assets/") else "assets/" + rel_posix
        extra_entries[asset_rel] = p

    entry_asset = args.entry_asset or str(meta.get("entryAsset") or "index.html")
    plugin_type = args.type or str(meta.get("type") or "webapp")
    _, mpk_name, mpk_size, mpk_sha = write_mpk(
        Path(args.output_dir),
        args.plugin_id,
        plugin_type,
        args.version_code,
        args.version_name,
        args.min_host_api,
        None,
        extra_entries,
        meta,
        "",
        entry_asset,
    )
    update_catalog(
        args.catalog,
        args.plugin_id,
        plugin_type,
        args.version_code,
        args.version_name,
        args.min_host_api,
        mpk_name,
        mpk_size,
        mpk_sha,
        meta,
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--plugin-id", required=True)
    parser.add_argument("--module-dir", default="")
    parser.add_argument("--apk", default="")
    parser.add_argument("--isolated-sdk", action="store_true")
    parser.add_argument("--offline-assets", default="")
    parser.add_argument("--webapp-dir", default="")
    parser.add_argument("--type", default="")
    parser.add_argument("--entry-class", default="")
    parser.add_argument("--entry-asset", default="")
    parser.add_argument("--meta-json", default="")
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--min-host-api", type=int, default=1)
    parser.add_argument("--output-dir", required=True)
    parser.add_argument("--catalog", default="")
    args = parser.parse_args()

    meta = load_meta(args.meta_json)
    if args.apk:
        package_from_apk(args, meta)
    elif args.webapp_dir:
        package_from_webapp(args, meta)
    elif args.module_dir:
        package_from_module(args, meta)
    else:
        raise SystemExit("One of --module-dir, --apk, or --webapp-dir is required")


if __name__ == "__main__":
    main()
