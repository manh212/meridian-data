from pathlib import Path
import subprocess
import tempfile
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


class CommunicationRegressionTest(unittest.TestCase):
    def test_sms_notifications_do_not_require_a_host_application_icon(self):
        source = SOURCE.with_name("TnNotify.java").read_text(encoding="utf-8")
        builder = source.split("Notification.Builder builder(", 1)[1].split("\n    }", 1)[0]
        self.assertIn(".setSmallIcon(android.R.drawable.stat_notify_chat)", builder)
        self.assertNotIn("getApplicationInfo().icon", source)
        for method in ("newMessage", "info"):
            body = source.split("static void " + method + "(", 1)[1].split("\n    }", 1)[0]
            self.assertIn("builder(c,", body)

    def test_contact_and_typed_recipients(self):
        test = Path(__file__).resolve().parents[1] / "src/test/java/com/ngocnhi/tinnhan/SmsRecipientsTest.java"
        with tempfile.TemporaryDirectory() as out:
            subprocess.run(["javac", "--release", "17", "-d", out,
                            SOURCE.with_name("SmsRecipients.java"), test], check=True)
            subprocess.run(["java", "-cp", out, "com.ngocnhi.tinnhan.SmsRecipientsTest"], check=True)

    def test_pausing_or_switching_threads_never_flushes_the_undo_timer(self):
        source = SOURCE.with_name("ThreadActivity.java").read_text(encoding="utf-8")
        for method in ("public void onPause()", "public void onNewIntent(Intent i)"):
            body = source.split(method, 1)[1].split("\n    }", 1)[0]
            self.assertNotIn("flushPending(", body)
            self.assertNotIn("submit.run()", body)
        self.assertIn("pending.timer.removeCallbacks(pending)", source)
        self.assertIn("pending.timer.postDelayed(pending, 1000)", source)
        self.assertIn("deferSend(body, () -> submitMany", source)
        self.assertIn("deferSend(body, () -> sendNow", source)

    def test_phone_ignores_refresh_after_shutdown(self):
        phone = Path(__file__).resolve().parents[2] / "meridian_phone/src/main/java/com/khiemthi/dienthoai/MainActivity.java"
        source = phone.read_text(encoding="utf-8")
        refresh = source.split("private void refreshAll()", 1)[1].split("\n    }", 1)[0]
        self.assertLess(refresh.index("background.isShutdown()"), refresh.index("background.execute("))
        destroy = source.split("protected void onDestroy()", 1)[1].split("\n    }", 1)[0]
        self.assertIn("main.removeCallbacksAndMessages(null)", destroy)


if __name__ == "__main__":
    unittest.main()
