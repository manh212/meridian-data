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
import android.media.MediaPlayer;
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
    private static final AudioManager.OnAudioFocusChangeListener focusListener = new AudioManager.OnAudioFocusChangeListener() {
        public void onAudioFocusChange(int change) {
            MediaPlayer p = player;
            if (p == null) return;
            try {
                if ((change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) && p.isPlaying()) {
                    p.pause();
                    if (audioStateListener != null && main != null) main.post(audioStateListener);
                }
            } catch (Exception ignored) {
            }
        }
    };
    private static File currentAudioFile;
    private static List<File> currentPlaylist;
    private static int currentTrackIndex;
    static Runnable audioStateListener;

    static boolean isAudioActive() { return player != null; }
    static boolean isAudioPlaying() {
        try { return player != null && player.isPlaying(); } catch (Exception e) { return false; }
    }
    static String currentAudioTitle() { return currentAudioFile != null ? currentAudioFile.getName() : ""; }
    static void toggleAudioPause() {
        MediaPlayer p = player;
        if (p == null) return;
        try {
            if (p.isPlaying()) p.pause(); else p.start();
            if (audioStateListener != null && main != null) main.post(audioStateListener);
        } catch (Exception ignored) {}
    }
    static void reopenAudioPlayer(Activity a) {
        if (currentPlaylist != null && !currentPlaylist.isEmpty()) {
            showAudio(a, currentPlaylist, currentTrackIndex);
        }
    }

    /** Trả về vị trí phát dở đã lưu (ms) cho tệp âm thanh, hoặc 0 nếu chưa có. */
    public static int savedAudioPositionMs(Context ctx, File f) {
        if (ctx == null || f == null) return 0;
        return Math.max(0, ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE)
                .getInt("pos_" + f.getAbsolutePath(), 0));
    }

    /** Xóa vị trí phát dở đã lưu để phát lại từ đầu. */
    public static void clearAudioPosition(Context ctx, File f) {
        if (ctx == null || f == null) return;
        ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE)
                .edit().remove("pos_" + f.getAbsolutePath()).apply();
    }

    /** Nhãn ngắn thông báo vị trí đang nghe dở khi vuốt qua tệp âm thanh dài. */
    public static String savedAudioPositionLabel(Context ctx, File f) {
        if (ctx == null || f == null || !Fm.CAT_AUDIO.equals(Fm.category(f))) return null;
        int ms = savedAudioPositionMs(ctx, f);
        if (ms <= 5000) return null;
        return "đang nghe dở " + Fm.duration(ms);
    }

    static void showAudio(final Activity a, final List<File> playlist, final int startIndex) {
        final SharedPreferences prefs = a.getSharedPreferences(Fm.PREFS, Activity.MODE_PRIVATE);
        final int[] idx = {startIndex};
        final float[] speeds = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        final int[] speedIdx = {Math.max(0, Math.min(speeds.length - 1, prefs.getInt("audio_speed", 1)))};
        final boolean[] chain = {prefs.getBoolean("audio_chain", true)};

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 24, 40, 24);
        final TextView name = new TextView(a);
        name.setTextSize(18);
        final TextView time = new TextView(a);
        time.setTextSize(16);
        final SeekBar seek = new SeekBar(a);
        seek.setMax(1000);
        LinearLayout row1 = new LinearLayout(a), row2 = new LinearLayout(a);
        final Button back = btn(a, "Lùi 10 giây"), play = btn(a, "Tạm dừng"), fwd = btn(a, "Tới 10 giây");
        final Button prev = btn(a, "Bài trước"), next = btn(a, "Bài sau"), speed = btn(a, "");
        final Button chainBtn = btn(a, "");
        final Button restartBtn = btn(a, "Phát lại từ đầu");
        final Button routeBtn = btn(a, "Chuyển loa / tai nghe");
        row1.addView(back, wrap());
        row1.addView(play, wrap());
        row1.addView(fwd, wrap());
        row2.addView(prev, wrap());
        row2.addView(next, wrap());
        row2.addView(speed, wrap());
        box.addView(name);
        box.addView(time);
        box.addView(seek);
        box.addView(row1);
        box.addView(row2);
        box.addView(restartBtn);
        box.addView(chainBtn);
        box.addView(routeBtn);

        final boolean[] minimize = {false};
        final AlertDialog d = new AlertDialog.Builder(a).setTitle("Trình phát âm thanh").setView(box)
                .setPositiveButton("Thu gọn", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int w) { minimize[0] = true; }
                })
                .setNegativeButton("Đóng", null).create();

        final Runnable[] load = new Runnable[1];
        final Runnable tick = new Runnable() {
            public void run() {
                MediaPlayer p = player;
                if (p == null) return;
                try {
                    int pos = p.getCurrentPosition(), dur = p.getDuration();
                    if (d.isShowing()) {
                        time.setText(Fm.clock(pos) + " / " + Fm.clock(dur));
                        if (dur > 0) seek.setProgress((int) (pos * 1000L / dur));
                        seek.setContentDescription("Vị trí " + Fm.duration(pos) + " trên " + Fm.duration(dur));
                    }
                    String key = "pos_" + playlist.get(idx[0]).getAbsolutePath();
                    if (dur > 0 && pos >= (long) dur * 98 / 100) {
                        prefs.edit().remove(key).apply();
                    } else if (pos > 5000) {
                        prefs.edit().putInt(key, pos).apply();
                    }
                } catch (Exception ignored) {
                }
                main.postDelayed(this, 1000);
            }
        };
        final Runnable updateButtons = new Runnable() {
            public void run() {
                speed.setText("Tốc độ " + String.format(Locale.US, "%.2f", speeds[speedIdx[0]]).replace('.', ',') + " lần");
                chainBtn.setText(chain[0] ? "Phát nối tiếp cả thư mục: đang bật" : "Phát nối tiếp cả thư mục: đang tắt");
                MediaPlayer p = player;
                play.setText(p != null && p.isPlaying() ? "Tạm dừng" : "Phát");
            }
        };
        load[0] = new Runnable() {
            public void run() {
                stopAudio();
                final File f = playlist.get(idx[0]);
                currentAudioFile = f;
                currentPlaylist = playlist;
                currentTrackIndex = idx[0];
                name.setText((idx[0] + 1) + " trên " + playlist.size() + ": " + f.getName());
                try {
                    final MediaPlayer p = new MediaPlayer();
                    player = p;
                    p.setDataSource(f.getAbsolutePath());
                    p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                        public void onPrepared(MediaPlayer mp) {
                            if (player != mp) {
                                try { mp.release(); } catch (Exception ignored) {}
                                return;
                            }
                            try {
                                int saved = prefs.getInt("pos_" + f.getAbsolutePath(), 0);
                                int resumePos = 0;
                                if (saved > 5000 && saved < mp.getDuration() - 5000) {
                                    resumePos = Math.max(0, saved - 3000);
                                    mp.seekTo(resumePos);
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
                                mp.start();
                                if (audioStateListener != null && main != null) main.post(audioStateListener);
                                FileActivity.say(a, "Đang phát " + f.getName() + (resumePos > 0 ? ", tiếp từ " + Fm.duration(resumePos) : ""));
                                updateButtons.run();
                                main.removeCallbacks(tick);
                                main.post(tick);
                            } catch (Exception e) {
                                FileActivity.say(a, "Không phát được " + f.getName());
                            }
                        }
                    });
                    p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                        public boolean onError(MediaPlayer mp, int what, int extra) {
                            if (player == mp) stopAudio();
                            FileActivity.say(a, "Không phát được " + f.getName());
                            updateButtons.run();
                            return true;
                        }
                    });
                    p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        public void onCompletion(MediaPlayer mp) {
                            prefs.edit().remove("pos_" + f.getAbsolutePath()).apply();
                            if (chain[0] && idx[0] < playlist.size() - 1) {
                                idx[0]++;
                                load[0].run();
                            } else {
                                updateButtons.run();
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

        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                MediaPlayer p = player;
                if (p == null) {
                    load[0].run();
                    return;
                }
                if (p.isPlaying()) p.pause();
                else p.start();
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
                    idx[0]--;
                    load[0].run();
                } else FileActivity.say(a, "Đây là bài đầu tiên");
            }
        });
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (idx[0] < playlist.size() - 1) {
                    idx[0]++;
                    load[0].run();
                } else FileActivity.say(a, "Đây là bài cuối cùng");
            }
        });
        speed.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                speedIdx[0] = (speedIdx[0] + 1) % speeds.length;
                prefs.edit().putInt("audio_speed", speedIdx[0]).apply();
                MediaPlayer p = player;
                if (p != null && Build.VERSION.SDK_INT >= 23) {
                    try {
                        boolean was = p.isPlaying();
                        p.setPlaybackParams(p.getPlaybackParams().setSpeed(speeds[speedIdx[0]]));
                        if (!was) p.pause();
                    } catch (Exception ignored) {
                    }
                }
                updateButtons.run();
                FileActivity.say(a, speed.getText().toString());
            }
        });
        restartBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                File curAudio = playlist.get(idx[0]);
                clearAudioPosition(a, curAudio);
                MediaPlayer p = player;
                if (p != null) {
                    try {
                        p.seekTo(0);
                        if (!p.isPlaying()) p.start();
                        updateButtons.run();
                        FileActivity.say(a, "Đã phát lại từ đầu");
                    } catch (Exception ignored) {
                    }
                } else {
                    load[0].run();
                }
            }
        });
        routeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    String out = PluginHostBridge.cycleAudioOutput(a);
                    if (out != null && !out.isEmpty()) FileActivity.say(a, out);
                } catch (Throwable ignored) {
                }
            }
        });
        chainBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                chain[0] = !chain[0];
                prefs.edit().putBoolean("audio_chain", chain[0]).apply();
                updateButtons.run();
                FileActivity.say(a, chainBtn.getText().toString());
            }
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                MediaPlayer p = player;
                if (fromUser && p != null) p.seekTo((int) ((long) p.getDuration() * v / 1000));
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface x) {
                if (!minimize[0]) {
                    main.removeCallbacks(tick);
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
        load[0].run();
    }

    private static void seekBy(int ms, TextView time) {
        MediaPlayer p = player;
        if (p == null) return;
        int to = Math.max(0, Math.min(p.getDuration() - 500, p.getCurrentPosition() + ms));
        p.seekTo(to);
        FileActivity.say(time.getContext(), Fm.duration(to));
    }

    static void stopAudio() {
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try {
                p.stop();
            } catch (Exception ignored) {
            }
            p.release();
        }
        currentAudioFile = null;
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
