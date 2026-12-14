package com.audiobook.blind;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.View;

import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Điểm vào chính cho ứng dụng Đọc Báo trên Cửa hàng Meridian (.mpk).
 */
public final class DocBaoPlugin implements PluginAppHost {
    @Override
    public View onCreateView(Activity host, Bundle state) {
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
            NewsService.command(context, NewsService.TOGGLE);
            return null;
        }
    }

    public static final class NextStory implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            NewsService.command(context, NewsService.NEXT);
            return null;
        }
    }

    public static final class PrevStory implements PluginCommandHost {
        @Override
        public String execute(Context context, String focused, String clipboard) {
            NewsService.command(context, NewsService.PREV);
            return null;
        }
    }
}
