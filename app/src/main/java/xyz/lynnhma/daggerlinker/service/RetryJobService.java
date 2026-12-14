package xyz.lynnhma.daggerlinker.service;

import android.app.job.JobParameters;
import android.app.job.JobService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import xyz.lynnhma.daggerlinker.core.ForwardEngine;

/**
 * OS-scheduled network-aware retry job.
 * Runs ONLY when pending_queue.json is non-empty and network connectivity is restored.
 * Zero CPU / zero WakeLock while offline or when queue is empty.
 */
public final class RetryJobService extends JobService {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DaggerLinker-RetryJob");
        t.setDaemon(true);
        return t;
    });

    @Override
    public boolean onStartJob(JobParameters params) {
        EXECUTOR.execute(() -> {
            boolean needsReschedule = false;
            try {
                ForwardEngine.FlushResult result = ForwardEngine.flushQueue(getApplicationContext());
                needsReschedule = result.remainingPendingCount > 0;
            } finally {
                jobFinished(params, needsReschedule);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // Reschedule if OS interrupted mid-flush
        return true;
    }
}
