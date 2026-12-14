package xyz.lynnhma.daggerlinker.receiver;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import xyz.lynnhma.daggerlinker.core.ForwardEngine;
import xyz.lynnhma.daggerlinker.model.Config;
import xyz.lynnhma.daggerlinker.model.SmsItem;
import xyz.lynnhma.daggerlinker.store.AppStore;

/**
 * Sole trigger for SMS forwarding.
 * Zero idle overhead: Android spins up the process only when an SMS arrives,
 * flushes it in ~1s via goAsync(), and allows the OS to freeze/reclaim immediately after.
 */
public final class SmsReceiver extends BroadcastReceiver {
    private static final String TAG = "DaggerLinker.SMS";
    private static final String ACTION_OPPO_SMS = "android.provider.OppoSpeechAssist.SMS_RECEIVED";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DaggerLinker-SmsFlush");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(action) && !ACTION_OPPO_SMS.equals(action)) {
            return;
        }

        Context appCtx = context.getApplicationContext();
        Config config = AppStore.loadConfig(appCtx);
        if (!config.enabled) {
            return;
        }

        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) {
            return;
        }

        String from = "";
        StringBuilder bodyBuilder = new StringBuilder();
        long timestamp = System.currentTimeMillis();
        for (SmsMessage msg : messages) {
            if (msg == null) continue;
            String addr = msg.getDisplayOriginatingAddress();
            if (addr != null && !addr.isEmpty()) from = addr;
            String part = msg.getMessageBody();
            if (part != null) bodyBuilder.append(part);
            long t = msg.getTimestampMillis();
            if (t > 0) timestamp = t;
        }
        String body = bodyBuilder.toString();
        if (body.isEmpty() && from.isEmpty()) return;

        // Ignore keyword filter
        if (config.ignoreKeywords != null) {
            for (String kw : config.ignoreKeywords) {
                if (kw != null && !kw.isEmpty() && (body.contains(kw) || from.contains(kw))) {
                    Log.i(TAG, "Ignored SMS matched keyword: " + kw);
                    return;
                }
            }
        }

        int[] slotAndSub = resolveSimSlot(appCtx, intent.getExtras());
        int simSlot = slotAndSub[0];
        int subId = slotAndSub[1];

        // SIM filter check
        if ("SIM1".equals(config.simFilter) && simSlot != 0) return;
        if ("SIM2".equals(config.simFilter) && simSlot != 1) return;

        String simLabel = simSlot == 0 ? config.sim1Label : (simSlot == 1 ? config.sim2Label : "");
        SmsItem item = new SmsItem(from, body, timestamp, simSlot, subId, simLabel);

        // Durable enqueue BEFORE network I/O so zero messages can ever be lost
        AppStore.enqueueSms(appCtx, item);

        final PendingResult pendingResult = goAsync();
        EXECUTOR.execute(() -> {
            try {
                ForwardEngine.flushQueue(appCtx);
            } catch (Throwable t) {
                Log.e(TAG, "Unexpected error during SMS flush", t);
            } finally {
                pendingResult.finish();
            }
        });
    }

    private static int[] resolveSimSlot(Context context, Bundle extras) {
        int slot = -1;
        int subId = -1;
        if (extras != null) {
            if (extras.containsKey("android.telephony.extra.SUBSCRIPTION_INDEX")) {
                subId = extras.getInt("android.telephony.extra.SUBSCRIPTION_INDEX", -1);
            } else if (extras.containsKey("subscription")) {
                subId = extras.getInt("subscription", -1);
            }

            if (extras.containsKey("slot")) {
                slot = extras.getInt("slot", -1);
            } else if (extras.containsKey("phone")) {
                slot = extras.getInt("phone", -1);
            } else if (extras.containsKey("simId")) {
                slot = extras.getInt("simId", -1);
            }
        }

        if (subId >= 0 && context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try {
                SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                if (sm != null) {
                    SubscriptionInfo info = sm.getActiveSubscriptionInfo(subId);
                    if (info != null && info.getSimSlotIndex() >= 0) {
                        slot = info.getSimSlotIndex();
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return new int[]{slot, subId};
    }
}
