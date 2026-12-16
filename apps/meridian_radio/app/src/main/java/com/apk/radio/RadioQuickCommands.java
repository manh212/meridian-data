package com.apk.radio;

import android.content.Context;
import android.net.Uri;
import androidx.annotation.Keep;
import com.apk.radio.core.ChannelCatalog;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

/**
 * 22 lệnh nhanh của Radio & Tivi Meridian hiển thị trong Danh sách lệnh Meridian
 * (gắn được vào cử chỉ, phím tắt, lệnh giọng nói và Menu Meridian).
 */
@Keep
public final class RadioQuickCommands implements PluginCommandHost {

    private static void playSafely(Context context, RadioEngine engine, ChannelCatalog.Channel channel) {
        if (engine.hasListening() && engine.listening().recording()) {
            engine.detachListeningRecordingToBackground();
        }
        engine.play(engine.ordered(channel), 0);
        RecentChannels.record(context, channel);
    }

    @Override
    public String execute(Context context, String focusedText, String clipboardText) {
        if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
        RadioHost.openMainScreen(context, 0);
        return "Đang mở tab Radio";
    }

    @Keep
    public static final class OpenTv implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioHost.openMainScreen(context, 1);
            return "Đang mở tab Truyền hình";
        }
    }

    @Keep
    public static final class PlayPause implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            if (engine.hasListening()) {
                RadioSession s = engine.listening();
                String name = s.channel == null ? "Radio" : s.channel.name;
                if (s.isPaused()) {
                    engine.resumeListening();
                    return "Tiếp tục phát " + name;
                }
                engine.pauseListening();
                return "Đã tạm dừng " + name;
            }
            List<ChannelCatalog.Channel> recent = RecentChannels.load(context);
            if (!recent.isEmpty()) {
                ChannelCatalog.Channel last = recent.get(0);
                playSafely(context, engine, last);
                return "Đang phát " + last.name;
            }
            List<ChannelCatalog.Channel> favs = Favorites.load(context);
            if (!favs.isEmpty()) {
                ChannelCatalog.Channel first = favs.get(0);
                playSafely(context, engine, first);
                return "Đang phát " + first.name;
            }
            RadioHost.openMainScreen(context);
            return "Đang mở Radio và Truyền hình Meridian để chọn kênh";
        }
    }

    @Keep
    public static final class StopRadio implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            RadioEngine engine = RadioEngine.peek();
            if (engine == null || !engine.active()) return null;
            engine.stopAll();
            return "Đã dừng phát";
        }
    }

    @Keep
    public static final class PlayRecent implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            List<ChannelCatalog.Channel> recent = RecentChannels.load(context);
            if (recent.isEmpty()) {
                return "Chưa có kênh nghe gần đây nào";
            }
            RadioEngine engine = RadioEngine.get(context);
            ChannelCatalog.Channel target = recent.get(0);
            if (engine.hasListening() && engine.listening().channel != null && recent.size() > 1
                    && recent.get(0).key.equals(engine.listening().channel.key)) {
                target = recent.get(1);
            }
            playSafely(context, engine, target);
            return "Đang phát kênh gần đây: " + target.name;
        }
    }

    @Keep
    public static final class NextFavorite implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            List<ChannelCatalog.Channel> favs = Favorites.load(context);
            if (favs.isEmpty()) {
                return "Chưa có kênh yêu thích nào";
            }
            RadioEngine engine = RadioEngine.get(context);
            int nextIndex = 0;
            if (engine.hasListening() && engine.listening().channel != null) {
                String currentKey = engine.listening().channel.key;
                for (int i = 0; i < favs.size(); i++) {
                    if (favs.get(i).key.equals(currentKey)) {
                        nextIndex = (i + 1) % favs.size();
                        break;
                    }
                }
            }
            ChannelCatalog.Channel next = favs.get(nextIndex);
            playSafely(context, engine, next);
            return "Đang phát " + next.name;
        }
    }

    @Keep
    public static final class PreviousFavorite implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            List<ChannelCatalog.Channel> favs = Favorites.load(context);
            if (favs.isEmpty()) {
                return "Chưa có kênh yêu thích nào";
            }
            RadioEngine engine = RadioEngine.get(context);
            int prevIndex = favs.size() - 1;
            if (engine.hasListening() && engine.listening().channel != null) {
                String currentKey = engine.listening().channel.key;
                for (int i = 0; i < favs.size(); i++) {
                    if (favs.get(i).key.equals(currentKey)) {
                        prevIndex = (i - 1 + favs.size()) % favs.size();
                        break;
                    }
                }
            }
            ChannelCatalog.Channel prev = favs.get(prevIndex);
            playSafely(context, engine, prev);
            return "Đang phát " + prev.name;
        }
    }

    @Keep
    public static final class SwitchSource implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            if (!engine.hasListening() || engine.listening().channel == null) {
                return "Chưa có kênh nào đang phát để đổi nguồn";
            }
            RadioSession s = engine.listening();
            int count = s.sourceCount();
            if (count <= 1) {
                return s.channel.name + " chỉ có 1 nguồn phát";
            }
            int nextIdx = (s.index + 1) % count;
            engine.switchListeningSource(nextIdx);
            return "Đã chuyển sang nguồn " + (nextIdx + 1) + " trên " + count + " của " + s.channel.name;
        }
    }

    @Keep
    public static final class VolumeUp implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            float next = Math.min(1.0f, engine.getTargetVolume() + 0.1f);
            engine.setTargetVolume(next);
            return "Âm lượng ứng dụng " + Math.round(next * 100) + " phần trăm";
        }
    }

    @Keep
    public static final class VolumeDown implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            float next = Math.max(0.05f, engine.getTargetVolume() - 0.1f);
            engine.setTargetVolume(next);
            return "Âm lượng ứng dụng " + Math.round(next * 100) + " phần trăm";
        }
    }

    @Keep
    public static final class SeekBackward implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            if (!engine.hasListening()) {
                return "Hiện chưa có nội dung nào đang phát";
            }
            RadioSession s = engine.listening();
            if (!s.isReplay()) {
                return "Kênh phát trực tiếp không hỗ trợ tua";
            }
            engine.seekListeningBy(-30_000L);
            return "Đã tua lùi 30 giây";
        }
    }

    @Keep
    public static final class SeekForward implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            if (!engine.hasListening()) {
                return "Hiện chưa có nội dung nào đang phát";
            }
            RadioSession s = engine.listening();
            if (!s.isReplay()) {
                return "Kênh phát trực tiếp không hỗ trợ tua";
            }
            engine.seekListeningBy(30_000L);
            return "Đã tua tới 30 giây";
        }
    }

    @Keep
    public static final class ToggleFavorite implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            if (!engine.hasListening() || engine.listening().channel == null) {
                return "Chưa có kênh nào đang phát để đánh dấu yêu thích";
            }
            ChannelCatalog.Channel ch = engine.listening().channel;
            if (engine.listening().isReplay()) {
                return "Bản nghe lại không hỗ trợ lưu vào kênh yêu thích";
            }
            boolean added = Favorites.toggle(context, ch);
            return added ? ("Đã thêm " + ch.name + " vào yêu thích")
                    : ("Đã bỏ " + ch.name + " khỏi yêu thích");
        }
    }

    @Keep
    public static final class ToggleRecord implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.get(context);
            if (!engine.hasListening()) {
                return "Chưa có kênh nào đang phát để ghi âm";
            }
            boolean wasRecording = engine.listening().recording();
            engine.toggleRecording();
            return wasRecording ? "Đang dừng và lưu bản ghi âm" : "Đã bắt đầu ghi âm kênh đang phát";
        }
    }

    @Keep
    public static final class StopAllRecordings implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            RadioEngine engine = RadioEngine.get(context);
            int count = engine.backgroundRecordingCount();
            boolean listeningRec = engine.hasListening() && engine.listening().recording();
            if (count == 0 && !listeningRec) {
                return "Hiện không có bản ghi âm nào đang chạy";
            }
            if (listeningRec) {
                engine.toggleRecording();
            }
            if (count > 0) {
                engine.stopAllBackgroundRecordings();
            }
            return "Đã dừng và lưu tất cả ghi âm";
        }
    }

    @Keep
    public static final class PlayLatestRecording implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            List<Recordings.Item> items = Recordings.list(context);
            if (items.isEmpty()) {
                return "Chưa có bản ghi âm nào trên máy";
            }
            Recordings.Item latest = items.get(0);
            Uri uri = Recordings.shareUri(context, latest);
            if (uri == null) {
                return "Không mở được bản ghi âm " + latest.name;
            }
            List<ChannelCatalog.Source> srcs = Collections.singletonList(
                    new ChannelCatalog.Source(uri.toString(), "Bản ghi âm", new HashMap<>(), ""));
            ChannelCatalog.Channel ch = new ChannelCatalog.Channel(
                    RadioSession.REPLAY + "rec:" + latest.name.hashCode(),
                    latest.name, true, "Bản ghi âm", srcs, "", Collections.emptyList(), "replay");
            RadioEngine engine = RadioEngine.get(context);
            if (engine.hasListening() && engine.listening().recording()) {
                engine.detachListeningRecordingToBackground();
            }
            engine.play(ch, 0);
            return "Đang phát bản ghi âm gần nhất: " + latest.name;
        }
    }

    @Keep
    public static final class SleepTimer30 implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine.get(context).setSleepTimer(30L * 60_000L);
            return "Đã đặt hẹn giờ tắt sau 30 phút";
        }
    }

    @Keep
    public static final class SleepTimer60 implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine.get(context).setSleepTimer(60L * 60_000L);
            return "Đã đặt hẹn giờ tắt sau 60 phút";
        }
    }

    @Keep
    public static final class CancelSleepTimer implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            RadioEngine engine = RadioEngine.get(context);
            if (engine.sleepTimerRemainingMs() <= 0) {
                return "Hiện không có hẹn giờ tắt nào đang bật";
            }
            engine.cancelSleepTimer();
            return "Đã hủy hẹn giờ tắt";
        }
    }

    @Keep
    public static final class AnnounceSleepTimer implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            long rem = RadioEngine.get(context).sleepTimerRemainingMs();
            if (rem <= 0) {
                return "Hiện chưa bật hẹn giờ tắt";
            }
            long mins = (rem + 59_999L) / 60_000L;
            return "Hẹn giờ tắt còn khoảng " + mins + " phút";
        }
    }

    @Keep
    public static final class AnnounceNowPlaying implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            RadioEngine engine = RadioEngine.peek();
            if (engine == null) return null;
            StringBuilder sb = new StringBuilder();
            if (!engine.hasListening()) {
                List<RecordPlans.Plan> plans = engine.runningPlans();
                if (!plans.isEmpty()) {
                    sb.append("Đang ghi âm theo lịch: ").append(plans.get(0).channel.name);
                }
            } else {
                RadioSession s = engine.listening();
                String name = s.channel == null ? "Radio" : s.channel.name;
                String state = s.recording()
                        ? "Đang ghi âm "
                        : (s.isPaused() ? "Đã tạm dừng " : "Đang phát ");
                sb.append(state).append(name);
            }
            int bg = engine.backgroundRecordingCount();
            if (bg > 0) {
                if (sb.length() > 0) sb.append(". ");
                sb.append("Đang ghi âm nền ").append(bg).append(" kênh");
            }
            long rem = engine.sleepTimerRemainingMs();
            if (rem > 0) {
                long mins = (rem + 59_999L) / 60_000L;
                if (sb.length() > 0) sb.append(". ");
                sb.append("Hẹn giờ tắt còn ").append(mins).append(" phút");
            }
            return sb.length() == 0 ? null : sb.toString();
        }
    }

    @Keep
    public static final class PlayFocusedChannel implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            String query = focusedText != null && !focusedText.trim().isEmpty()
                    ? focusedText.trim()
                    : (clipboardText == null ? "" : clipboardText.trim());
            if (query.isEmpty()) {
                return "Không có tên kênh ở mục đang trỏ hoặc bảng nhớ tạm";
            }
            String unavailableSuffix = ", chưa có nguồn phát";
            if (query.endsWith(unavailableSuffix)) query = query.substring(0, query.length() - unavailableSuffix.length());
            List<ChannelCatalog.Channel> pool = RadioAssistantTools.loadFullCatalog(context, false);
            ChannelCatalog.Channel found = RadioAssistantTools.matchInPool(pool, query, null);
            if (found == null) {
                return "Không tìm thấy kênh phù hợp với " + query;
            }
            if (found.sources.isEmpty()) return found.name + " chưa có nguồn phát.";
            playSafely(context, RadioEngine.get(context), found);
            return "Đang phát " + found.name;
        }
    }
}
