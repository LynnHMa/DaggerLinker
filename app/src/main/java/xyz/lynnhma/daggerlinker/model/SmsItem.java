package xyz.lynnhma.daggerlinker.model;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * Durable pending SMS item queued for forwarding.
 */
public final class SmsItem {
    public String id;
    public String from;
    public String body;
    public long receivedAtMs;
    /** 0 = SIM1, 1 = SIM2, -1 = unknown */
    public int simSlot;
    public int subId;
    public String simLabel;
    public int attempts;
    public String lastError;

    public SmsItem() {
        this.id = UUID.randomUUID().toString();
        this.from = "";
        this.body = "";
        this.receivedAtMs = System.currentTimeMillis();
        this.simSlot = -1;
        this.subId = -1;
        this.simLabel = "";
        this.attempts = 0;
        this.lastError = "";
    }

    public SmsItem(String from, String body, long receivedAtMs, int simSlot, int subId, String simLabel) {
        this.id = UUID.randomUUID().toString();
        this.from = from == null ? "" : from;
        this.body = body == null ? "" : body;
        this.receivedAtMs = receivedAtMs;
        this.simSlot = simSlot;
        this.subId = subId;
        this.simLabel = simLabel == null ? "" : simLabel;
        this.attempts = 0;
        this.lastError = "";
    }

    public String getSlotCode() {
        if (simSlot == 0) return "SIM1";
        if (simSlot == 1) return "SIM2";
        return "UNKNOWN";
    }

    public String getDisplaySimInfo() {
        String slot = getSlotCode();
        if ("UNKNOWN".equals(slot)) return "未知卡槽";
        if (simLabel != null && !simLabel.isEmpty()) {
            return slot + " (" + simLabel + ")";
        }
        return slot;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("from", from);
        o.put("body", body);
        o.put("receivedAtMs", receivedAtMs);
        o.put("simSlot", simSlot);
        o.put("subId", subId);
        o.put("simLabel", simLabel);
        o.put("attempts", attempts);
        o.put("lastError", lastError == null ? "" : lastError);
        return o;
    }

    public static SmsItem fromJson(JSONObject o) {
        SmsItem item = new SmsItem();
        item.id = o.optString("id", UUID.randomUUID().toString());
        item.from = o.optString("from", "");
        item.body = o.optString("body", "");
        item.receivedAtMs = o.optLong("receivedAtMs", System.currentTimeMillis());
        item.simSlot = o.optInt("simSlot", -1);
        item.subId = o.optInt("subId", -1);
        item.simLabel = o.optString("simLabel", "");
        item.attempts = o.optInt("attempts", 0);
        item.lastError = o.optString("lastError", "");
        return item;
    }
}
