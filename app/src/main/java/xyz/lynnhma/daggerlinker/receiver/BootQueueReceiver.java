package xyz.lynnhma.daggerlinker.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import xyz.lynnhma.daggerlinker.core.ForwardEngine;
import xyz.lynnhma.daggerlinker.store.AppStore;

/**
 * Lightweight boot hook: does NOTHING unless there are unsent SMS left in pending_queue.json.
 * Never launches any Activity or persistent ForegroundService.
 */
public final class BootQueueReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;

        Context appCtx = context.getApplicationContext();
        if (AppStore.hasPending(appCtx)) {
            ForwardEngine.scheduleRetryJob(appCtx, 10_000L);
        }
    }
}
