import io
import json
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile, ZipInfo

from feature_payload import content_digest, payload_digest


class FeaturePayloadTest(unittest.TestCase):
    def package(self, path, version, payload=b"code", minimum_api=14, timestamp=(2020, 1, 1, 0, 0, 0)):
        nested = io.BytesIO()
        with ZipFile(nested, "w") as archive:
            archive.writestr(ZipInfo("resources.arsc", timestamp), b"resources")
        with ZipFile(path, "w") as archive:
            archive.writestr("manifest.json", json.dumps(dict(
                id="meridian_assistant", versionCode=version, versionName=str(version),
                minHostApi=minimum_api, files={"assets/feature-resources.apk": str(version)})))
            archive.writestr(ZipInfo("classes.dex", timestamp), payload)
            archive.writestr("assets/feature-resources.apk", nested.getvalue())

    def test_versions_and_container_timestamps_do_not_create_updates(self):
        with tempfile.TemporaryDirectory() as directory:
            first, second = Path(directory)/"first.mpk", Path(directory)/"second.mpk"
            self.package(first, 1)
            self.package(second, 2, timestamp=(2026, 12, 7, 0, 0, 0))
            self.assertEqual(payload_digest(first), payload_digest(second))

    def test_nested_service_registration_is_part_of_the_payload(self):
        packages = []
        for provider in (b"one.Provider", b"two.Provider"):
            content = io.BytesIO()
            with ZipFile(content, "w") as archive:
                archive.writestr("META-INF/services/example.Service", provider)
            packages.append(content.getvalue())
        self.assertNotEqual(content_digest(packages[0], "feature.apk"),
                            content_digest(packages[1], "feature.apk"))

    def test_code_and_required_host_changes_create_updates(self):
        with tempfile.TemporaryDirectory() as directory:
            first, second = Path(directory)/"first.mpk", Path(directory)/"second.mpk"
            self.package(first, 1)
            for changes in (dict(payload=b"changed"), dict(minimum_api=15)):
                self.package(second, 2, **changes)
                self.assertNotEqual(payload_digest(first), payload_digest(second))
