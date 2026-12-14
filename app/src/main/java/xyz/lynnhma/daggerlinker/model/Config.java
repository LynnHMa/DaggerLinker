package xyz.lynnhma.daggerlinker.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Single Source of Truth (SSOT) configuration model for DaggerLinker.
 * Clean, human-readable JSON with zero Java serialization hacks.
 */
public final class Config {
    public static final int SCHEMA_VERSION = 1;

    public int schemaVersion = SCHEMA_VERSION;
    public boolean enabled = true;
    public boolean hideFromRecents = true;
    public String deviceName = "MyPhone";
    public String sim1Label = "主卡";
    public String sim2Label = "副卡";
    /** "ALL", "SIM1", or "SIM2" */
    public String simFilter = "ALL";
    public List<String> ignoreKeywords = new ArrayList<>();

    public SmtpConfig smtp = new SmtpConfig();
    public TemplateConfig template = new TemplateConfig();
    public RetryConfig retry = new RetryConfig();

    public static final class SmtpConfig {
        public String host = "smtp.qq.com";
        public int port = 465;
        public boolean ssl = true;
        public boolean startTls = false;
        public String username = "";
        public String password = "";
        public String nickname = "DaggerLinker";
        public List<String> recipients = new ArrayList<>();
    }

    public static final class TemplateConfig {
        public String subject = "短信转发 - {{DEVICE_NAME}}";
        public String body = "设备名称：{{DEVICE_NAME}}\n卡槽信息：{{SIM_INFO}}\n来源号码：{{FROM}}\n接收时间：{{TIME}}\n短信内容：{{SMS}}";
    }

    public static final class RetryConfig {
        public int maxRetries = 5;
        public int timeoutSec = 15;
    }

    public static Config createDefault() {
        return new Config();
    }

    public String validate() {
        if (smtp == null) return "缺少 smtp 配置";
        if (isBlank(smtp.host)) return "SMTP 服务器地址不能为空";
        if (smtp.port <= 0 || smtp.port > 65535) return "SMTP 端口无效: " + smtp.port;
        if (isBlank(smtp.username)) return "发件邮箱 (smtp.username) 不能为空";
        if (isBlank(smtp.password)) return "邮箱授权码 (smtp.password) 不能为空";
        if (smtp.recipients == null || smtp.recipients.isEmpty()) return "至少需要一个收件邮箱 (smtp.recipients)";
        for (String r : smtp.recipients) {
            if (isBlank(r) || !r.contains("@")) {
                return "收件邮箱格式无效: " + r;
            }
        }
        if (retry.maxRetries < 1 || retry.maxRetries > 20) return "retry.maxRetries 必须在 1~20 之间";
        if (retry.timeoutSec < 3 || retry.timeoutSec > 60) return "retry.timeoutSec 必须在 3~60 之间";
        return null;
    }

    public boolean isConfigured() {
        return validate() == null;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schemaVersion", schemaVersion);
        root.put("enabled", enabled);
        root.put("hideFromRecents", hideFromRecents);
        root.put("deviceName", nonNull(deviceName));
        root.put("sim1Label", nonNull(sim1Label));
        root.put("sim2Label", nonNull(sim2Label));
        root.put("simFilter", isBlank(simFilter) ? "ALL" : simFilter.trim().toUpperCase());

        JSONArray kwArr = new JSONArray();
        if (ignoreKeywords != null) {
            for (String kw : ignoreKeywords) {
                if (!isBlank(kw)) kwArr.put(kw);
            }
        }
        root.put("ignoreKeywords", kwArr);

        JSONObject smtpObj = new JSONObject();
        smtpObj.put("host", nonNull(smtp.host));
        smtpObj.put("port", smtp.port);
        smtpObj.put("ssl", smtp.ssl);
        smtpObj.put("startTls", smtp.startTls);
        smtpObj.put("username", nonNull(smtp.username));
        smtpObj.put("password", nonNull(smtp.password));
        smtpObj.put("nickname", nonNull(smtp.nickname));
        JSONArray recArr = new JSONArray();
        if (smtp.recipients != null) {
            for (String r : smtp.recipients) {
                if (!isBlank(r)) recArr.put(r.trim());
            }
        }
        smtpObj.put("recipients", recArr);
        root.put("smtp", smtpObj);

        JSONObject tplObj = new JSONObject();
        tplObj.put("subject", nonNull(template.subject));
        tplObj.put("body", nonNull(template.body));
        root.put("template", tplObj);

        JSONObject retryObj = new JSONObject();
        retryObj.put("maxRetries", retry.maxRetries);
        retryObj.put("timeoutSec", retry.timeoutSec);
        root.put("retry", retryObj);

        return root;
    }

