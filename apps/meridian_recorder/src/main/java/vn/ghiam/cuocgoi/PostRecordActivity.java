package vn.ghiam.cuocgoi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.util.List;

/** Standalone translucent dialog shown outside MainActivity immediately after recording finishes. */
public final class PostRecordActivity extends Activity {
    /** Bấm "Dừng hoàn toàn" trên thông báo: màn hình trong suốt này mở trên màn hình đang dùng, gửi lệnh dừng rồi chờ hộp thoại. */
    static final String STOP_AND_REVIEW = "stop_and_review";
    static volatile boolean awaiting;
    private android.content.BroadcastReceiver review;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private AlertDialog current;
    private boolean finishing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showForIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showForIntent(intent);
    }

    private void waitForReview() {
        if (!RecordService.recording && !RecordService.starting) { closeTask(); return; }
        awaiting = true;
        review = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, Intent i) {
                if (i.hasExtra("review_ids")) { awaiting = false; showForIntent(i); }
                else if (i.hasExtra("review_empty")) {
                    awaiting = false;
                    android.widget.Toast.makeText(PostRecordActivity.this, i.getStringExtra("review_empty"), android.widget.Toast.LENGTH_LONG).show();
                    closeTask();
                }
            }
        };
        android.content.IntentFilter filter = new android.content.IntentFilter(RecordService.STATUS);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(review, filter, RECEIVER_NOT_EXPORTED); else registerReceiver(review, filter);
        try { startService(new Intent(this, RecordService.class).setAction(RecordService.STOP)); }
        catch (Exception e) { awaiting = false; closeTask(); return; }
        // Video cần vài giây để lưu; quá 30 giây chưa xong thì đóng, hộp thoại sẽ hiện theo cách thường.
        handler.postDelayed(() -> { if (awaiting && current == null) { awaiting = false; closeTask(); } }, 30000);
    }

    private void showForIntent(Intent intent) {
        if (intent != null && STOP_AND_REVIEW.equals(intent.getAction()) && !intent.hasExtra("review_ids")) { waitForReview(); return; }
        if (current != null && current.isShowing()) {
            try {
                current.dismiss();
            } catch (Exception ignored) {
            }
            current = null;
        }
        SharedPreferences prefs = getSharedPreferences("recorder", 0);
        String json = intent != null && intent.hasExtra("review_ids")
                ? intent.getStringExtra("review_ids")
                : prefs.getString("pending_review", "");
        String kind = intent != null && intent.hasExtra("review_kind")
                ? intent.getStringExtra("review_kind")
                : prefs.getString("review_kind", "audio");
        List<String> ids = PostRecordDialog.parseValidIds(this, json);
        if (ids.isEmpty()) {
            DebugJournal.event("review.activity", "shown=false; valid_files=0");
            closeTask();
            return;
        }
        final boolean[] chaining = {false};
        current = PostRecordDialog.buildMainDialog(this, getApplicationContext(), ids, kind, false, chaining, this::closeTask);
        current.setOnDismissListener(d -> {
            if (!chaining[0]) closeTask();
        });
        try {
            current.show();
            prefs.edit().remove("pending_review").apply();
            PostRecordDialog.cancelFallbackNotification(this);
            DebugJournal.event("review.activity", "shown=true; files=" + ids.size());
        } catch (RuntimeException error) {
            DebugJournal.failure("review_activity_show", error);
            closeTask();
        }
    }

    private void closeTask() {
        if (finishing) return;
        finishing = true;
        if (!isFinishing()) {
            finishAndRemoveTask();
            overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onDestroy() {
        awaiting = false;
        handler.removeCallbacksAndMessages(null);
        if (review != null) try { unregisterReceiver(review); } catch (Exception ignored) { }
        if (current != null && current.isShowing()) {
            try {
                current.dismiss();
            } catch (Exception ignored) {
            }
        }
        current = null;
        super.onDestroy();
    }
}
