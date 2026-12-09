import argparse
import subprocess
import hashlib
import json
from pathlib import Path


FEATURES = (
    "local_llm", "live_qr_barcode", "offline_ocr", "offline_translation", "guided_photo",
    "object_finder", "currency_reader", "live_color", "live_light", "offline_dictation",
    "live_document_label", "live_lottery", "live_people", "live_doors", "a11y_zalo",
    "a11y_messenger", "a11y_facebook", "a11y_tiktok", "a11y_shopee", "a11y_grab",
    "a11y_be", "a11y_xiaomi_recents", "a11y_samsung_contacts", "a11y_youtube",
    "a11y_play_store", "a11y_chatgpt", "a11y_baomoi", "a11y_google_messages", "a11y_manus",
    "meridian_assistant",
)

PUBLISHED_SOURCE_BASELINE = "fec30d2f63562f8c8bc66eb44b4c6038af29f2ff"

SHARED_CONSUMERS = {
    "feature-modules/speech-common/": {"offline_dictation", "meridian_assistant"},
    "feature-modules/mlkit-common/": {"guided_photo", "offline_translation"},
    "feature-modules/offline_ocr/src/main/": {"live_document_label", "live_qr_barcode"},
    "feature-modules/test-contracts/": {"live_color", "live_light", "live_document_label"},
}

SHARED_BUILD_FILES = {
    "scripts/package_mpk.py",
    "scripts/stage_feature_assets.py",
}


def build_input(path):
    return "/src/" in path or not path.endswith((".md", ".txt"))


def select_targets(changed, build_diff="", asset_features=None):
    changed = set(changed)
    if changed.intersection(SHARED_BUILD_FILES):
        return list(FEATURES)
    if any(path.startswith("feature-modules/") and path.count("/") == 1
           and path in {"feature-modules/settings.gradle", "feature-modules/gradle.properties"} for path in changed):
        return list(FEATURES)
    selected = set()
    if "feature-modules/offline-assets.json" in changed:
        if asset_features is None:
            return list(FEATURES)
        selected.update(asset_features)
    if "feature-modules/build.gradle" in changed:
        changed_lines = "\n".join(line for line in build_diff.splitlines()
                                  if line.startswith(("+", "-")) and not line.startswith(("+++", "---")))
        named = {feature for feature in FEATURES if feature in changed_lines}
        if not named:
            return list(FEATURES)
        selected.update(named)
    for feature in FEATURES:
        if any(path.startswith(f"feature-modules/{feature}/") and build_input(path) for path in changed):
            selected.add(feature)
    for prefix, consumers in SHARED_CONSUMERS.items():
        if any(path.startswith(prefix) and build_input(path) for path in changed):
            selected.update(consumers)
    if "models/vn_currency_yolo11n.tflite" in changed:
        selected.add("currency_reader")
    return [feature for feature in FEATURES if feature in selected]


def asset_targets(previous, current):
    def inputs(config, feature):
        names = config.get("features", {}).get(feature, [])
        return {name: config.get("files", {}).get(name) for name in names}
    return [feature for feature in FEATURES if inputs(previous, feature) != inputs(current, feature)]


def source_fingerprint(feature, revision=None):
    paths = [f"feature-modules/{feature}/src/main", f"feature-modules/{feature}/store-meta.json",
             "feature-modules/build.gradle", "feature-modules/settings.gradle",
             "feature-modules/gradle.properties", "scripts/package_mpk.py", "scripts/stage_feature_assets.py"]
    if feature == "currency_reader":
        paths.append("models/vn_currency_yolo11n.tflite")
    paths += [prefix.rstrip("/") for prefix, consumers in SHARED_CONSUMERS.items() if feature in consumers
              and "test" not in prefix]
    command = ["git", "ls-tree", "-r", revision] if revision else ["git", "ls-files", "-s"]
    listing = subprocess.check_output([*command, "--", *paths], text=True)
    entries = []
    for line in listing.splitlines():
        fields, path = line.split("\t", 1)
        if "/src/test/" in path or not build_input(path):
            continue
        values = fields.split()
        entries.append((path, values[0], values[2] if revision else values[1]))
    listing = json.dumps(sorted(entries), separators=(",", ":"))
    if revision:
        config = json.loads(subprocess.check_output(
            ["git", "show", f"{revision}:feature-modules/offline-assets.json"], text=True))
    else:
        config = json.loads(Path("feature-modules/offline-assets.json").read_text())
    names = config.get("features", {}).get(feature, [])
    listing += json.dumps({name: config["files"][name] for name in sorted(names)}, sort_keys=True)
    return hashlib.sha256(listing.encode()).hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--event", required=True)
    parser.add_argument("--base", default="")
    parser.add_argument("--features", default="")
    parser.add_argument("--catalog", type=Path)
    parser.add_argument("--fingerprint", choices=FEATURES)
    args = parser.parse_args()
    if args.fingerprint:
        print(source_fingerprint(args.fingerprint))
        return
    if args.event == "workflow_dispatch":
        selected = args.features.replace(",", " ").split()
        if selected == ["all"]:
            selected = list(FEATURES)
        if not selected or any(item not in FEATURES for item in selected):
            parser.error("Specify feature IDs or explicitly choose all")
        print("targets=" + " ".join(feature for feature in FEATURES if feature in selected))
        return
    changed = []
    build_diff = ""
    if args.event == "push" and args.base and subprocess.run(
        ["git", "cat-file", "-e", f"{args.base}^{{commit}}"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    ).returncode == 0:
        changed = subprocess.check_output(
            ["git", "diff", "--name-only", args.base, "HEAD"], text=True,
        ).splitlines()
        if "feature-modules/build.gradle" in changed:
            build_diff = subprocess.check_output(
                ["git", "diff", args.base, "HEAD", "--", "feature-modules/build.gradle"], text=True,
            )
    if args.event == "push" and (not args.base or subprocess.run(
        ["git", "cat-file", "-e", f"{args.base}^{{commit}}"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    ).returncode != 0):
        parser.error("Push comparison base is missing")
    asset_features = None
    if "feature-modules/offline-assets.json" in changed:
        previous_assets = json.loads(subprocess.check_output(
            ["git", "show", f"{args.base}:feature-modules/offline-assets.json"], text=True))
        current_assets = json.loads(Path("feature-modules/offline-assets.json").read_text())
        asset_features = asset_targets(previous_assets, current_assets)
    selected = set(select_targets(changed, build_diff, asset_features))
    if args.catalog and args.catalog.exists():
        published = json.loads(args.catalog.read_text()).get("plugins", {})
        for feature in FEATURES:
            baseline = published.get(feature, {}).get("sourceFingerprint")
            baseline = baseline or source_fingerprint(feature, PUBLISHED_SOURCE_BASELINE)
            if baseline != source_fingerprint(feature):
                selected.add(feature)
    print("targets=" + " ".join(feature for feature in FEATURES if feature in selected))


if __name__ == "__main__":
    main()
