package xyz.lynnhma.daggerlinker.core;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.PowerManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import xyz.lynnhma.daggerlinker.model.Config;
import xyz.lynnhma.daggerlinker.model.HistoryEntry;
import xyz.lynnhma.daggerlinker.model.SmsItem;
import xyz.lynnhma.daggerlinker.service.RetryJobService;
import xyz.lynnhma.daggerlinker.store.AppStore;

/**
 * Single cohesive forwarding engine:
 * - Zero persistent foreground service
 * - Zero idle background wakeups
 * - Short hard-capped PARTIAL_WAKE_LOCK only while flushing pending SMS
 * - Hands offline retries to OS JobScheduler (NETWORK_TYPE_ANY) for 0% offline drain
 */
public final class ForwardEngine {
    private static final String TAG = "DaggerLinker";
    public static final int RETRY_JOB_ID = 4201;
    private static final long MAX_WAKELOCK_MS = 30_000L;
    private static final Object FLUSH_LOCK = new Object();

    private ForwardEngine() {}

    public static final class FlushResult {
        public int sentCount;
        public int failedPermanentCount;
        public int remainingPendingCount;
        public String lastError = "";
    }

    public static FlushResult flushQueue(Context rawContext) {
        Context ctx = rawContext.getApplicationContext();
        FlushResult result = new FlushResult();

        synchronized (FLUSH_LOCK) {
            List<SmsItem> queue = AppStore.loadQueue(ctx);
            if (queue.isEmpty()) {
                cancelRetryJob(ctx);
                return result;
            }

            Config config = AppStore.loadConfig(ctx);
            if (!config.enabled) {
                Log.i(TAG, "Forwarding disabled; leaving " + queue.size() + " item(s) paused.");
                result.remainingPendingCount = queue.size();
                return result;
            }
            String validationErr = config.validate();
            if (validationErr != null) {
                Log.w(TAG, "Config invalid: " + validationErr);
                result.remainingPendingCount = queue.size();
                result.lastError = validationErr;
                return result;
            }

            if (!isNetworkAvailable(ctx)) {
                Log.i(TAG, "Offline: deferring " + queue.size() + " item(s) to OS JobScheduler.");
                result.remainingPendingCount = queue.size();
                result.lastError = "当前无网络连接，已交由系统网络就绪后自动重试";
                scheduleRetryJob(ctx, 15_000L);
                return result;
            }

            PowerManager.WakeLock wakeLock = null;
            try {
                PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DaggerLinker:SmsFlush");
                    wakeLock.setReferenceCounted(false);
                    wakeLock.acquire(MAX_WAKELOCK_MS);
                }

                SmtpClient client = new SmtpClient();
                List<SmsItem> stillPending = new ArrayList<>();

                for (SmsItem item : queue) {
                    item.attempts++;
                    String subject = TemplateRenderer.render(config.template.subject, config, item);
                    String body = TemplateRenderer.render(config.template.body, config, item);
                    try {
                        client.sendMail(config.smtp, config.retry.timeoutSec, subject, body);
                        result.sentCount++;
                        AppStore.appendHistory(ctx, HistoryEntry.fromItem(item, true, ""));
                        Log.i(TAG, "Forwarded SMS from " + item.from + " on attempt " + item.attempts);
                    } catch (Exception e) {
                        String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                        item.lastError = msg;
                        result.lastError = msg;
                        Log.w(TAG, "Send failed (attempt " + item.attempts + "/" + config.retry.maxRetries + "): " + msg);
                        if (item.attempts >= config.retry.maxRetries) {
                            result.failedPermanentCount++;
                            AppStore.appendHistory(ctx, HistoryEntry.fromItem(item, false, msg));
                        } else {
                            stillPending.add(item);
                        }
                    }
                }

                AppStore.saveQueue(ctx, stillPending);
                result.remainingPendingCount = stillPending.size();

                if (!stillPending.isEmpty()) {
                    int maxAttempt = 1;
                    for (SmsItem item : stillPending) {
                        if (item.attempts > maxAttempt) maxAttempt = item.attempts;
                    }
                    long delayMs = Math.min(300_000L, 30_000L * maxAttempt);
                    scheduleRetryJob(ctx, delayMs);
                } else {
                    cancelRetryJob(ctx);
                }
            } finally {
                if (wakeLock != null && wakeLock.isHeld()) {
                    try {
                        wakeLock.release();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return result;
    }

    public static void sendTestEmail(Context rawContext, Config config) throws Exception {
        String err = config.validate();
        if (err != null) {
            throw new IllegalArgumentException(err);
        }
        SmsItem sample = new SmsItem(
                "10086",
                "【DaggerLinker 测试】零后台常驻、仅短信瞬间唤醒转发链路测试成功！",
                System.currentTimeMillis(),
                0,
                1,
                config.sim1Label
        );
        String subject = TemplateRenderer.render(config.template.subject, config, sample);
        String body = TemplateRenderer.render(config.template.body, config, sample);
        new SmtpClient().sendMail(config.smtp, config.retry.timeoutSec, subject, body);
        sample.attempts = 1;
        AppStore.appendHistory(rawContext.getApplicationContext(), HistoryEntry.fromItem(sample, true, "测试邮件"));
    }

    public static void scheduleRetryJob(Context context, long minLatencyMs) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        ComponentName component = new ComponentName(context, RetryJobService.class);
        JobInfo job = new JobInfo.Builder(RETRY_JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(Math.max(5_000L, minLatencyMs))
                .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build();
        scheduler.schedule(job);
    }

    public static void cancelRetryJob(Context context) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler != null) {
            scheduler.cancel(RETRY_JOB_ID);
        }
    }

    public static boolean isNetworkAvailable(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
}
