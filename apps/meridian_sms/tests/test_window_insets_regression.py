from pathlib import Path
import unittest


SOURCE = (
    Path(__file__).resolve().parents[1]
    / "src/main/java/com/ngocnhi/tinnhan/SmsAppearance.java"
)


class SmsWindowInsetsRegressionTest(unittest.TestCase):
    def test_window_insets_controller_is_not_read_before_decor_attaches(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void applyWindow(Activity host) {", 1)[1].split(
            "GradientDrawable shape(", 1
        )[0]
        self.assertNotIn("w.getInsetsController()", method)
        self.assertIn("View decor = w.getDecorView();", method)
        self.assertIn("decor.post(new Runnable()", method)
        self.assertIn("decor.getWindowInsetsController()", method)
        self.assertIn("if (ctrl == null) return;", method)


if __name__ == "__main__":
    unittest.main()
