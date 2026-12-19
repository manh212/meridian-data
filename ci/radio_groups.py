import json
from pathlib import Path
import re
import sys

rows = []
for source in sorted(Path("app/src/test/resources").glob("catalog-*.m3u")):
    lines = source.read_text(encoding="utf-8-sig").splitlines()
    for line in lines:
        if not line.startswith("#EXTINF:"):
            continue
        group = re.search(r'group-title="([^"]+)"', line)
        if group and "," in line:
            rows.append({"name": line.split(",", 1)[1].strip(), "group": group[1],
                         "radio": 'radio="true"' in line.lower()})
if not rows:
    raise SystemExit("No channel groups in test playlists")
print(f"Checking {len(rows)} fixture entries")
Path(sys.argv[1]).write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
