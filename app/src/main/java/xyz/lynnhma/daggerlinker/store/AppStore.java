package xyz.lynnhma.daggerlinker.store;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import xyz.lynnhma.daggerlinker.model.Config;
import xyz.lynnhma.daggerlinker.model.HistoryEntry;
import xyz.lynnhma.daggerlinker.model.SmsItem;

/**
 * Atomic file-backed SSOT store inside app-private filesDir.
 * Zero SQLite/Room bloat, zero SharedPreferences multi-apply storms.
 */
public final class AppStore {
    private static final String FILE_CONFIG = "config.json";
    private static final String FILE_QUEUE = "pending_queue.json";
    private static final String FILE_HISTORY = "history.json";
    private static final int MAX_HISTORY = 80;
    private static final int MAX_QUEUE = 100;

    private static final Object LOCK = new Object();

    private AppStore() {}

    public static Config loadConfig(Context context) {
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), FILE_CONFIG);
            if (!file.exists()) {
                return Config.createDefault();
            }
            try {
                String raw = readText(file);
                return Config.fromJsonString(raw);
            } catch (Exception e) {
                return Config.createDefault();
            }
        }
    }

    public static void saveConfig(Context context, Config config) throws IOException {
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), FILE_CONFIG);
            writeAtomic(file, config.toPrettyJson());
        }
    }

    public static Config importConfigJson(Context context, String rawJson) throws JSONException, IOException {
        Config cfg = Config.fromJsonString(rawJson);
        String err = cfg.validate();
        if (err != null) {
            throw new JSONException(err);
        }
        saveConfig(context, cfg);
        return cfg;
    }

    public static List<SmsItem> loadQueue(Context context) {
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), FILE_QUEUE);
            List<SmsItem> out = new ArrayList<>();
            if (!file.exists()) return out;
            try {
                JSONArray arr = new JSONArray(readText(file));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(SmsItem.fromJson(o));
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    public static boolean hasPending(Context context) {
        return !loadQueue(context).isEmpty();
    }

    public static void enqueueSms(Context context, SmsItem item) {
        synchronized (LOCK) {
            List<SmsItem> list = loadQueue(context);
            list.add(item);
            while (list.size() > MAX_QUEUE) {
                list.remove(0);
            }
            saveQueueInternal(context, list);
        }
    }

    public static void saveQueue(Context context, List<SmsItem> items) {
        synchronized (LOCK) {
            saveQueueInternal(context, items);
        }
    }

    private static void saveQueueInternal(Context context, List<SmsItem> items) {
        try {
            JSONArray arr = new JSONArray();
            for (SmsItem item : items) {
                arr.put(item.toJson());
            }
            File file = new File(context.getFilesDir(), FILE_QUEUE);
            writeAtomic(file, arr.toString());
        } catch (Exception ignored) {
        }
    }

    public static List<HistoryEntry> loadHistory(Context context) {
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), FILE_HISTORY);
            List<HistoryEntry> out = new ArrayList<>();
            if (!file.exists()) return out;
            try {
                JSONArray arr = new JSONArray(readText(file));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(HistoryEntry.fromJson(o));
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    public static void appendHistory(Context context, HistoryEntry entry) {
        synchronized (LOCK) {
            List<HistoryEntry> list = loadHistory(context);
            list.add(0, entry); // newest first
            while (list.size() > MAX_HISTORY) {
                list.remove(list.size() - 1);
            }
            try {
                JSONArray arr = new JSONArray();
                for (HistoryEntry e : list) {
                    arr.put(e.toJson());
                }
                File file = new File(context.getFilesDir(), FILE_HISTORY);
                writeAtomic(file, arr.toString());
            } catch (Exception ignored) {
            }
        }
    }

    public static void clearHistory(Context context) {
        synchronized (LOCK) {
            File file = new File(context.getFilesDir(), FILE_HISTORY);
            if (file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeAtomic(File target, String content) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        }
        if (target.exists() && !target.delete()) {
            // fallback overwrite if delete fails
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("Atomic rename failed for " + target.getName());
        }
    }
}
