import json
from pathlib import Path
import sys


def update(path):
    metadata = Path(__file__).resolve().parent.parent / "feature-modules" / "store-descriptions.json"
    descriptions = json.loads(metadata.read_text(encoding="utf-8"))
    catalog = json.loads(path.read_text(encoding="utf-8"))
    for plugin_id, fields in descriptions.items():
        entry = catalog["plugins"].get(plugin_id)
        if entry is not None:
            entry.update(fields)
    path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    update(Path(sys.argv[1]))
