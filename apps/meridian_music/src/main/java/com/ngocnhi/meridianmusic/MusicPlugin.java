package com.ngocnhi.meridianmusic;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Điểm vào chính và bộ 18 lệnh nhanh cho ứng dụng Meridian Music trên Kho ứng dụng Meridian (.mpk).
 */
public final class MusicPlugin implements PluginAppHost {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @Override
    public View onCreateView(Activity host, Bundle state) {
        if (!ReaderAccess.allow(host)) {
            host.finish();
            return new View(host);
        }
        Bundle extras = host.getIntent() != null ? host.getIntent().getExtras() : null;
        PluginHostBridge.launchProxyActivity(
                host, MusicHost.PLUGIN_ID, MusicActivity.class.getName(), extras, false);
        host.finish();
        return new View(host);
    }

    public static final class TogglePlayback implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            MusicService.sendAction(context, MusicService.ACT_TOGGLE);
            return null;
        }
    }

    public static final class NextTrack implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            MusicService.sendAction(context, MusicService.ACT_NEXT);
            return null;
        }
    }

    public static final class PrevTrack implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            MusicService.sendAction(context, MusicService.ACT_PREV);
            return null;
        }
    }

    public static final class StopPlayback implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            MusicService.sendAction(context, MusicService.ACT_STOP);
            return null;
        }
    }

    public static final class SeekForward implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            MAIN.post(() -> {
                m.seekBy(m.seekStep());
                PluginHostBridge.speak(context, Mm.spoken(m.position()), true);
            });
            return null;
        }
    }

    public static final class SeekBackward implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            MAIN.post(() -> {
                m.seekBy(-m.seekStep());
                PluginHostBridge.speak(context, Mm.spoken(m.position()), true);
            });
            return null;
        }
    }

    public static final class AnnounceNowPlaying implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            MAIN.post(m::announceNowPlaying);
            return null;
        }
    }

    public static final class QuickBookmark implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            MAIN.post(m::quickBookmark);
            return null;
        }
    }

    public static final class NextBookmark implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            MAIN.post(() -> m.jumpBookmark(1));
            return null;
        }
    }

    public static final class PrevBookmark implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            MAIN.post(() -> m.jumpBookmark(-1));
            return null;
        }
    }

    public static final class SpeedUp implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null) return "Meridian Music chưa chạy";
            MAIN.post(() -> {
                m.setSpeed(m.speed + 0.1f);
                PluginHostBridge.speak(context, "Tốc độ " + m.speed, true);
            });
            return null;
        }
    }

    public static final class SpeedDown implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null) return "Meridian Music chưa chạy";
            MAIN.post(() -> {
                m.setSpeed(m.speed - 0.1f);
                PluginHostBridge.speak(context, "Tốc độ " + m.speed, true);
            });
            return null;
        }
    }

    public static final class SpeedReset implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null) return "Meridian Music chưa chạy";
            MAIN.post(() -> {
                m.setSpeed(1f);
                PluginHostBridge.speak(context, "Tốc độ bình thường 1 chấm 0", true);
            });
            return null;
        }
    }

    public static final class ToggleFavorite implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            String p = m.current();
            boolean nowFav = Mm.toggleFav(context, p);
            return nowFav ? "Đã thêm vào Yêu thích" : "Đã bỏ khỏi Yêu thích";
        }
    }

    public static final class NextFolder implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null) return "Meridian Music chưa chạy";
            MAIN.post(() -> m.nextFolder(1, m.playing));
            return null;
        }
    }

    public static final class PrevFolder implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null) return "Meridian Music chưa chạy";
            MAIN.post(() -> m.nextFolder(-1, m.playing));
            return null;
        }
    }

    public static final class ToggleSleep30 implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null) return "Meridian Music chưa chạy";
            if (m.sleepAt > 0 || m.sleepEndOfTrack || m.sleepTracksLeft > 0 || m.sleepEndOfFolder) {
                MAIN.post(() -> m.sleepIn(0));
                return "Đã hủy hẹn giờ tắt nhạc";
            }
            MAIN.post(() -> m.sleepIn(30));
            return "Đã hẹn tắt nhạc sau 30 phút";
        }
    }

    public static final class CycleOutput implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            String msg = PluginHostBridge.cycleAudioOutput(context);
            return (msg != null && !msg.isEmpty()) ? msg : "Đã chuyển đầu ra âm thanh";
        }
    }

    public static final class OpenLyrics implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            final MusicService m = MusicService.inst;
            if (m == null || m.current() == null) return "Hiện chưa có bài nhạc nào đang phát";
            String cur = m.current();
            String raw = null;
            if (!cur.startsWith("content:")) {
                int dot = cur.lastIndexOf('.');
                if (dot > 0) {
                    java.io.File lrc = new java.io.File(cur.substring(0, dot) + ".lrc");
                    if (lrc.isFile() && lrc.length() > 0 && lrc.length() < 512 * 1024) {
                        try {
                            java.io.FileInputStream fis = new java.io.FileInputStream(lrc);
                            byte[] buf = new byte[(int) lrc.length()];
                            int n = fis.read(buf);
                            fis.close();
                            if (n > 0) raw = new String(buf, 0, n, "UTF-8").trim();
                        } catch (Throwable ignored) {}
                    }
                }
                if (raw == null || raw.isEmpty()) {
                    MmTag.Meta tag = MmTag.read(new java.io.File(cur));
                    if (tag != null && tag.lyrics != null && !tag.lyrics.trim().isEmpty()) {
                        raw = tag.lyrics.trim();
                    }
                }
            }
            if (raw == null || raw.isEmpty()) {
                return "Bài này chưa có lời bài hát cục bộ hoặc trong thẻ nhạc";
            }
            Bundle extras = new Bundle();
            extras.putString("lyrics.ext_title", m.title != null && !m.title.isEmpty() ? m.title : Mm.nameOf(cur));
            extras.putString("lyrics.ext_artist", m.artist != null ? m.artist : "");
            extras.putString("lyrics.ext_author", "");
            extras.putString("lyrics.ext_raw", raw);
            extras.putString("lyrics.ext_audio_path", cur);
            extras.putLong("lyrics.ext_duration_ms", Math.max(0L, m.duration()));
            boolean ok = PluginHostBridge.launchProxyActivity(
                    context, "meridian_lyrics", "com.loibaihat.LyricsPlugin$Screen", extras, false);
            return ok ? null : "Chưa cài hoặc chưa mở được Nhắc lời Meridian";
        }
    }
}
