import json
import os
import subprocess

TARGETS = [
    "scripts",
    "apps/meridian_launcher",
    "apps/meridian_file_manager",
    "keyboard-modules/braille",
    "keyboard-modules/vietnamese",
    "apps/meridian_docbao",
    "apps/meridian_recorder",
    "apps/meridian_phone",
    "apps/meridian_sms",
    "apps/meridian_music",
    "apps/meridian_radio",
    "apps/meridian_instrumental",
    "apps/casio_calculator",
    "feature-modules/meridian_assistant",
    "feature-modules/offline_dictation",
    "feature-modules/live_color",
    "feature-modules/live_light",
    "feature-modules/live_document_label",
    "keyboards-host",
]


def select():
    before = os.environ.get("BEFORE")
    if not before or not before.strip("0"):
        return TARGETS
    changes = subprocess.run(["git", "diff", "--name-only", before, "HEAD"],
                             capture_output=True, text=True)
    if changes.returncode:
        return TARGETS
    wanted = set()
    for path in changes.stdout.splitlines():
        if path.startswith("ci/") or path == ".github/workflows/test-suite.yml":
            if path.startswith("ci/launcher/"):
                wanted.add("apps/meridian_launcher")
            elif path == "ci/radio_groups.py":
                wanted.add("apps/meridian_radio")
            elif path in ("ci/keyboards.sh", "ci/tokenizer_fixture.py"):
                wanted.add("keyboards-host")
            else:
                return TARGETS
        elif "/src/test/" in path:
            target = path.split("/src/test/")[0]
            if target.startswith("keyboard-modules/"):
                wanted.add("keyboards-host")
            if target == "apps/meridian_radio/app":
                wanted.add("apps/meridian_radio")
            elif target == "apps/meridian_lyrics":
                wanted.add("scripts")
            elif target in TARGETS:
                wanted.add(target)
            else:
                return TARGETS
    return [t for t in TARGETS if t in wanted] or TARGETS


print("targets=" + json.dumps(select()))
