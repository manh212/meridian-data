import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import tempfile
import time
from zipfile import ZipFile


HOST_REPOSITORY = "manh212/pkg-7f3c9a2e"


class HostPublicationMismatch(RuntimeError):
    pass


def published_host(directory):
    subprocess.run(
        ["gh", "release", "download", "dev", "--repo", HOST_REPOSITORY,
         "--pattern", "meridian.apk", "--dir", str(directory), "--clobber"],
        check=True,
    )
    subprocess.run(
        ["gh", "release", "download", "host-sdk-v1", "--repo", "manh212/meridian-data",
         "--pattern", "meridian-plugin-compatibility.zip", "--dir", str(directory), "--clobber"],
        check=True,
    )
    contract_dir = directory / "contract"
    contract_dir.mkdir(exist_ok=True)
    with ZipFile(directory / "meridian-plugin-compatibility.zip") as archive:
        archive.extractall(contract_dir)
    contract = json.loads((contract_dir / "contract.json").read_text())
    apk = directory / "meridian.apk"
    with apk.open("rb") as data:
        actual = hashlib.file_digest(data, "sha256").hexdigest()
    if actual != contract["apk_sha256"]:
        raise HostPublicationMismatch("Published host SDK does not match the current dev APK")
    required = ("check_store_compatibility.py", "check_plugin_host_abi.py",
                "dex_references.py", "meridian-host-stubs.jar")
    if any(not (contract_dir / name).is_file() for name in required):
        raise ValueError("Published host compatibility bundle is incomplete")
    return apk, contract_dir, int(contract["host_api"])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("packages", type=Path, nargs="+")
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    args.report.parent.mkdir(parents=True, exist_ok=True)
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "")
    jars = list((sdk / "platforms").glob("android-*/android.jar"))
    if not jars:
        raise SystemExit("Android SDK platform android.jar is unavailable")
    android_jar = max(jars, key=lambda path: int(re.match(r"android-(\d+)", path.parent.name).group(1)))
    packages = [path.resolve() for path in args.packages]
    if any(not path.is_file() for path in packages):
        raise SystemExit("One or more built .mpk packages are missing")
    with tempfile.TemporaryDirectory(prefix="meridian-host-verify-") as temp:
        for attempt in range(60):
            try:
                apk, contract_dir, host_api = published_host(Path(temp))
                break
            except (HostPublicationMismatch, subprocess.CalledProcessError):
                if attempt == 59:
                    raise
                print("Waiting for a complete published host SDK and matching dev APK", flush=True)
                time.sleep(20)
        command = [
            sys.executable, str(contract_dir / "check_store_compatibility.py"),
            "--apk", str(apk),
            "--stubs", str(contract_dir / "meridian-host-stubs.jar"),
            "--android-jar", str(android_jar),
            "--host-api", str(host_api),
            "--packages", *(str(path) for path in packages),
            "--report", str(args.report.resolve()),
        ]
        subprocess.run(command, check=True)


if __name__ == "__main__":
    main()
