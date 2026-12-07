import unittest

from select_feature_targets import FEATURES, select_targets


class FeatureTargetsTest(unittest.TestCase):
    def test_shared_recognition_source_builds_both_consumers(self):
        changed = ["feature-modules/speech-common/src/main/java/ZipformerPluginEngine.kt"]
        self.assertEqual(["offline_dictation", "meridian_assistant"], select_targets(changed))

    def test_shared_recognition_tests_run_in_both_consumers(self):
        changed = ["feature-modules/speech-common/src/test/java/ZipformerSessionsTest.kt"]
        self.assertEqual(["offline_dictation", "meridian_assistant"], select_targets(changed))

    def test_assistant_only_changes_do_not_rebuild_other_features(self):
        changed = ["feature-modules/meridian_assistant/src/main/java/AssistantQueries.kt"]
        self.assertEqual(["meridian_assistant"], select_targets(changed))

    def test_shared_vision_and_ocr_consumers_are_preserved(self):
        self.assertEqual(["offline_translation", "guided_photo"],
                         select_targets(["feature-modules/mlkit-common/src/main/java/Shared.kt"]))
        self.assertEqual(["live_qr_barcode", "offline_ocr", "live_document_label"],
                         select_targets(["feature-modules/offline_ocr/src/main/java/Engine.kt"]))

    def test_shared_contract_tests_run_in_their_consumers(self):
        self.assertEqual(["live_color", "live_light", "live_document_label"],
                         select_targets(["feature-modules/test-contracts/src/test/java/ContractTest.kt"]))

    def test_currency_model_rebuilds_its_feature(self):
        self.assertEqual(["currency_reader"], select_targets(["models/vn_currency_yolo11n.tflite"]))

    def test_common_build_changes_broaden_selection(self):
        for path in ("scripts/package_mpk.py", "feature-modules/settings.gradle"):
            self.assertEqual(list(FEATURES), select_targets([path]), path)

    def test_named_gradle_dependencies_select_the_affected_modules(self):
        diff = "+    if (feature in ['offline_dictation', 'meridian_assistant']) {"
        self.assertEqual(["offline_dictation", "meridian_assistant"],
                         select_targets(["feature-modules/build.gradle"], diff))
        self.assertEqual(list(FEATURES),
                         select_targets(["feature-modules/build.gradle"], "+    compileSdk = 37"))

    def test_documentation_and_selector_test_only_changes_do_not_publish_packages(self):
        for path in ("README.md", "feature-modules/README.md", "feature-modules/meridian_assistant/README.md", "scripts/select_feature_targets.py", ".github/workflows/build-features.yml"):
            self.assertEqual([], select_targets([path]), path)
        self.assertEqual([], select_targets(["scripts/tests/test_select_feature_targets.py"]))

    def test_empty_changes_do_not_publish_everything(self):
        self.assertEqual([], select_targets([]))


if __name__ == "__main__":
    unittest.main()
