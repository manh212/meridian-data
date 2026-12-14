package com.audiobook.blind;

import android.app.job.JobParameters;
import android.app.job.JobService;

import com.google.android.accessibility.talkback.appstore.PluginJobHost;

import java.util.concurrent.atomic.AtomicBoolean;

/** Việc nền định kỳ (30 phút): kiểm tra tin nóng; nếu lỡ giờ bản tin (trong ngày, tuần) thì tổng hợp bù. */
public final class HotJob implements PluginJobHost {
    private final AtomicBoolean stop = new AtomicBoolean();
    private Thread thread;

    @Override
    public boolean onStartJob(JobService host, JobParameters params) {
        if (!ReaderAccess.enabled(host)) return false;
        stop.set(false);
        thread = new Thread(() -> {
            try {
                Hot.check(host.getApplicationContext(), stop);
                android.content.Context c = host.getApplicationContext();
                long now = System.currentTimeMillis();
                if (Daily.weekMissing(c, now) || Daily.slotMissing(c, now)) {
                    Daily.log(c, "Việc nền định kỳ phát hiện bản tin chưa tổng hợp");
                    Daily.work(c, stop);
                }
            } catch (Throwable ignored) { }
            if (!stop.get()) host.jobFinished(params, false);
        }, "tin-nong");
        thread.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobService host, JobParameters params) {
        stop.set(true);
        if (thread != null) thread.interrupt();
        return false;
    }
}
