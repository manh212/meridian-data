package com.khiemthi.dienthoai;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsManager;
import android.view.View;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Lớp bọc an toàn gọi các cầu nối giọng nói, rung, AI, nghe giọng nói, trình soạn thảo,
 * bộ chọn phủ (overlay chooser), chuyển đầu ra âm thanh và SMS của Meridian.
 */
final class PhoneHost {
    private static final String SMS_PLUGIN_ID = "meridian_sms";
    private static final String SMS_THREAD_ACTIVITY =
            "com.google.android.accessibility.talkback.appstore.MeridianSmsThreadActivity";

    private PhoneHost() {}

    /** Đọc thông báo ưu tiên qua trình đọc màn hình Meridian; dự phòng qua View.announceForAccessibility. */
    static void speak(Context context, View fallbackView, String text, boolean interrupt) {
        if (text == null || text.trim().isEmpty()) return;
        try {
            if (context != null && PluginHostBridge.speak(context, text, interrupt)) {
                return;
            }
        } catch (Throwable ignored) {}
        if (fallbackView != null) {
            try {
                fallbackView.announceForAccessibility(text);
            } catch (Throwable ignored) {}
        }
    }

    static boolean speakDirect(Context context, String text, boolean interrupt) {
        if (context == null || text == null || text.trim().isEmpty()) return false;
        try {
            return PluginHostBridge.speak(context, text, interrupt);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void stopSpeech() {
        try {
            PluginHostBridge.stopSpeech();
        } catch (Throwable ignored) {}
    }

    /** Đọc lặp lại một câu qua giọng đọc của Meridian (ví dụ đọc tên người gọi đến). */
    static final class Repeater {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private Runnable task;
        private boolean stopped;

        void start(Context context, String text, int repeats) {
            stop();
            if (context == null || text == null || text.trim().isEmpty()) return;
            stopped = false;
            final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            final int total = Math.max(1, repeats);
            final int[] left = {total};
            task = new Runnable() {
                @Override public void run() {
                    if (stopped || left[0] <= 0) return;
                    speakDirect(app, text, left[0] == total);
                    left[0]--;
                    if (left[0] > 0 && !stopped) {
                        handler.postDelayed(this, 3200L);
                    }
                }
            };
            handler.post(task);
        }

        void stop() {
            stopped = true;
            if (task != null) {
                handler.removeCallbacks(task);
                task = null;
            }
            stopSpeech();
        }
    }

    static boolean vibrate(Context context, long durationMs, int amplitude) {
        if (context == null) return false;
        try {
            PluginHostBridge.vibrateOneShot(context, durationMs, amplitude);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean listenForSpeech(Context context, Consumer<String> onResult) {
        if (onResult == null || !ReaderAccess.enabled(context)) return false;
        Context app = context.getApplicationContext();
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable close = ReaderAccess.watch(app, () -> {
            if (done.compareAndSet(false, true)) cancelSpeechListening();
        });
        try {
            boolean started = PluginHostBridge.listenForSpeech(result -> {
                close.run();
                if (done.compareAndSet(false, true) && ReaderAccess.enabled(app)) onResult.accept(result);
            });
            if (started) {
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(close, 120_000L);
                return true;
            }
        } catch (Throwable ignored) {}
        close.run();
        return false;
    }

    static void cancelSpeechListening() {
        try {
            PluginHostBridge.cancelSpeechListening();
        } catch (Throwable ignored) {}
    }

    /** Gọi AI tích hợp của Meridian đồng bộ trên luồng nền. */
    static String askAiTextSync(Context context, String prompt, long timeoutMs) {
        if (!ReaderAccess.enabled(context)) return null;
        if (context == null || prompt == null || prompt.trim().isEmpty()) return null;
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> answer = new AtomicReference<>(null);
        try {
            PluginHostBridge.askAiText(context, prompt, (text, err) -> {
                if (text != null && !text.trim().isEmpty()) {
                    answer.set(text.trim());
                }
                latch.countDown();
            });
            latch.await(Math.max(1000L, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
            return null;
        }
        return ReaderAccess.enabled(context) ? answer.get() : null;
    }

    static void setClipboard(Context context, String label, String text) {
        if (context == null || text == null) return;
        try {
            if (PluginHostBridge.setClipboardText(context, text)) return;
        } catch (Throwable ignored) {}
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText(label == null ? "Số điện thoại" : label, text));
        } catch (Throwable ignored) {}
    }

    static String getClipboard(Context context) {
        if (context == null) return "";
        try {
            String t = PluginHostBridge.getClipboardText(context);
            if (t != null && !t.isEmpty()) return t;
        } catch (Throwable ignored) {}
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            CharSequence c = cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0
                    ? cm.getPrimaryClip().getItemAt(0).coerceToText(context) : null;
            return c == null ? "" : c.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    static boolean cycleAudioOutput(Context context) {
        if (context == null) return false;
        try {
            String res = PluginHostBridge.cycleAudioOutput(context);
            return res != null && !res.trim().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isAssistantVoiceAvailable(Context context) {
        if (!ReaderAccess.enabled(context)) return false;
        if (context == null) return false;
        try {
            return PluginHostBridge.isAssistantVoiceAvailable(context);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean synthesizeAssistantVoiceToWav(Context context, String text, java.io.File outFile, float speed) {
        if (!ReaderAccess.enabled(context)) return false;
        if (context == null || text == null || text.trim().isEmpty() || outFile == null) return false;
        try {
            return PluginHostBridge.synthesizeAssistantVoiceToWav(context, text, outFile, speed);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean saveToEditorDocument(Context context, String title, String content) {
        if (context == null || content == null || content.trim().isEmpty()) return false;
        try {
            return PluginHostBridge.saveToEditorDocument(context, title, content);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean showOverlayChooser(Context context, String title, List<String> items, Consumer<Integer> onPick) {
        if (context == null || items == null || items.isEmpty() || onPick == null) return false;
        try {
            PluginHostBridge.showOverlayChooser(context, title, items, onPick);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Mở màn hình nhắn tin: ưu tiên Tin nhắn Meridian (meridian_sms) nếu đã cài, sau đó dự phòng smsto:. */
    static boolean openSms(Context context, String number) {
        return openSmsWithBody(context, number, null);
    }

    static boolean openSmsWithBody(Context context, String number, String body) {
        if (context == null || number == null || number.trim().isEmpty()) return false;
        Uri uri = Uri.fromParts("smsto", number, null);
        try {
            List<String> installed = PluginHostBridge.getInstalledPluginIds(context);
            if (installed != null && installed.contains(SMS_PLUGIN_ID)) {
                Intent smsIntent = new Intent(Intent.ACTION_SENDTO, uri)
                        .setComponent(new ComponentName(context.getPackageName(), SMS_THREAD_ACTIVITY));
                if (body != null && !body.isEmpty()) smsIntent.putExtra("sms_body", body);
                if (!(context instanceof android.app.Activity)) smsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(smsIntent);
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            Intent fallback = new Intent(Intent.ACTION_SENDTO, uri);
            if (body != null && !body.isEmpty()) fallback.putExtra("sms_body", body);
            if (!(context instanceof android.app.Activity)) fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(fallback);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Gửi tin nhắn nhanh ngay lập tức (dùng khi từ chối cuộc gọi đến kèm tin nhắn).
     * Ưu tiên gửi trực tiếp qua SmsManager nếu có quyền SEND_SMS; nếu không mở sẵn Tin nhắn Meridian kèm nội dung.
     */
    @SuppressWarnings("deprecation")
    static boolean sendQuickSms(Context context, String number, String body) {
        if (context == null || number == null || number.trim().isEmpty() || body == null || body.trim().isEmpty()) {
            return false;
        }
        String clean = PhoneNumbers.clean(number);
        if (clean.isEmpty()) return false;
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                SmsManager sm = Build.VERSION.SDK_INT >= 31
                        ? context.getSystemService(SmsManager.class)
                        : SmsManager.getDefault();
                if (sm != null) {
                    ArrayList<String> parts = sm.divideMessage(body.trim());
                    if (parts != null && parts.size() > 1) {
                        sm.sendMultipartTextMessage(clean, null, parts, null, null);
                    } else {
                        sm.sendTextMessage(clean, null, body.trim(), null, null);
                    }
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return openSmsWithBody(context, clean, body.trim());
    }

    /** Kiểm tra xem bộ nhận dạng giọng nói ngoại tuyến SODA của Meridian đã sẵn sàng chưa. */
    static boolean isOfflineSodaAvailable(Context c) {
        if (!ReaderAccess.enabled(c)) return false;
        if (c == null) return false;
        try {
            return PluginHostBridge.isOfflineSodaAvailable(c.getApplicationContext());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Nhận dạng giọng nói tiếng Việt ngoại tuyến qua SODA từ PCM 16kHz 16-bit mono (chạy trên luồng nền). */
    static String transcribePcmWithSoda(Context c, byte[] pcm16kMono) {
        if (!ReaderAccess.enabled(c)) return null;
        if (c == null || pcm16kMono == null || pcm16kMono.length == 0) return null;
        try {
            return PluginHostBridge.transcribePcmWithSoda(c.getApplicationContext(), pcm16kMono);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Kiểm tra quyền hiển thị thông báo cuộc gọi toàn màn hình (Android 14+). */
    static boolean canUseFullScreenIntent(Context c) {
        if (c == null) return true;
        try {
            return PluginHostBridge.canUseFullScreenIntent(c.getApplicationContext());
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Mở trang cài đặt cấp quyền hiện cuộc gọi toàn màn hình trên Android 14+. */
    static boolean requestFullScreenIntentPermission(android.app.Activity activity) {
        if (activity == null) return false;
        try {
            return PluginHostBridge.requestFullScreenIntentPermission(activity);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Mở trang cấp quyền Hiển thị trên ứng dụng khác để cuộc gọi mở toàn màn hình cả khi đang dùng ứng dụng khác. */
    static boolean requestOverlayPermission(android.app.Activity activity, int requestCode) {
        if (activity == null) return false;
        try {
            return PluginHostBridge.requestOverlayPermission(activity, requestCode);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
