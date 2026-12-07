package vn.ghiam.cuocgoi;

import com.google.android.accessibility.talkback.R;

import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.view.ContextThemeWrapper;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;

/** Shared post-recording review dialog that works both as a system overlay and inside PostRecordActivity. */
final class PostRecordDialog {
    private static AlertDialog activeOverlay;

    static List<String> parseValidIds(Context context, String json) {
        List<String> ids = new ArrayList<>();
        if (json == null || json.isEmpty()) return ids;
        try {
            RecordingStore store = new RecordingStore(context);
            JSONArray array = new JSONArray(json);
            for (int n = 0; n < array.length(); n++) {
                String id = array.getString(n);
                if (RecordingStore.validId(id) && store.media(id).isFile()) ids.add(id);
            }
        } catch (Exception ignored) {
        }
        return ids;
    }

    static String kindName(String type) {
        return "video".equals(type) ? "video" : "call".equals(type) ? "ghi âm cuộc gọi" : "ghi âm";
    }

    static void cancelFallbackNotification(Context context) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(RecordService.REVIEW_NOTIFICATION_ID);
        } catch (Exception ignored) {
        }
    }

    static void dismissOverlay() {
        if (activeOverlay != null) {
            try {
                if (activeOverlay.isShowing()) activeOverlay.dismiss();
            } catch (Exception ignored) {
            }
            activeOverlay = null;
        }
    }

    static boolean showOverlay(Context context, String idsJson, String type, Runnable onDone) {
        List<String> ids = parseValidIds(context, idsJson);
        if (ids.isEmpty()) {
            if (onDone != null) onDone.run();
            return false;
        }
        dismissOverlay();
        Context app = context.getApplicationContext();
        Context themed = new ContextThemeWrapper(app, R.style.RecorderAppTheme);
        final boolean[] chaining = {false};
        final boolean[] finished = {false};
        Runnable complete = () -> {
            if (!finished[0]) {
                finished[0] = true;
                activeOverlay = null;
                if (onDone != null) onDone.run();
            }
        };
        try {
            AlertDialog dialog = buildMainDialog(themed, app, ids, type, true, chaining, complete);
            applyOverlayType(dialog);
            dialog.setOnDismissListener(d -> {
                if (!chaining[0]) complete.run();
            });
            dialog.show();
            activeOverlay = dialog;
            app.getSharedPreferences("recorder", 0).edit().remove("pending_review").apply();
            cancelFallbackNotification(app);
            DebugJournal.event("review.overlay", "shown=true; files=" + ids.size());
            return true;
        } catch (Throwable e) {
            DebugJournal.failure("overlay_review", e);
            complete.run();
            return false;
        }
    }

    static AlertDialog buildMainDialog(Context uiContext, Context appContext, List<String> ids, String type, boolean asOverlay, boolean[] chaining, Runnable complete) {
        String name = kindName(type);
        RecordingStore store = new RecordingStore(appContext);
        return new AlertDialog.Builder(uiContext)
                .setTitle("Hoàn tất " + name + (ids.size() > 1 ? " — " + ids.size() + " phần" : ""))
                .setItems(new String[]{"Lưu", "Nghe lại hoặc xem lại", "Chia sẻ", "Xóa", "Chỉnh sửa trước khi lưu"}, (d, n) -> {
                    if (n == 4) {
                        openInMain(appContext, "edit_recording", ids.get(0));
                        complete.run();
                    } else if (n == 1) {
                        openInMain(appContext, "play_recording", ids.get(0));
                        complete.run();
                    } else if (n == 2) {
                        shareFiles(appContext, ids);
                        complete.run();
                    } else if (n == 3) {
                        chaining[0] = true;
                        AlertDialog confirm = new AlertDialog.Builder(uiContext)
                                .setTitle("Xóa các tệp vừa ghi?")
                                .setNegativeButton("Giữ lại", (a, b) -> complete.run())
                                .setPositiveButton("Xóa", (a, b) -> {
                                    for (String id : ids) store.delete(id);
                                    Toast.makeText(appContext, "Đã xóa tệp vừa ghi", Toast.LENGTH_SHORT).show();
                                    RecordService.publish(appContext, "Đã xóa tệp vừa ghi");
                                    complete.run();
                                })
                                .create();
                        if (asOverlay) applyOverlayType(confirm);
                        confirm.setOnCancelListener(c -> complete.run());
                        confirm.setOnDismissListener(c -> complete.run());
                        if (asOverlay) activeOverlay = confirm;
                        try {
                            confirm.show();
                        } catch (Throwable e) {
                            DebugJournal.failure("overlay_delete", e);
                            complete.run();
                        }
                    } else {
                        Toast.makeText(appContext, "Đã lưu tệp", Toast.LENGTH_SHORT).show();
                        complete.run();
                    }
                })
                .setNegativeButton("Đóng và giữ tệp", (d, w) -> complete.run())
                .setOnCancelListener(d -> complete.run())
                .create();
    }

    private static void applyOverlayType(AlertDialog dialog) {
        Window window = dialog.getWindow();
        if (window != null) {
            window.setType(Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
        }
    }

    private static void openInMain(Context context, String action, String id) {
        Intent intent = new Intent(context, MainActivity.class)
                .setAction(action)
                .putExtra("recording_id", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(context, "Không mở được ứng dụng", Toast.LENGTH_SHORT).show();
        }
    }

    static void shareFiles(Context context, List<String> ids) {
        RecordingStore store = new RecordingStore(context);
        try {
            if (ids.size() == 1) {
                Uri uri = ShareGrants.create(context, ids.get(0));
                Intent share = new Intent(Intent.ACTION_SEND)
                        .setType(store.mime(ids.get(0)))
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                share.setClipData(ClipData.newRawUri("Bản ghi", uri));
                Intent chooser = Intent.createChooser(share, "Chia sẻ bản ghi");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(chooser);
                return;
            }
            ArrayList<Uri> uris = new ArrayList<>();
            ClipData clip = null;
            for (String id : ids) {
                Uri uri = ShareGrants.create(context, id);
                uris.add(uri);
                if (clip == null) clip = ClipData.newRawUri("Bản ghi", uri);
                else clip.addItem(new ClipData.Item(uri));
            }
            Intent share = new Intent(Intent.ACTION_SEND_MULTIPLE)
                    .setType(store.mime(ids.get(0)))
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(clip);
            Intent chooser = Intent.createChooser(share, "Chia sẻ các phần");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Exception e) {
            Toast.makeText(context, "Chưa chia sẻ được tệp", Toast.LENGTH_SHORT).show();
        }
    }
}
