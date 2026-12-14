package xyz.lynnhma.daggerlinker.model;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Compact ring-buffered forwarding log record.
 */
public final class HistoryEntry {
    public String id;
    public String from;
    public String preview;
    public String simInfo;
    public long receivedAtMs;
    public long processedAtMs;
    public boolean success;
    public String error;
    public int attempts;

    public HistoryEntry() {}

    public static HistoryEntry fromItem(SmsItem item, boolean success, String error) {
        HistoryEntry e = new HistoryEntry();
        e.id = item.id;
        e.from = item.from;
        String clean = item.body == null ? "" : item.body.replace("\r", "").replace("\n", " ");
        e.preview = clean.length() > 140 ? clean.substring(0, 140) + "..." : clean;
        e.simInfo = item.getDisplaySimInfo();
        e.receivedAtMs = item.receivedAtMs;
        e.processedAtMs = System.currentTimeMillis();
        e.success = success;
        e.error = error == null ? "" : error;
        e.attempts = item.attempts;
        return e;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id == null ? "" : id);
        o.put("from", from == null ? "" : from);
        o.put("preview", preview == null ? "" : preview);
        o.put("simInfo", simInfo == null ? "" : simInfo);
        o.put("receivedAtMs", receivedAtMs);
        o.put("processedAtMs", processedAtMs);
        o.put("success", success);
        o.put("error", error == null ? "" : error);
        o.put("attempts", attempts);
        return o;
    }

    public static HistoryEntry fromJson(JSONObject o) {
        HistoryEntry e = new HistoryEntry();
        e.id = o.optString("id", "");
        e.from = o.optString("from", "");
        e.preview = o.optString("preview", "");
        e.simInfo = o.optString("simInfo", "");
        e.receivedAtMs = o.optLong("receivedAtMs", 0L);
        e.processedAtMs = o.optLong("processedAtMs", 0L);
        e.success = o.optBoolean("success", false);
        e.error = o.optString("error", "");
        e.attempts = o.optInt("attempts", 1);
        return e;
    }
}
