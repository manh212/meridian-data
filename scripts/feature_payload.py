import argparse
import hashlib
import io
import json
from pathlib import Path
import zipfile


def content_digest(content, name):
    if name.endswith((".apk", ".jar", ".zip")) and zipfile.is_zipfile(io.BytesIO(content)):
        with zipfile.ZipFile(io.BytesIO(content)) as archive:
            values = [(item, content_digest(archive.read(item), item))
                      for item in sorted(archive.namelist()) if not item.endswith("/")
                      and not (item.startswith("META-INF/") and
                               (item.endswith((".RSA", ".DSA", ".EC", ".SF")) or
                                name.endswith(".apk") and item == "META-INF/MANIFEST.MF"))]
        return hashlib.sha256(json.dumps(values, separators=(",", ":")).encode()).hexdigest()
    return hashlib.sha256(content).hexdigest()


def payload_digest(path):
    with zipfile.ZipFile(path) as archive:
        manifest = json.loads(archive.read("manifest.json"))
        for key in ("versionCode", "versionName", "files", "dexSha256"):
            manifest.pop(key, None)
        files = [(name, content_digest(archive.read(name), name))
                 for name in sorted(archive.namelist())
                 if name != "manifest.json" and not name.endswith("/")]
    return hashlib.sha256(json.dumps([manifest, files], sort_keys=True,
                                     ensure_ascii=False, separators=(",", ":")).encode()).hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--candidate", required=True, type=Path)
    parser.add_argument("--previous", type=Path)
    parser.add_argument("--previous-catalog", required=True, type=Path)
    parser.add_argument("--catalog", required=True, type=Path)
    parser.add_argument("--id", required=True)
    parser.add_argument("--fingerprint", required=True)
    parser.add_argument("--commit", required=True)
    args = parser.parse_args()
    catalog = json.loads(args.catalog.read_text())
    previous = json.loads(args.previous_catalog.read_text())["plugins"].get(args.id)
    digest = payload_digest(args.candidate)
    unchanged = previous is not None and args.previous is not None and payload_digest(args.previous) == digest
    if unchanged:
        catalog["plugins"][args.id] = previous
    catalog["plugins"][args.id].update(sourceFingerprint=args.fingerprint,
                                      sourceCommit=args.commit, payloadFingerprint=digest)
    args.catalog.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n")
    print("unchanged" if unchanged else "publish")


if __name__ == "__main__":
    main()
