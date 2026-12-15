import json
from pathlib import Path
import sys


def clear_unlisted_authors(catalog_path: Path):
    catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
    apps = Path(__file__).resolve().parent.parent / "apps"
    changed = False
    for path in apps.glob("*/store-meta.json"):
        meta = json.loads(path.read_text(encoding="utf-8"))
        if "author" not in meta or meta["author"] is not None:
            continue
        if meta["id"] != path.parent.name:
            raise ValueError(f"Unexpected app ID in {path}")
        entry = catalog["plugins"].get(meta["id"])
        if entry is not None and "author" in entry:
            del entry["author"]
            changed = True
    if changed:
        catalog_path.write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    clear_unlisted_authors(Path(sys.argv[1]))
