package com.audiobook.blind;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.View;

import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.util.List;

/**
 * Điểm vào chính cho ứng dụng Đọc Báo trên Cửa hàng Meridian (.mpk).
 */
public final class DocBaoPlugin implements PluginAppHost {
    @Override
    public View onCreateView(Activity host, Bundle state) {
        if (!ReaderAccess.allow(host)) { host.finish(); return new View(host); }
        DocBaoHost.ensureBootReceiverRegistered(host);
        Bundle extras = host.getIntent() != null ? host.getIntent().getExtras() : null;
        if (extras == null) extras = new Bundle();
        extras.putString(DocBaoHost.EXTRA_SCREEN, DocBaoActivity.class.getName());
        PluginHostBridge.launchProxyActivity(
                host, DocBaoHost.PLUGIN_ID, DocBaoRouterActivity.class.getName(), extras, false);
        host.finish();
        return new View(host);
    }

    public static final class TogglePlayback implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            NewsService.command(context, NewsService.TOGGLE);
            return null;
        }
    }

    public static final class NextStory implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            NewsService.command(context, NewsService.NEXT);
            return null;
        }
    }

    public static final class PrevStory implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            NewsService.command(context, NewsService.PREV);
            return null;
        }
    }

    public static final class PlayLatestBulletin implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            List<Daily.Bulletin> all = Daily.list(context);
            if (all.isEmpty()) {
                return "Chưa có bản tin tổng hợp nào.";
            }
            Daily.Bulletin latest = all.get(0);
            NewsService.start(context, Daily.program(context, latest));
            return "Đang phát " + latest.title;
        }
    }

    public static final class ReadHotNews implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            List<Hot.Entry> hot = Hot.entries(context);
            if (hot.isEmpty()) {
                return "Hiện chưa có tin nóng mới.";
            }
            Hot.Entry latest = hot.get(hot.size() - 1);
            if (latest == null || latest.story == null) return "Hiện chưa có tin nóng mới.";
            return "Tin nóng mới nhất: " + latest.story.title + " (" + latest.story.source + ").";
        }
    }

    public static final class OpenLawSearch implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            Bundle extras = new Bundle();
            extras.putString(DocBaoHost.EXTRA_SCREEN, UtilityChrome.target(UtilityChrome.LAW).getName());
            PluginHostBridge.launchProxyActivity(
                    context, DocBaoHost.PLUGIN_ID, DocBaoRouterActivity.class.getName(), extras, false);
            return null;
        }
    }

    public static final class OpenFootballScores implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
            Bundle extras = new Bundle();
            extras.putString(DocBaoHost.EXTRA_SCREEN, UtilityChrome.target(UtilityChrome.FOOTBALL).getName());
            PluginHostBridge.launchProxyActivity(
                    context, DocBaoHost.PLUGIN_ID, DocBaoRouterActivity.class.getName(), extras, false);
            return null;
        }
    }
}
