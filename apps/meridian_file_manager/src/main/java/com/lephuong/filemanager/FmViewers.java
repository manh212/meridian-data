package com.lephuong.filemanager;

import android.app.Activity;
import android.content.Context;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.InputType;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Xem và sửa văn bản, đọc chữ trong Word (DOCX), xem ảnh, nghe âm thanh: ngay trong ứng dụng. */
public class FmViewers {

    static final long MAX_EDIT = Long.MAX_VALUE, MAX_READ = Long.MAX_VALUE;
    private static final Handler main = Looper.getMainLooper() != null ? new Handler(Looper.getMainLooper()) : null;

    // =====================================================================
    //  VĂN BẢN
    // =====================================================================

    static String readText(File f, long limit) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0 && (limit <= 0 || total < limit)) {
                bo.write(buf, 0, n);
                total += n;
            }
            byte[] b = bo.toByteArray();
            if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF) {
                return new String(b, 3, b.length - 3, Charset.forName("UTF-8"));
            }
            if (b.length >= 2 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xFE) {
                return new String(b, 2, b.length - 2, Charset.forName("UTF-16LE"));
            }
            if (b.length >= 2 && (b[0] & 0xff) == 0xFE && (b[1] & 0xff) == 0xFF) {
                return new String(b, 2, b.length - 2, Charset.forName("UTF-16BE"));
            }
            return new String(b, Charset.forName("UTF-8"));
        } finally {
            in.close();
        }
    }

    /** Ghi vào tệp tạm rồi mới thay, để không mất nội dung nếu đang ghi thì bị dừng. */
    static void writeTextAtomic(File f, String text) throws Exception {
        File tmp = new File(f.getParentFile(), "." + f.getName() + ".dangluu");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            out.write(text.getBytes("UTF-8"));
            out.getFD().sync();
        } finally {
            out.close();
        }
        long t = System.currentTimeMillis();
        if (f.exists() && !f.delete()) {
            tmp.delete();
            throw new Exception("không thay được tệp cũ");
        }
        if (!tmp.renameTo(f)) throw new Exception("không ghi được tệp");
        f.setLastModified(t);
    }

    /** Xoá thư mục hoặc tệp, bỏ qua lỗi (dùng cho bộ nhớ đệm của ứng dụng). */
    static void deleteQuiet(File f) {
        if (f == null || !f.exists()) return;
        File[] l = f.listFiles();
        if (l != null) for (File c : l) deleteQuiet(c);
        f.delete();
    }

    static void full(Dialog d) {
        try {
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  WORD (DOCX): lấy chữ, mỗi đoạn một dòng
    // =====================================================================

    private static String decodeXmlEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        StringBuilder out = new StringBuilder(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 12) {
                    String ent = s.substring(i + 1, semi);
                    if ("lt".equals(ent)) { out.append('<'); i = semi; continue; }
                    if ("gt".equals(ent)) { out.append('>'); i = semi; continue; }
                    if ("quot".equals(ent)) { out.append('"'); i = semi; continue; }
                    if ("apos".equals(ent)) { out.append('\''); i = semi; continue; }
                    if ("amp".equals(ent)) { out.append('&'); i = semi; continue; }
                    if (ent.startsWith("#")) {
                        try {
                            int cp = (ent.length() > 1 && (ent.charAt(1) == 'x' || ent.charAt(1) == 'X'))
                                    ? Integer.parseInt(ent.substring(2), 16)
                                    : Integer.parseInt(ent.substring(1), 10);
                            if (Character.isValidCodePoint(cp)) {
                                out.appendCodePoint(cp);
                                i = semi;
                                continue;
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    static String docxText(File f) throws Exception {
        ZipFile z = new ZipFile(f);
        try {
            ZipEntry e = z.getEntry("word/document.xml");
            if (e == null) throw new Exception("không phải tệp Word hợp lệ");
            InputStream in = z.getInputStream(e);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            in.close();
            String xml = bo.toString("UTF-8");
            xml = xml.replaceAll("</w:p>", "\n").replaceAll("</w:tr>", "\n")
                    .replaceAll("<w:tab/>", "\t").replaceAll("<w:br[^>]*/?>", "\n").replaceAll("<w:cr/>", "\n");
            xml = xml.replaceAll("<[^>]+>", "");
            xml = decodeXmlEntities(xml);
            return xml.replaceAll("\n{3,}", "\n\n").trim();
        } finally {
            z.close();
        }
    }

    // =====================================================================
    //  ẢNH
    // =====================================================================

    private static Bitmap applyExifRotation(File f, Bitmap bm) {
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            int ori = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL);
            int deg = 0;
            if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
            else if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
            else if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            if (deg == 0) return bm;
            android.graphics.Matrix mx = new android.graphics.Matrix();
            mx.postRotate(deg);
            Bitmap rotated = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), mx, true);
            if (rotated != bm) bm.recycle();
            return rotated;
        } catch (Throwable ignored) {
            return bm;
        }
    }

    static void showImage(Activity a, File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int sample = 1;
        while (o.outWidth > 0 && o.outHeight > 0
                && ((long) (o.outWidth / sample) * (long) (o.outHeight / sample) * 4L) > 96L * 1024L * 1024L) {
            sample *= 2;
        }
        Bitmap bm = null;
        for (int attempt = 0; attempt < 5 && bm == null; attempt++) {
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            try {
                bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
                if (bm == null) break;
            } catch (OutOfMemoryError oom) {
                sample *= 2;
            }
        }
        if (bm == null) {
            FileActivity.say(a, "Không mở được ảnh này");
            return;
        }
        bm = applyExifRotation(f, bm);
        final Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ImageView iv = new ImageView(a);
        iv.setImageBitmap(bm);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        String desc = f.getName() + ", ảnh " + o.outWidth + " nhân " + o.outHeight + " điểm ảnh";
        String taken = FmInfo.imageTaken(f);
        if (taken != null) desc += ", chụp " + taken;
        iv.setContentDescription(desc + ". Chạm đúp để đóng");
        iv.setClickable(true);
        iv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        d.setContentView(iv);
        d.show();
        FileActivity.say(a, desc);
    }

    // =====================================================================
    //  ÂM THANH: phát, tua 10 giây, tốc độ, nhớ vị trí, phát nối tiếp cả thư mục
    // =====================================================================

    private static MediaPlayer player;
    private static AudioManager audioMgr;
    private static MediaSession mediaSession;
    private static final AudioManager.OnAudioFocusChangeListener focusListener = new AudioManager.OnAudioFocusChangeListener() {
        public void onAudioFocusChange(int change) {
            MediaPlayer p = player;
            if (p == null) return;
            try {
                if ((change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) && p.isPlaying()) {
                    p.pause();
                    updateMediaSessionState();
                    if (audioStateListener != null && main != null) main.post(audioStateListener);
                }
            } catch (Exception ignored) {
            }
        }
    };
    private static File currentAudioFile;
    private static List<File> currentPlaylist;
    private static int currentTrackIndex;
    private static float currentSpeed = 1f;
    private static long sleepEndElapsedMs = 0L;
    private static boolean sleepAtTrackEnd = false;
    private static Runnable sleepExpireRunnable;
    private static Runnable activeRefreshUi;
    private static Runnable activeTick;
    private static Runnable restoreAudioDialog;
    private static AlertDialog activeAudioDialog;
    private static Context activeAudioContext;
    private static boolean audioPrepared;
    private static boolean pauseWhenPrepared;
    static Runnable audioStateListener;

    static boolean isAudioActive() { return player != null; }
    static boolean isAudioPlaying() {
        try { return audioPrepared && player != null && player.isPlaying(); } catch (Exception e) { return false; }
    }
    static String currentAudioTitle() { return currentAudioFile != null ? currentAudioFile.getName() : ""; }
    static void toggleAudioPause() {
        MediaPlayer p = player;
        if (p == null || !audioPrepared) return;
        try {
            if (p.isPlaying()) p.pause(); else p.start();
            updateMediaSessionState();
            if (activeRefreshUi != null && main != null) main.post(activeRefreshUi);
            if (audioStateListener != null && main != null) main.post(audioStateListener);
        } catch (Exception ignored) {}
    }
    static void reopenAudioPlayer(Activity a) {
        if (restoreAudioDialog != null && player != null) restoreAudioDialog.run();
        else if (currentPlaylist != null && !currentPlaylist.isEmpty()) {
            int idx = Math.max(0, Math.min(currentTrackIndex, currentPlaylist.size() - 1));
            showAudio(a, currentPlaylist, idx);
        }
    }

    public static int savedAudioPositionMs(Context ctx, File f) {
        if (ctx == null || f == null) return 0;
        SharedPreferences prefs = ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        return Math.max(0, prefs.getInt("pos_" + f.getAbsolutePath(), 0));
    }

    public static void clearAudioPosition(Context ctx, File f) {
        if (ctx == null || f == null) return;
        ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE).edit()
                .remove("pos_" + f.getAbsolutePath()).apply();
    }

    public static String savedAudioPositionLabel(Context ctx, File f) {
        if (ctx == null || f == null || !Fm.CAT_AUDIO.equals(Fm.category(f))) return null;
        int ms = savedAudioPositionMs(ctx, f);
        return ms > 5000 ? ("nghe dở tại " + Fm.duration(ms)) : null;
    }

    static void showAudioBookmarksFromList(final Activity a, final List<File> playlist, final int trackIndex) {
        if (playlist == null || trackIndex < 0 || trackIndex >= playlist.size()) return;
        final File target = playlist.get(trackIndex);
        final SharedPreferences prefs = a.getSharedPreferences(Fm.PREFS, Activity.MODE_PRIVATE);
        final List<FmAudioMarks.Mark> marks = FmAudioMarks.list(prefs, target);
        if (marks.isEmpty()) {
            FileActivity.say(a, "Tệp này chưa có dấu trang nào");
            return;
        }
        String[] items = new String[marks.size()];
        for (int i = 0; i < marks.size(); i++) {
            FmAudioMarks.Mark m = marks.get(i);
            String t = m.title == null || m.title.trim().isEmpty() ? ("Dấu trang " + (i + 1)) : m.title.trim();
            items[i] = t + " — " + Fm.clock(m.position);
        }
        new AlertDialog.Builder(a)
                .setTitle("Dấu trang của " + target.getName())
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        FmAudioMarks.Mark m = marks.get(which);
                        showAudioAt(a, playlist, trackIndex, m.position);
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    static void showAudio(final Activity a, final List<File> playlist, final int startIndex) {
        showAudioAt(a, playlist, startIndex, -1);
    }

    static void showAudioAt(final Activity a, final List<File> playlist, final int startIndex, final int explicitPositionMs) {
        if (playlist == null || playlist.isEmpty() || startIndex < 0 || startIndex >= playlist.size()) return;
        if (explicitPositionMs < 0 && player != null && restoreAudioDialog != null
                && playlist.equals(currentPlaylist) && playlist.get(startIndex).equals(currentAudioFile)) {
            restoreAudioDialog.run();
            return;
        }
        stopAudio();
        final SharedPreferences prefs = a.getSharedPreferences(Fm.PREFS, Activity.MODE_PRIVATE);
        final int[] idx = {startIndex};
        final int[] pendingSeekMs = {explicitPositionMs};
        final float[] speeds = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        final int[] speedIdx = {Math.max(0, Math.min(speeds.length - 1, prefs.getInt("audio_speed", 1)))};
        currentSpeed = speeds[speedIdx[0]];
        final boolean[] chain = {prefs.getBoolean("audio_chain", true)};
        activeAudioContext = a.getApplicationContext();

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 24, 40, 24);
        final TextView name = new TextView(a);
        name.setTextSize(18);
        final TextView statusTv = new TextView(a);
        statusTv.setTextSize(14);
        statusTv.setVisibility(View.GONE);
        final TextView time = new TextView(a);
        time.setTextSize(16);
        final SeekBar seek = new SeekBar(a);
        seek.setMax(1000);
        LinearLayout row1 = new LinearLayout(a), row2 = new LinearLayout(a);
        final Button back = btn(a, "Lùi 10 giây"), play = btn(a, "Tạm dừng"), fwd = btn(a, "Tới 10 giây");
        final Button prev = btn(a, "Bài trước"), next = btn(a, "Bài sau"), moreBtn = btn(a, "Tùy chọn khác");
        row1.addView(back, wrap());
        row1.addView(play, wrap());
        row1.addView(fwd, wrap());
        row2.addView(prev, wrap());
        row2.addView(next, wrap());
        row2.addView(moreBtn, wrap());
        box.addView(name);
        box.addView(statusTv);
        box.addView(time);
        box.addView(seek);
        box.addView(row1);
        box.addView(row2);

        final boolean[] minimize = {false};
        final AlertDialog d = new AlertDialog.Builder(a).setTitle("Trình phát âm thanh").setView(box)
                .setPositiveButton("Thu gọn", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int w) { minimize[0] = true; }
                })
                .setNegativeButton("Đóng", null).create();

        final Runnable[] load = new Runnable[1];
        final Runnable updateButtons = new Runnable() {
            public void run() {
                play.setText(isAudioPlaying() ? "Tạm dừng" : "Phát");
                String sleepDesc = sleepSummary();
                File cur = (idx[0] >= 0 && idx[0] < playlist.size()) ? playlist.get(idx[0]) : null;
                int markCount = cur != null ? FmAudioMarks.list(prefs, cur).size() : 0;
                StringBuilder st = new StringBuilder();
                if (!sleepDesc.isEmpty()) st.append(sleepDesc);
                if (markCount > 0) {
                    if (st.length() > 0) st.append(" • ");
                    st.append(markCount).append(" dấu trang");
                }
                if (st.length() > 0) {
                    statusTv.setText(st.toString());
                    statusTv.setVisibility(View.VISIBLE);
                } else {
                    statusTv.setVisibility(View.GONE);
                }
            }
        };
        final Runnable tick = new Runnable() {
            public void run() {
                MediaPlayer p = player;
                if (activeTick != this || p == null || !audioPrepared) return;
                try {
                    if (sleepEndElapsedMs > 0L && SystemClock.elapsedRealtime() >= sleepEndElapsedMs
                            && sleepExpireRunnable != null) sleepExpireRunnable.run();
                    int pos = p.getCurrentPosition(), dur = p.getDuration();
                    if (d.isShowing()) {
                        time.setText(Fm.clock(pos) + " / " + Fm.clock(dur));
                        if (dur > 0) seek.setProgress((int) (pos * 1000L / dur));
                        seek.setContentDescription("Vị trí " + Fm.duration(pos) + " trên " + Fm.duration(dur));
                        updateButtons.run();
                    }
                    if (idx[0] >= 0 && idx[0] < playlist.size()) {
                        String key = "pos_" + playlist.get(idx[0]).getAbsolutePath();
                        if (dur > 0 && pos >= (long) dur * 98 / 100) {
                            prefs.edit().remove(key).apply();
                        } else if (pos > 5000) {
                            prefs.edit().putInt(key, pos).apply();
                        } else if (prefs.contains(key)) {
                            prefs.edit().remove(key).apply();
                        }
                    }
                } catch (Exception ignored) {
                }
                main.postDelayed(this, 1000);
            }
        };

        final Runnable loadTrack = new Runnable() {
            public void run() {
                stopAudioInternal(false);
                activeAudioDialog = d;
                activeRefreshUi = updateButtons;
                activeTick = tick;
                final File f = playlist.get(idx[0]);
                currentAudioFile = f;
                currentPlaylist = playlist;
                currentTrackIndex = idx[0];
                name.setText((idx[0] + 1) + " trên " + playlist.size() + ": " + f.getName());
                try {
                    final MediaPlayer p = new MediaPlayer();
                    player = p;
                    try { p.setWakeMode(a.getApplicationContext(), android.os.PowerManager.PARTIAL_WAKE_LOCK); }
                    catch (SecurityException ignored) {}
                    p.setDataSource(f.getAbsolutePath());
                    updateMediaSessionMetadata(f, 0);
                    updateMediaSessionState();
                    p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                        public void onPrepared(MediaPlayer mp) {
                            if (player != mp) {
                                try { mp.release(); } catch (Exception ignored) {}
                                return;
                            }
                            try {
                                if (sleepEndElapsedMs > 0L && SystemClock.elapsedRealtime() >= sleepEndElapsedMs
                                        && sleepExpireRunnable != null) sleepExpireRunnable.run();
                                audioPrepared = true;
                                int resumePos = 0;
                                if (pendingSeekMs[0] >= 0) {
                                    int dur = mp.getDuration();
                                    resumePos = dur > 0 ? Math.min(pendingSeekMs[0], Math.max(0, dur - 500)) : pendingSeekMs[0];
                                    pendingSeekMs[0] = -1;
                                    if (resumePos == 0) clearAudioPosition(a, f);
                                    mp.seekTo(resumePos);
                                } else {
                                    int saved = prefs.getInt("pos_" + f.getAbsolutePath(), 0);
                                    if (saved > 5000 && saved < mp.getDuration() - 5000) {
                                        resumePos = Math.max(0, saved - 3000);
                                        mp.seekTo(resumePos);
                                    }
                                }
                                if (Build.VERSION.SDK_INT >= 23) {
                                    try {
                                        mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(speeds[speedIdx[0]]));
                                    } catch (Exception ignored) {
                                    }
                                }
                                try {
                                    audioMgr = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
                                    if (audioMgr != null) audioMgr.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
                                } catch (Exception ignored) {
                                }
                                if (sleepEndElapsedMs > 0L && SystemClock.elapsedRealtime() >= sleepEndElapsedMs
                                        && sleepExpireRunnable != null) {
                                    pauseWhenPrepared = true;
                                    sleepExpireRunnable.run();
                                }
                                if (pauseWhenPrepared) {
                                    if (mp.isPlaying()) mp.pause();
                                    pauseWhenPrepared = false;
                                } else {
                                    mp.start();
                                }
                                ensureMediaSession(a, playlist, idx, pendingSeekMs, load, updateButtons, time);
                                updateMediaSessionMetadata(f, mp.getDuration());
                                updateMediaSessionState();
                                if (audioStateListener != null && main != null) main.post(audioStateListener);
                                if (isAudioPlaying()) FileActivity.say(a, "Đang phát " + f.getName() + (resumePos > 0 ? ", tiếp từ " + Fm.duration(resumePos) : ""));
                                updateButtons.run();
                                main.removeCallbacks(tick);
                                main.post(tick);
                            } catch (Exception e) {
                                if (player == mp) stopAudio();
                                FileActivity.say(a, "Không phát được " + f.getName());
                            }
                        }
                    });
                    p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                        public boolean onError(MediaPlayer mp, int what, int extra) {
                            if (player != mp) return true;
                            stopAudio();
                            FileActivity.say(a, "Không phát được " + f.getName());
                            updateButtons.run();
                            return true;
                        }
                    });
                    p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        public void onCompletion(MediaPlayer mp) {
                            if (player != mp) return;
                            prefs.edit().remove("pos_" + f.getAbsolutePath()).apply();
                            if (sleepAtTrackEnd) {
                                clearSleepTimer();
                                updateMediaSessionState();
                                updateButtons.run();
                                if (audioStateListener != null && main != null) main.post(audioStateListener);
                                FileActivity.say(a, "Đã tạm dừng theo hẹn giờ khi hết bài");
                                return;
                            }
                            if (chain[0] && idx[0] < playlist.size() - 1) {
                                idx[0]++;
                                load[0].run();
                            } else {
                                updateMediaSessionState();
                                updateButtons.run();
                                if (audioStateListener != null && main != null) main.post(audioStateListener);
                            }
                        }
                    });
                    p.prepareAsync();
                } catch (Exception e) {
                    stopAudio();
                    FileActivity.say(a, "Không phát được " + f.getName());
                }
                updateButtons.run();
            }
        };
        load[0] = loadTrack;

        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                MediaPlayer p = player;
                if (p == null) {
                    load[0].run();
                    return;
                }
                if (!audioPrepared) {
                    FileActivity.say(a, "Đang chuẩn bị âm thanh");
                    return;
                }
                toggleAudioPause();
                updateMediaSessionState();
                updateButtons.run();
            }
        });
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { seekBy(-10000, time); }
        });
        fwd.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { seekBy(10000, time); }
        });
        prev.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (idx[0] > 0) {
                    pendingSeekMs[0] = -1;
                    idx[0]--;
                    load[0].run();
                } else FileActivity.say(a, "Đây là bài đầu tiên");
            }
        });
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (idx[0] < playlist.size() - 1) {
                    pendingSeekMs[0] = -1;
                    idx[0]++;
                    load[0].run();
                } else FileActivity.say(a, "Đây là bài cuối cùng");
            }
        });

        moreBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final File cur = playlist.get(idx[0]);
                int markCount = FmAudioMarks.list(prefs, cur).size();
                String sleepLabel = sleepSummary();
                String speedLabel = "Tốc độ phát: " + String.format(Locale.US, "%.2f", speeds[speedIdx[0]]).replace('.', ',') + " lần";
                String[] opts = new String[]{
                        "Dấu trang âm thanh (" + markCount + ")",
                        "Thêm dấu trang tại vị trí đang nghe",
                        sleepLabel.isEmpty() ? "Hẹn giờ tạm dừng" : ("Hẹn giờ tạm dừng (" + sleepLabel + ")"),
                        chain[0] ? "Phát nối tiếp danh sách: đang bật" : "Phát nối tiếp danh sách: đang tắt",
                        speedLabel,
                        "Chuyển loa ngoài / tai nghe",
                        "Phát lại từ đầu"
                };
                new AlertDialog.Builder(a)
                        .setTitle("Tùy chọn khác")
                        .setItems(opts, new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                switch (which) {
                                    case 0:
                                        showBookmarksManager(a, prefs, cur, updateButtons);
                                        break;
                                    case 1:
                                        promptAddBookmark(a, prefs, cur, null, updateButtons);
                                        break;
                                    case 2:
                                        showSleepTimerDialog(a, updateButtons);
                                        break;
                                    case 3:
                                        chain[0] = !chain[0];
                                        prefs.edit().putBoolean("audio_chain", chain[0]).apply();
                                        updateButtons.run();
                                        FileActivity.say(a, chain[0] ? "Phát nối tiếp danh sách: đang bật" : "Phát nối tiếp danh sách: đang tắt");
                                        break;
                                    case 4:
                                        showSpeedDialog(a, prefs, speeds, speedIdx, updateButtons);
                                        break;
                                    case 5:
                                        try {
                                            String out = PluginHostBridge.cycleAudioOutput(a);
                                            if (out != null && !out.isEmpty()) FileActivity.say(a, out);
                                        } catch (Throwable ignored) {}
                                        break;
                                    case 6:
                                        clearAudioPosition(a, cur);
                                        MediaPlayer p = player;
                                        if (p != null && audioPrepared) {
                                            try {
                                                p.seekTo(0);
                                                if (!p.isPlaying()) p.start();
                                                updateMediaSessionState();
                                                updateButtons.run();
                                                FileActivity.say(a, "Đã phát lại từ đầu");
                                            } catch (Exception ignored) {}
                                        } else {
                                            pendingSeekMs[0] = 0;
                                            load[0].run();
                                        }
                                        break;
                                }
                            }
                        })
                        .setNegativeButton("Đóng", null)
                        .show();
            }
        });

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                MediaPlayer p = player;
                if (fromUser && p != null && audioPrepared) {
                    p.seekTo((int) ((long) p.getDuration() * v / 1000));
                    updateMediaSessionState();
                }
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface x) {
                if (activeAudioDialog != d) return;
                if (!minimize[0]) {
                    stopAudio();
                } else {
                    if (audioStateListener != null && main != null) main.post(audioStateListener);
                }
            }
        });
        d.show();
        try {
            d.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        } catch (Exception ignored) {
        }
        restoreAudioDialog = new Runnable() {
            public void run() {
                if (activeAudioDialog != d || a.isFinishing() || a.isDestroyed()) return;
                minimize[0] = false;
                if (!d.isShowing()) d.show();
                updateButtons.run();
            }
        };
        load[0].run();
    }

    private static void showBookmarksManager(final Activity a, final SharedPreferences prefs, final File file, final Runnable onChanged) {
        final List<FmAudioMarks.Mark> marks = FmAudioMarks.list(prefs, file);
        String[] labels = new String[marks.size() + 1];
        labels[0] = "+ Thêm dấu trang tại vị trí đang nghe";
        for (int i = 0; i < marks.size(); i++) {
            FmAudioMarks.Mark m = marks.get(i);
            String title = m.title == null || m.title.trim().isEmpty() ? ("Dấu trang " + (i + 1)) : m.title.trim();
            labels[i + 1] = title + " — " + Fm.clock(m.position);
        }
        new AlertDialog.Builder(a)
                .setTitle("Dấu trang của " + file.getName() + " (" + marks.size() + "/" + FmAudioMarks.LIMIT + ")")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            promptAddBookmark(a, prefs, file, null, onChanged);
                            return;
                        }
                        final FmAudioMarks.Mark selected = marks.get(which - 1);
                        String title = selected.title == null || selected.title.trim().isEmpty()
                                ? ("Dấu trang ở " + Fm.clock(selected.position)) : selected.title.trim();
                        new AlertDialog.Builder(a)
                                .setTitle(title + " (" + Fm.clock(selected.position) + ")")
                                .setItems(new String[]{"Nhảy tới dấu trang này", "Sửa tên dấu trang", "Xóa dấu trang"}, new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d2, int act) {
                                        if (act == 0) {
                                            MediaPlayer p = player;
                                            if (p == null || !audioPrepared || currentAudioFile == null || !currentAudioFile.equals(file)) {
                                                FileActivity.say(a, "Bài hiện tại đã đổi. Hãy mở lại bài chứa dấu trang");
                                                return;
                                            }
                                            int dur = p.getDuration();
                                            if (dur > 0 && selected.position >= dur) {
                                                FileActivity.say(a, "Dấu trang nằm ngoài thời lượng của tệp hiện tại");
                                                return;
                                            }
                                            p.seekTo(selected.position);
                                            if (!p.isPlaying()) p.start();
                                            updateMediaSessionState();
                                            onChanged.run();
                                            FileActivity.say(a, "Đã nhảy tới " + Fm.duration(selected.position));
                                        } else if (act == 1) {
                                            promptAddBookmark(a, prefs, file, selected, onChanged);
                                        } else {
                                            if (FmAudioMarks.remove(prefs, file, selected)) {
                                                onChanged.run();
                                                FileActivity.say(a, "Đã xóa dấu trang");
                                            }
                                        }
                                    }
                                })
                                .setNegativeButton("Đóng", null)
                                .show();
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private static void promptAddBookmark(final Activity a, final SharedPreferences prefs, final File file,
                                          final FmAudioMarks.Mark existing, final Runnable onChanged) {
        MediaPlayer p = player;
        final int pos;
        if (existing != null) {
            pos = existing.position;
        } else {
            if (p == null || !audioPrepared || currentAudioFile == null || !currentAudioFile.equals(file)) {
                FileActivity.say(a, "Bài hiện tại đã đổi. Hãy mở lại Dấu trang");
                return;
            }
            pos = Math.max(0, p.getCurrentPosition());
        }
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setHint("Tên dấu trang (để trống dùng mốc giờ)");
        if (existing != null && existing.title != null) input.setText(existing.title);
        else input.setText("Dấu trang " + Fm.clock(pos));
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(a)
                .setTitle(existing == null ? ("Thêm dấu trang ở " + Fm.clock(pos)) : "Sửa tên dấu trang")
                .setView(input)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String title = input.getText().toString().trim();
                        if (title.isEmpty()) title = "Dấu trang " + Fm.clock(pos);
                        if (FmAudioMarks.save(prefs, file, existing, pos, title)) {
                            onChanged.run();
                            FileActivity.say(a, existing == null ? ("Đã lưu dấu trang tại " + Fm.duration(pos)) : "Đã cập nhật tên dấu trang");
                        } else {
                            FileActivity.say(a, "Không lưu được dấu trang (tối đa " + FmAudioMarks.LIMIT + " dấu trang mỗi tệp)");
                        }
                    }
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private static void showSleepTimerDialog(final Activity a, final Runnable onChanged) {
        String cur = sleepSummary();
        final boolean active = !cur.isEmpty();
        final String[] opts = active
                ? new String[]{"15 phút", "30 phút", "45 phút", "60 phút", "Nhập số phút tùy chọn...", "Khi bài đang nghe kết thúc", "Hủy hẹn giờ đang bật"}
                : new String[]{"15 phút", "30 phút", "45 phút", "60 phút", "Nhập số phút tùy chọn...", "Khi bài đang nghe kết thúc"};
        new AlertDialog.Builder(a)
                .setTitle(active ? ("Hẹn giờ tạm dừng (" + cur + ")") : "Hẹn giờ tạm dừng")
                .setItems(opts, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) setSleepMinutes(a, 15, onChanged);
                        else if (which == 1) setSleepMinutes(a, 30, onChanged);
                        else if (which == 2) setSleepMinutes(a, 45, onChanged);
                        else if (which == 3) setSleepMinutes(a, 60, onChanged);
                        else if (which == 4) {
                            final EditText et = new EditText(a);
                            et.setInputType(InputType.TYPE_CLASS_NUMBER);
                            et.setHint("Số phút (ví dụ 20)");
                            new AlertDialog.Builder(a)
                                    .setTitle("Hẹn giờ tạm dừng (phút)")
                                    .setView(et)
                                    .setPositiveButton("Đặt hẹn giờ", new DialogInterface.OnClickListener() {
                                        public void onClick(DialogInterface d2, int w) {
                                            try {
                                                int mins = Integer.parseInt(et.getText().toString().trim());
                                                if (mins < 1 || mins > 720) {
                                                    FileActivity.say(a, "Hãy nhập từ 1 đến 720 phút");
                                                    return;
                                                }
                                                setSleepMinutes(a, mins, onChanged);
                                            } catch (Exception e) {
                                                FileActivity.say(a, "Số phút không hợp lệ");
                                            }
                                        }
                                    })
                                    .setNegativeButton("Huỷ", null)
                                    .show();
                        } else if (which == 5) {
                            clearSleepTimer();
                            sleepAtTrackEnd = true;
                            onChanged.run();
                            FileActivity.say(a, "Sẽ tạm dừng khi hết bài đang nghe");
                        } else if (which == 6) {
                            clearSleepTimer();
                            onChanged.run();
                            FileActivity.say(a, "Đã hủy hẹn giờ tạm dừng");
                        }
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private static void setSleepMinutes(final Activity a, int minutes, final Runnable onChanged) {
        clearSleepTimer();
        long delayMs = minutes * 60_000L;
        sleepEndElapsedMs = SystemClock.elapsedRealtime() + delayMs;
        sleepExpireRunnable = new Runnable() {
            public void run() {
                if (sleepExpireRunnable != this) return;
                if (main != null) main.removeCallbacks(this);
                sleepEndElapsedMs = 0L;
                sleepExpireRunnable = null;
                MediaPlayer p = player;
                if (p != null && audioPrepared) {
                    try { if (p.isPlaying()) p.pause(); } catch (Exception ignored) {}
                } else if (p != null) pauseWhenPrepared = true;
                updateMediaSessionState();
                if (activeRefreshUi != null) activeRefreshUi.run();
                if (audioStateListener != null) audioStateListener.run();
                Context ctx = activeAudioContext != null ? activeAudioContext : a;
                FileActivity.say(ctx, "Đã tạm dừng âm thanh theo hẹn giờ");
            }
        };
        if (main != null) main.postDelayed(sleepExpireRunnable, delayMs);
        onChanged.run();
        FileActivity.say(a, "Sẽ tạm dừng sau " + minutes + " phút");
    }

    private static void clearSleepTimer() {
        sleepAtTrackEnd = false;
        pauseWhenPrepared = false;
        sleepEndElapsedMs = 0L;
        if (sleepExpireRunnable != null && main != null) {
            main.removeCallbacks(sleepExpireRunnable);
        }
        sleepExpireRunnable = null;
    }

    private static String sleepSummary() {
        if (sleepAtTrackEnd) return "Hẹn giờ: khi hết bài";
        if (sleepEndElapsedMs > 0L) {
            long rem = sleepEndElapsedMs - SystemClock.elapsedRealtime();
            if (rem > 0L) {
                long mins = Math.max(1L, (rem + 59_999L) / 60_000L);
                return "Hẹn giờ: còn " + mins + " phút";
            }
        }
        return "";
    }

    private static void showSpeedDialog(final Activity a, final SharedPreferences prefs,
                                        final float[] speeds, final int[] speedIdx, final Runnable onChanged) {
        String[] labels = new String[speeds.length];
        for (int i = 0; i < speeds.length; i++) {
            labels[i] = String.format(Locale.US, "%.2f", speeds[i]).replace('.', ',') + " lần"
                    + (i == speedIdx[0] ? " (đang chọn)" : "");
        }
        new AlertDialog.Builder(a)
                .setTitle("Chọn tốc độ phát")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        speedIdx[0] = which;
                        currentSpeed = speeds[which];
                        prefs.edit().putInt("audio_speed", which).apply();
                        MediaPlayer p = player;
                        if (p != null && audioPrepared && Build.VERSION.SDK_INT >= 23) {
                            try {
                                boolean was = p.isPlaying();
                                p.setPlaybackParams(p.getPlaybackParams().setSpeed(speeds[which]));
                                if (!was) p.pause();
                                updateMediaSessionState();
                            } catch (Exception e) {
                                FileActivity.say(a, "Không đổi được tốc độ phát của tệp này");
                                return;
                            }
                        }
                        onChanged.run();
                        FileActivity.say(a, "Tốc độ " + String.format(Locale.US, "%.2f", speeds[which]).replace('.', ',') + " lần");
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private static void ensureMediaSession(final Activity a, final List<File> playlist,
                                           final int[] idx, final int[] pendingSeekMs, final Runnable[] load,
                                           final Runnable onChanged, final TextView timeView) {
        if (Build.VERSION.SDK_INT < 21) return;
        try {
            if (mediaSession == null) {
                mediaSession = new MediaSession(a.getApplicationContext(), "MeridianFileAudio");
            }
            mediaSession.setCallback(new MediaSession.Callback() {
                private boolean active() {
                    return activeRefreshUi == onChanged && player != null;
                }

                private void refresh() {
                    updateMediaSessionState();
                    onChanged.run();
                    if (audioStateListener != null) audioStateListener.run();
                }

                @Override public void onPlay() {
                    if (!active()) return;
                    if (!audioPrepared) {
                        pauseWhenPrepared = false;
                        return;
                    }
                    if (!player.isPlaying()) {
                        player.start();
                        refresh();
                    }
                }

                @Override public void onPause() {
                    if (!active()) return;
                    if (!audioPrepared) {
                        pauseWhenPrepared = true;
                        return;
                    }
                    if (player.isPlaying()) {
                        player.pause();
                        refresh();
                    }
                }

                @Override public void onStop() {
                    if (active()) stopAudio();
                }

                @Override public void onSkipToNext() {
                    if (active() && idx[0] < playlist.size() - 1) {
                        pendingSeekMs[0] = -1;
                        idx[0]++;
                        load[0].run();
                    }
                }

                @Override public void onSkipToPrevious() {
                    if (active() && idx[0] > 0) {
                        pendingSeekMs[0] = -1;
                        idx[0]--;
                        load[0].run();
                    }
                }

                @Override public void onFastForward() {
                    if (active()) seekBy(10000, timeView);
                }

                @Override public void onRewind() {
                    if (active()) seekBy(-10000, timeView);
                }

                @Override public void onSeekTo(final long pos) {
                    if (!active() || !audioPrepared) return;
                    try {
                        player.seekTo((int) Math.max(0L, Math.min(pos, player.getDuration())));
                        updateMediaSessionState();
                    } catch (Exception ignored) {}
                }
            }, main);
            mediaSession.setActive(true);
        } catch (Throwable ignored) {
        }
    }

    private static void updateMediaSessionMetadata(File file, int durationMs) {
        if (Build.VERSION.SDK_INT < 21 || mediaSession == null || file == null) return;
        try {
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, file.getName())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Quản lý tệp Meridian");
            if (durationMs > 0) mb.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs);
            mediaSession.setMetadata(mb.build());
        } catch (Throwable ignored) {}
    }

    private static void updateMediaSessionState() {
        if (Build.VERSION.SDK_INT < 21 || mediaSession == null) return;
        try {
            MediaPlayer p = player;
            int state = isAudioPlaying() ? PlaybackState.STATE_PLAYING
                    : (p == null ? PlaybackState.STATE_STOPPED : audioPrepared ? PlaybackState.STATE_PAUSED : PlaybackState.STATE_BUFFERING);
            long pos = p != null && audioPrepared ? p.getCurrentPosition() : 0L;
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND
                    | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP;
            mediaSession.setPlaybackState(new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(state, pos, state == PlaybackState.STATE_PLAYING ? currentSpeed : 0f)
                    .build());
        } catch (Throwable ignored) {}
    }

    private static void seekBy(int ms, TextView time) {
        MediaPlayer p = player;
        if (p == null || !audioPrepared) return;
        int to = Math.max(0, Math.min(p.getDuration() - 500, p.getCurrentPosition() + ms));
        p.seekTo(to);
        updateMediaSessionState();
        FileActivity.say(time.getContext(), Fm.duration(to));
    }

    static void stopAudio() {
        stopAudioInternal(true);
    }

    private static void stopAudioInternal(boolean releaseSession) {
        if (releaseSession) clearSleepTimer();
        if (activeTick != null && main != null) main.removeCallbacks(activeTick);
        activeTick = null;
        MediaPlayer p = player;
        if (p != null && audioPrepared && currentAudioFile != null && activeAudioContext != null) {
            try {
                int pos = p.getCurrentPosition(), dur = p.getDuration();
                SharedPreferences.Editor e = activeAudioContext.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE).edit();
                String key = "pos_" + currentAudioFile.getAbsolutePath();
                if (pos <= 5000 || (dur > 0 && pos >= (long) dur * 98 / 100)) e.remove(key);
                else e.putInt(key, pos);
                e.apply();
            } catch (Exception ignored) {}
        }
        player = null;
        audioPrepared = false;
        if (p != null) {
            try {
                p.stop();
            } catch (Exception ignored) {
            }
            p.release();
        }
        if (releaseSession) {
            currentAudioFile = null;
            currentPlaylist = null;
            activeRefreshUi = null;
            activeAudioContext = null;
            restoreAudioDialog = null;
            AlertDialog old = activeAudioDialog;
            activeAudioDialog = null;
            if (old != null && old.isShowing()) old.dismiss();
            if (Build.VERSION.SDK_INT >= 21 && mediaSession != null) {
                try {
                    mediaSession.setActive(false);
                    mediaSession.release();
                } catch (Throwable ignored) {}
                mediaSession = null;
            }
            if (audioStateListener != null && main != null) main.post(audioStateListener);
            AudioManager am = audioMgr;
            audioMgr = null;
            if (am != null) {
                try {
                    am.abandonAudioFocus(focusListener);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static Button btn(Activity a, String t) {
        Button b = new Button(a);
        b.setText(t);
        b.setAllCaps(false);
        return b;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }
}
