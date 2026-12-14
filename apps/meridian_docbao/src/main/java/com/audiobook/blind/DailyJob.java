package com.audiobook.blind;

import android.app.job.JobParameters;
import android.app.job.JobService;

import com.google.android.accessibility.talkback.appstore.PluginJobHost;

import java.util.concurrent.atomic.AtomicBoolean;

/** Việc nền của bản tin trong ngày: tổng hợp khung giờ đến hạn và tạo sẵn giọng đọc online. */
public final class DailyJob implements PluginJobHost {
    private final AtomicBoolean stop = new AtomicBoolean();
    private Thread thread;

    @Override
    public boolean onStartJob(JobService host, JobParameters params) {
        boolean audioOnly = params != null && params.getJobId() == Daily.AUDIO_JOB;
        if (!Daily.allowed(host, audioOnly)) return false;
        stop.set(false);
        thread = new Thread(() -> {
            boolean ok = false;
            try { ok = audioOnly ? Daily.prepare(host.getApplicationContext(), stop, true) >= 0
                    : Daily.work(host.getApplicationContext(), stop); }
            catch (Throwable ignored) { }
            if (!stop.get()) host.jobFinished(params, !ok && Daily.allowed(host, audioOnly));
        }, "ban-tin-trong-ngay");
        thread.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobService host, JobParameters params) {
        stop.set(true);
        if (thread != null) thread.interrupt();
        return Daily.allowed(host, params != null && params.getJobId() == Daily.AUDIO_JOB);
    }
}