    public String toPrettyJson() {
        try {
            return toJson().toString(2);
        } catch (JSONException e) {
            throw new IllegalStateException("Failed to serialize config", e);
        }
    }

    public static Config fromJsonString(String raw) throws JSONException {
        if (raw == null || raw.trim().isEmpty()) {
            throw new JSONException("配置内容为空");
        }
        JSONObject root = new JSONObject(raw.trim());
        Config cfg = new Config();
        cfg.schemaVersion = root.optInt("schemaVersion", SCHEMA_VERSION);
        cfg.enabled = root.optBoolean("enabled", true);
        cfg.hideFromRecents = root.optBoolean("hideFromRecents", true);
        cfg.deviceName = root.optString("deviceName", "MyPhone").trim();
        cfg.sim1Label = root.optString("sim1Label", "主卡").trim();
        cfg.sim2Label = root.optString("sim2Label", "副卡").trim();
        String sf = root.optString("simFilter", "ALL").trim().toUpperCase();
        cfg.simFilter = ("SIM1".equals(sf) || "SIM2".equals(sf)) ? sf : "ALL";

        cfg.ignoreKeywords = new ArrayList<>();
        JSONArray kwArr = root.optJSONArray("ignoreKeywords");
        if (kwArr != null) {
            for (int i = 0; i < kwArr.length(); i++) {
                String kw = kwArr.optString(i, "").trim();
                if (!kw.isEmpty()) cfg.ignoreKeywords.add(kw);
            }
        }

        JSONObject smtpObj = root.optJSONObject("smtp");
        if (smtpObj != null) {
            cfg.smtp.host = smtpObj.optString("host", "smtp.qq.com").trim();
            cfg.smtp.port = smtpObj.optInt("port", 465);
            cfg.smtp.ssl = smtpObj.optBoolean("ssl", cfg.smtp.port == 465);
            cfg.smtp.startTls = smtpObj.optBoolean("startTls", cfg.smtp.port == 587);
            cfg.smtp.username = smtpObj.optString("username", "").trim();
            cfg.smtp.password = smtpObj.optString("password", "").trim();
            cfg.smtp.nickname = smtpObj.optString("nickname", "DaggerLinker").trim();
            cfg.smtp.recipients = new ArrayList<>();
            JSONArray recArr = smtpObj.optJSONArray("recipients");
            if (recArr != null) {
                for (int i = 0; i < recArr.length(); i++) {
                    String r = recArr.optString(i, "").trim();
                    if (!r.isEmpty()) cfg.smtp.recipients.add(r);
                }
            } else {
                String single = smtpObj.optString("recipient", "").trim();
                if (!single.isEmpty()) {
                    for (String part : single.split("[,;\\s]+")) {
                        if (!part.trim().isEmpty()) cfg.smtp.recipients.add(part.trim());
                    }
                }
            }
        }

        JSONObject tplObj = root.optJSONObject("template");
        if (tplObj != null) {
            cfg.template.subject = tplObj.optString("subject", cfg.template.subject);
            cfg.template.body = tplObj.optString("body", cfg.template.body);
        }

        JSONObject retryObj = root.optJSONObject("retry");
        if (retryObj != null) {
            cfg.retry.maxRetries = Math.max(1, Math.min(20, retryObj.optInt("maxRetries", 5)));
            cfg.retry.timeoutSec = Math.max(3, Math.min(60, retryObj.optInt("timeoutSec", 15)));
        }

        return cfg;
    }

    public List<String> getRecipientsReadOnly() {
        return smtp.recipients == null ? Collections.emptyList() : Collections.unmodifiableList(smtp.recipients);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }
}
