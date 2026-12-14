package com.audiobook.blind;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import com.google.android.accessibility.talkback.appstore.PluginServiceHost;

/**
 * Service điều phối duy nhất của Đọc Báo chạy trong PluginProxyService của Meridian.
 * Cho phép NewsService (phát báo), FootballFollowService (theo dõi trận đấu)
 * và DailyService (tổng hợp điểm tin/tin nóng) chạy song song mà không ghi đè lẫn nhau.
 */
public final class DocBaoServiceHost implements PluginServiceHost {
    private static volatile DocBaoServiceHost instance;
    private Service host;
    private Runnable unwatch;

    private NewsService newsService;
    private FootballFollowService footballService;
    private DailyService dailyService;

    private boolean newsActive;
    private boolean footballActive;
    private boolean dailyActive;

    private Notification newsNote;
    private Notification footballNote;
    private Notification dailyNote;

    static DocBaoServiceHost current() {
        return instance;
    }

    @Override
    public void onCreate(Service host) {
        this.host = host;
        instance = this;
        unwatch = ReaderAccess.watch(host, this::stopDisabled);
    }

    private void stopDisabled() {
        if (host == null) return;
        NewsService.clearPending();
        if (newsService != null) stopSubService(DocBaoHost.SVC_NEWS);
        if (footballService != null) stopSubService(DocBaoHost.SVC_FOOTBALL);
        if (dailyService != null) stopSubService(DocBaoHost.SVC_DAILY);
        if (host != null) host.stopSelf();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!ReaderAccess.enabled(host)) {
            stopDisabled();
            return Service.START_NOT_STICKY;
        }
        String mod = intent == null ? null : intent.getStringExtra(DocBaoHost.EXTRA_SERVICE);
        if (DocBaoHost.SVC_FOOTBALL.equals(mod)) {
            if ("stop".equals(intent.getAction())) {
                stopSubService(DocBaoHost.SVC_FOOTBALL);
                return Service.START_NOT_STICKY;
            }
            if (footballService == null) {
                footballService = new FootballFollowService();
                footballService.attachHost(host, this);
                footballService.onCreate();
            }
            footballActive = true;
            return footballService.onStartCommand(intent, flags, startId);
        }
        if (DocBaoHost.SVC_DAILY.equals(mod)) {
            if (dailyService == null) {
                dailyService = new DailyService();
                dailyService.attachHost(host, this);
                dailyService.onCreate();
            }
            dailyActive = true;
            return dailyService.onStartCommand(intent, flags, startId);
        }
        // Mặc định là NewsService (phát báo / mediaPlayback)
        if (newsService == null) {
            newsService = new NewsService();
            newsService.attachHost(host, this);
            newsService.onCreate();
        }
        newsActive = true;
        return newsService.onStartCommand(intent, flags, startId);
    }

    void promoteForeground(String module, int noteId, Notification notification) {
        if (host == null || notification == null) return;
        if (DocBaoHost.SVC_NEWS.equals(module)) {
            newsActive = true;
            newsNote = notification;
        } else if (DocBaoHost.SVC_FOOTBALL.equals(module)) {
            footballActive = true;
            footballNote = notification;
        } else if (DocBaoHost.SVC_DAILY.equals(module)) {
            dailyActive = true;
            dailyNote = notification;
        }
        int fgsTypes = combinedFgsTypes();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                host.startForeground(noteId, notification, fgsTypes);
            } else {
                host.startForeground(noteId, notification);
            }
        } catch (RuntimeException e) {
            throw e;
        }
        // Nếu có các thông báo khác cùng hoạt động, đảm bảo chúng vẫn hiển thị trên NotificationManager
        NotificationManager nm = host.getSystemService(NotificationManager.class);
        if (nm != null) {
            if (newsActive && newsNote != null && noteId != DocBaoHost.NOTE_NEWS) {
                try { nm.notify(DocBaoHost.NOTE_NEWS, newsNote); } catch (RuntimeException ignored) {}
            }
            if (footballActive && footballNote != null && noteId != DocBaoHost.NOTE_FOOTBALL) {
                try { nm.notify(DocBaoHost.NOTE_FOOTBALL, footballNote); } catch (RuntimeException ignored) {}
            }
            if (dailyActive && dailyNote != null && noteId != DocBaoHost.NOTE_DAILY) {
                try { nm.notify(DocBaoHost.NOTE_DAILY, dailyNote); } catch (RuntimeException ignored) {}
            }
        }
    }

    void stopSubService(String module) {
        if (host == null) return;
        NotificationManager nm = host.getSystemService(NotificationManager.class);
        if (DocBaoHost.SVC_NEWS.equals(module)) {
            newsActive = false;
            newsNote = null;
            if (newsService != null) {
                try { newsService.onDestroy(); } catch (Throwable ignored) {}
                newsService = null;
            }
            if (nm != null) try { nm.cancel(DocBaoHost.NOTE_NEWS); } catch (RuntimeException ignored) {}
        } else if (DocBaoHost.SVC_FOOTBALL.equals(module)) {
            footballActive = false;
            footballNote = null;
            if (footballService != null) {
                try { footballService.onDestroy(); } catch (Throwable ignored) {}
                footballService = null;
            }
            if (nm != null) try { nm.cancel(DocBaoHost.NOTE_FOOTBALL); } catch (RuntimeException ignored) {}
        } else if (DocBaoHost.SVC_DAILY.equals(module)) {
            dailyActive = false;
            dailyNote = null;
            if (dailyService != null) {
                try { dailyService.onDestroy(); } catch (Throwable ignored) {}
                dailyService = null;
            }
            if (nm != null) try { nm.cancel(DocBaoHost.NOTE_DAILY); } catch (RuntimeException ignored) {}
        }
        refreshOrStop();
    }

    private void refreshOrStop() {
        if (host == null) return;
        if (newsActive && newsNote != null) {
            promoteForeground(DocBaoHost.SVC_NEWS, DocBaoHost.NOTE_NEWS, newsNote);
        } else if (footballActive && footballNote != null) {
            promoteForeground(DocBaoHost.SVC_FOOTBALL, DocBaoHost.NOTE_FOOTBALL, footballNote);
        } else if (dailyActive && dailyNote != null) {
            promoteForeground(DocBaoHost.SVC_DAILY, DocBaoHost.NOTE_DAILY, dailyNote);
        } else if (!newsActive && !footballActive && !dailyActive) {
            try { host.stopForeground(true); } catch (Throwable ignored) {}
            host.stopSelf();
        }
    }

    private int combinedFgsTypes() {
        int types = 0;
        if (newsActive || footballActive) {
            types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
        }
        if (dailyActive) {
            types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
        }
        if (types == 0) {
            types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
        }
        return types;
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        if (dailyService != null) {
            dailyService.onTimeout(startId);
        }
        if (!newsActive && !footballActive && host != null) {
            host.stopSelf(startId);
        }
    }

    @Override
    public void onDestroy() {
        if (unwatch != null) { unwatch.run(); unwatch = null; }
        if (newsService != null) {
            try { newsService.onDestroy(); } catch (Throwable ignored) {}
            newsService = null;
        }
        if (footballService != null) {
            try { footballService.onDestroy(); } catch (Throwable ignored) {}
            footballService = null;
        }
        if (dailyService != null) {
            try { dailyService.onDestroy(); } catch (Throwable ignored) {}
            dailyService = null;
        }
        newsActive = false;
        footballActive = false;
        dailyActive = false;
        newsNote = null;
        footballNote = null;
        dailyNote = null;
        if (instance == this) instance = null;
        host = null;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
