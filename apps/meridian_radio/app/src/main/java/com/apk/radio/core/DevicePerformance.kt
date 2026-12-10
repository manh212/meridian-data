package com.apk.radio.core

import android.app.ActivityManager
import android.content.Context

object DevicePerformance {
    fun constrained(context: Context): Boolean {
        val manager=context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return manager?.isLowRamDevice==true || (manager?.memoryClass ?: 256)<=128 || Runtime.getRuntime().maxMemory()<=192L*1024*1024
    }
    fun backgroundPool(workers: Int,capacity: Int): java.util.concurrent.ThreadPoolExecutor =
        java.util.concurrent.ThreadPoolExecutor(workers,workers,30,java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue(capacity),java.util.concurrent.ThreadFactory {job->
                Thread({android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);job.run()},"radio-background")
            },java.util.concurrent.ThreadPoolExecutor.AbortPolicy())
}
