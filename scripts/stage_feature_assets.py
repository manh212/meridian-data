import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess


def stage(feature, destination):
    root = Path(__file__).resolve().parent.parent
    metadata = root / "feature-modules" / "offline-assets.json"
    config = json.loads(metadata.read_text(encoding="utf-8"))
    paths = config["features"].get(feature, [])
    for relative in paths:
        asset = config["files"][relative]
        target = destination / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        source = asset["source"]
        if source.startswith("https://"):
            subprocess.run(
                ["curl", "--fail", "--silent", "--show-error", "--location", "--retry", "3",
                 "--max-time", "180", "--output", str(target), source],
                check=True,
            )
        else:
            shutil.copyfile(root / source, target)
        with target.open("rb") as data:
            digest = hashlib.file_digest(data, "sha256").hexdigest()
        if target.stat().st_size != asset["bytes"] or digest != asset["sha256"]:
            raise SystemExit(f"Feature asset does not match its published checksum: {relative}")
    if paths:
        shutil.copyfile(root / "feature-modules" / "MODEL-NOTICES.md", destination / "MODEL-NOTICES.md")
        shutil.copyfile(root / "feature-modules" / "APACHE-2.0.txt", destination / "APACHE-2.0.txt")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("feature")
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    stage(args.feature, args.destination)
