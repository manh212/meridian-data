package com.ngocnhi.meridianmusic;

import java.util.concurrent.Future;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Source resolution never owns a decoder. An uninterruptible remote request cannot block local playback. */
final class MmPlaybackWorkers {
    private final ExecutorService local = Executors.newSingleThreadExecutor(r -> new Thread(r, "MmLocalDecode"));
    private final ThreadPoolExecutor source = lane(2, "MmOnlineSource");
    private final ThreadPoolExecutor stream = lane(2, "MmOnlineDecode");
    private Future<?> activeSource, activeStream;

    private static ThreadPoolExecutor lane(int n, String name) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(n, n, 15, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(1), r -> new Thread(r, name),
                new ThreadPoolExecutor.DiscardOldestPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    void resolve(Runnable work) {
        cancelSource();
        activeSource = source.submit(work);
    }

    void decodeLocal(Runnable work) { local.execute(work); }

    void decodeStream(Runnable work) {
        cancelStream();
        activeStream = stream.submit(work);
    }

    private void cancelSource() {
        if (activeSource != null) activeSource.cancel(true);
        source.purge();
        activeSource = null;
    }

    private void cancelStream() {
        if (activeStream != null) activeStream.cancel(true);
        stream.purge();
        activeStream = null;
    }

    void cancel() {
        cancelSource();
        cancelStream();
    }

    void close() {
        cancel();
        source.shutdownNow();
        stream.shutdownNow();
        local.shutdownNow();
    }
}
