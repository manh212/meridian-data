import argparse
import subprocess


FEATURES = (
    "local_llm", "live_qr_barcode", "offline_ocr", "offline_translation", "guided_photo",
    "object_finder", "currency_reader", "live_color", "live_light", "offline_dictation",
    "live_document_label", "live_lottery", "live_people", "live_doors", "a11y_zalo",
    "a11y_messenger", "a11y_facebook", "a11y_tiktok", "a11y_shopee", "a11y_grab",
    "a11y_be", "a11y_xiaomi_recents", "a11y_samsung_contacts", "a11y_youtube",
    "a11y_play_store", "a11y_chatgpt", "a11y_baomoi", "a11y_google_messages",
    "meridian_assistant",
)

SHARED_CONSUMERS = {
    "feature-modules/speech-common/": {"offline_dictation", "meridian_assistant"},
    "feature-modules/mlkit-common/": {"guided_photo", "offline_translation"},
    "feature-modules/offline_ocr/src/main/": {"live_document_label", "live_qr_barcode"},
    "feature-modules/test-contracts/": {"live_color", "live_light", "live_document_label"},
}

SHARED_BUILD_FILES = {
    "scripts/package_mpk.py",
    "scripts/stage_feature_assets.py",
    "scripts/select_feature_targets.py",
    ".github/workflows/build-features.yml",
}


def select_targets(changed, build_diff=""):
    changed = set(changed)
    if not changed or changed.intersection(SHARED_BUILD_FILES):
        return list(FEATURES)
    if any(path.startswith("feature-modules/") and path.count("/") == 1
           and path != "feature-modules/build.gradle" for path in changed):
        return list(FEATURES)
    selected = set()
    if "feature-modules/build.gradle" in changed:
        changed_lines = "\n".join(line for line in build_diff.splitlines()
                                  if line.startswith(("+", "-")) and not line.startswith(("+++", "---")))
        named = {feature for feature in FEATURES if feature in changed_lines}
        if not named:
            return list(FEATURES)
        selected.update(named)
    for feature in FEATURES:
        if any(path.startswith(f"feature-modules/{feature}/") for path in changed):
            selected.add(feature)
    for prefix, consumers in SHARED_CONSUMERS.items():
        if any(path.startswith(prefix) for path in changed):
            selected.update(consumers)
    if "models/vn_currency_yolo11n.tflite" in changed:
        selected.add("currency_reader")
    return [feature for feature in FEATURES if feature in selected]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--event", required=True)
    parser.add_argument("--base", default="")
    args = parser.parse_args()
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
    print("targets=" + " ".join(select_targets(changed, build_diff)))


if __name__ == "__main__":
    main()
