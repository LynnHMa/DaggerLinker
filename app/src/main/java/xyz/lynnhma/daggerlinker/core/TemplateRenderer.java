package xyz.lynnhma.daggerlinker.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import xyz.lynnhma.daggerlinker.model.Config;
import xyz.lynnhma.daggerlinker.model.SmsItem;

/**
 * Pure deterministic template renderer for SMS subject & body.
 */
public final class TemplateRenderer {

    private TemplateRenderer() {}

    public static String render(String template, Config config, SmsItem item) {
        if (template == null) return "";
        String timeStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date(item.receivedAtMs));

        return template
                .replace("{{DEVICE_NAME}}", safe(config.deviceName))
                .replace("{{FROM}}", safe(item.from))
                .replace("{{SMS}}", safe(item.body))
                .replace("{{SIM_SLOT}}", safe(item.getSlotCode()))
                .replace("{{SIM_INFO}}", safe(item.getDisplaySimInfo()))
                .replace("{{CARD_SLOT}}", safe(item.getDisplaySimInfo()))
                .replace("{{SUB_ID}}", String.valueOf(item.subId))
                .replace("{{TIME}}", timeStr)
                .replace("{{RECEIVE_TIME}}", timeStr);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
