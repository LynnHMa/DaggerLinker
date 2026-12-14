package xyz.lynnhma.daggerlinker.ui;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import xyz.lynnhma.daggerlinker.core.ForwardEngine;
import xyz.lynnhma.daggerlinker.model.Config;
import xyz.lynnhma.daggerlinker.model.HistoryEntry;
import xyz.lynnhma.daggerlinker.model.SmsItem;
import xyz.lynnhma.daggerlinker.store.AppStore;

/**
 * Clean 3-tab utility UI for DaggerLinker:
 * - Overview (master switches, concise key-value status, primary test/import action)
 * - History (clean chronological list with tap-to-inspect details)
 * - Settings (JSON import/export, quick edit, permissions & MIUI/HyperOS deep links)
 */
public final class MainActivity extends Activity {
    private static final int REQ_PERMISSIONS = 1001;
    private static final int REQ_IMPORT_JSON = 1002;
    private static final int REQ_EXPORT_JSON = 1003;

    private static final int TAB_OVERVIEW = 0;
    private static final int TAB_HISTORY = 1;
    private static final int TAB_SETTINGS = 2;

    // Restrained dark monochrome palette + single blue accent
    private static final int C_BG = Color.parseColor("#0B0D12");
    private static final int C_SURFACE = Color.parseColor("#141821");
    private static final int C_BAR = Color.parseColor("#12151E");
    private static final int C_DIVIDER = Color.parseColor("#222836");
    private static final int C_TEXT = Color.parseColor("#F3F4F6");
    private static final int C_SUB = Color.parseColor("#8B95A7");
    private static final int C_ACCENT = Color.parseColor("#3B82F6");
    private static final int C_GREEN = Color.parseColor("#22C55E");
    private static final int C_RED = Color.parseColor("#EF4444");
    private static final int C_WARN_BG = Color.parseColor("#26181A");
    private static final int C_WARN_BORDER = Color.parseColor("#5C262B");

    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private int currentTab = TAB_OVERVIEW;

    private TextView tvTopStatus;
    private FrameLayout contentHost;
    private final TextView[] navItems = new TextView[3];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyRecentsVisibility(AppStore.loadConfig(this).hideFromRecents);
        buildShell();
        renderCurrentTab();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyRecentsVisibility(AppStore.loadConfig(this).hideFromRecents);
        renderCurrentTab();
    }

    @Override
    protected void onDestroy() {
        bgExecutor.shutdownNow();
        super.onDestroy();
    }

    private void applyRecentsVisibility(boolean hide) {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.AppTask> tasks = am.getAppTasks();
                if (tasks != null) {
                    for (ActivityManager.AppTask task : tasks) {
                        task.setExcludeFromRecents(hide);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void buildShell() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(C_BG);

        // Top App Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(20), dp(18), dp(20), dp(14));

        TextView tvApp = new TextView(this);
        tvApp.setText("DaggerLinker");
        tvApp.setTextColor(C_TEXT);
        tvApp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tvApp.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(tvApp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvTopStatus = new TextView(this);
        tvTopStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvTopStatus.setPadding(dp(10), dp(4), dp(10), dp(4));
        topBar.addView(tvTopStatus);
        shell.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        shell.addView(makeHairline());

        // Main content host
        contentHost = new FrameLayout(this);
        shell.addView(contentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        shell.addView(makeHairline());

        // Bottom Navigation Bar
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(C_BAR);
        bottomBar.setPadding(dp(8), dp(6), dp(8), dp(10));

        String[] labels = {"总览", "记录", "设置"};
        for (int i = 0; i < labels.length; i++) {
            final int tabIdx = i;
            TextView tab = new TextView(this);
            tab.setText(labels[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tab.setPadding(dp(8), dp(10), dp(8), dp(10));
            tab.setOnClickListener(v -> {
                if (currentTab != tabIdx) {
                    currentTab = tabIdx;
                    renderCurrentTab();
                }
            });
            navItems[i] = tab;
            bottomBar.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        shell.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(shell);
    }

    private void renderCurrentTab() {
        Config cfg = AppStore.loadConfig(this);
        updateTopStatus(cfg);
        updateNavStyles();

        contentHost.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(16), dp(16), dp(24));
        sv.addView(page, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        switch (currentTab) {
            case TAB_OVERVIEW:
                renderOverview(page, cfg);
                break;
            case TAB_HISTORY:
                renderHistory(page);
                break;
            case TAB_SETTINGS:
                renderSettings(page, cfg);
                break;
        }
        contentHost.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void updateTopStatus(Config cfg) {
        boolean ready = cfg.enabled && cfg.isConfigured();
        tvTopStatus.setText(cfg.enabled ? (cfg.isConfigured() ? "运行中" : "待配置") : "已暂停");
        tvTopStatus.setTextColor(ready ? C_GREEN : C_SUB);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(ready ? Color.parseColor("#12261C") : C_SURFACE);
        pill.setCornerRadius(dp(99));
        pill.setStroke(dp(1), ready ? Color.parseColor("#1E4631") : C_DIVIDER);
        tvTopStatus.setBackground(pill);
    }

    private void updateNavStyles() {
        for (int i = 0; i < navItems.length; i++) {
            boolean active = (i == currentTab);
            navItems[i].setTextColor(active ? C_ACCENT : C_SUB);
            navItems[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ==================== TAB 1: OVERVIEW ====================
    private void renderOverview(LinearLayout page, Config cfg) {
        boolean hasSms = hasCoreSmsPermissions();
        if (!hasSms) {
            LinearLayout warn = new LinearLayout(this);
            warn.setOrientation(LinearLayout.HORIZONTAL);
            warn.setGravity(Gravity.CENTER_VERTICAL);
            warn.setPadding(dp(14), dp(12), dp(14), dp(12));
            GradientDrawable warnBg = new GradientDrawable();
            warnBg.setColor(C_WARN_BG);
            warnBg.setCornerRadius(dp(10));
            warnBg.setStroke(dp(1), C_WARN_BORDER);
            warn.setBackground(warnBg);

            TextView tvWarn = new TextView(this);
            tvWarn.setText("尚未授予短信权限，无法拦截转发");
            tvWarn.setTextColor(Color.parseColor("#FCA5A5"));
            tvWarn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            warn.addView(tvWarn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView btnFix = new TextView(this);
            btnFix.setText("去授权");
            btnFix.setTextColor(C_TEXT);
            btnFix.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            btnFix.setTypeface(Typeface.DEFAULT_BOLD);
            btnFix.setPadding(dp(10), dp(6), dp(10), dp(6));
            btnFix.setOnClickListener(v -> requestCorePermissions());
            warn.addView(btnFix);

            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.bottomMargin = dp(14);
            page.addView(warn, wlp);
        }

        // Core toggles group
        LinearLayout toggles = makeGroup(page, null);
        addSwitchRow(toggles, "启用短信转发", "收到短信时自动转发至目标邮箱", cfg.enabled, checked -> {
            cfg.enabled = checked;
            saveConfigQuiet(cfg);
            renderCurrentTab();
        });
        toggles.addView(makeInsetDivider());
        addSwitchRow(toggles, "隐藏最近任务", "从多任务列表隐藏，防止误划清理", cfg.hideFromRecents, checked -> {
            cfg.hideFromRecents = checked;
            saveConfigQuiet(cfg);
            applyRecentsVisibility(checked);
            toast(checked ? "已从最近任务隐藏" : "已在最近任务显示");
        });

        // Summary key-value table
        List<SmsItem> pending = AppStore.loadQueue(this);
        LinearLayout summary = makeGroup(page, "当前通道");
        addKeyValueRow(summary, "设备名称", TextUtils.isEmpty(cfg.deviceName) ? "未设置" : cfg.deviceName);
        summary.addView(makeInsetDivider());
        addKeyValueRow(summary, "发件服务", cfg.smtp.host + ":" + cfg.smtp.port + (cfg.smtp.ssl ? " (SSL)" : (cfg.smtp.startTls ? " (STARTTLS)" : "")));
        summary.addView(makeInsetDivider());
        addKeyValueRow(summary, "发件账号", TextUtils.isEmpty(cfg.smtp.username) ? "未配置" : cfg.smtp.username);
        summary.addView(makeInsetDivider());
        addKeyValueRow(summary, "收件邮箱", cfg.smtp.recipients.isEmpty() ? "未配置" : TextUtils.join(", ", cfg.smtp.recipients));
        summary.addView(makeInsetDivider());
        addKeyValueRow(summary, "卡槽过滤", cfg.simFilter + " (" + cfg.sim1Label + " / " + cfg.sim2Label + ")");
        summary.addView(makeInsetDivider());
        addKeyValueRow(summary, "待发队列", pending.isEmpty() ? "0 条" : pending.size() + " 条等待重发");

        // Primary actions (restrained 2-button bar)
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(18);
        page.addView(actions, alp);

        if (!cfg.isConfigured()) {
            addFlatButton(actions, "导入 JSON 配置", true, v -> openImportPicker());
            addFlatButton(actions, "粘贴剪贴板", false, v -> importFromClipboard());
        } else {
            addFlatButton(actions, "发送测试邮件", true, v -> runTestEmail());
            if (!pending.isEmpty()) {
                addFlatButton(actions, "立即重发 (" + pending.size() + ")", false, v -> runManualFlush());
            } else {
                addFlatButton(actions, "系统应用详情", false, v -> openAppSettings());
            }
        }
    }

    // ==================== TAB 2: HISTORY ====================
    private void renderHistory(LinearLayout page) {
        List<HistoryEntry> history = AppStore.loadHistory(this);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), 0, dp(2), dp(10));

        TextView tvCount = new TextView(this);
        tvCount.setText("最近 " + history.size() + " 条");
        tvCount.setTextColor(C_SUB);
        tvCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        header.addView(tvCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!history.isEmpty()) {
            TextView tvClear = new TextView(this);
            tvClear.setText("清空");
            tvClear.setTextColor(C_SUB);
            tvClear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvClear.setPadding(dp(10), dp(4), dp(4), dp(4));
            tvClear.setOnClickListener(v -> {
                AppStore.clearHistory(this);
                renderCurrentTab();
            });
            header.addView(tvClear);
        }
        page.addView(header);

        if (history.isEmpty()) {
            LinearLayout emptyBox = makeGroup(page, null);
            TextView empty = new TextView(this);
            empty.setText("暂无转发记录");
            empty.setTextColor(C_SUB);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(36), dp(16), dp(36));
            emptyBox.addView(empty);
            return;
        }

        LinearLayout listGroup = makeGroup(page, null);
        SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
        int limit = Math.min(history.size(), 50);
        for (int i = 0; i < limit; i++) {
            final HistoryEntry e = history.get(i);
            if (i > 0) listGroup.addView(makeInsetDivider());

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setOnClickListener(v -> showHistoryDetail(e));

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvFrom = new TextView(this);
            tvFrom.setText(TextUtils.isEmpty(e.from) ? "未知号码" : e.from);
            tvFrom.setTextColor(C_TEXT);
            tvFrom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvFrom.setTypeface(Typeface.DEFAULT_BOLD);
            top.addView(tvFrom, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvTime = new TextView(this);
            tvTime.setText(sdf.format(new Date(e.processedAtMs)));
            tvTime.setTextColor(C_SUB);
            tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tvTime.setPadding(0, 0, dp(8), 0);
            top.addView(tvTime);

            TextView tvState = new TextView(this);
            tvState.setText(e.success ? "成功" : "失败");
            tvState.setTextColor(e.success ? C_GREEN : C_RED);
            tvState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            top.addView(tvState);

            row.addView(top);

            TextView tvPreview = new TextView(this);
            tvPreview.setText(e.preview);
            tvPreview.setTextColor(C_SUB);
            tvPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvPreview.setMaxLines(2);
            tvPreview.setEllipsize(TextUtils.TruncateAt.END);
            tvPreview.setPadding(0, dp(4), 0, 0);
            row.addView(tvPreview);

            if (!e.success && !TextUtils.isEmpty(e.error)) {
                TextView tvErr = new TextView(this);
                tvErr.setText(e.error);
                tvErr.setTextColor(C_RED);
                tvErr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                tvErr.setMaxLines(2);
                tvErr.setEllipsize(TextUtils.TruncateAt.END);
                tvErr.setPadding(0, dp(3), 0, 0);
                row.addView(tvErr);
            }

            listGroup.addView(row);
        }
    }

    // ==================== TAB 3: SETTINGS ====================
    private void renderSettings(LinearLayout page, Config cfg) {
        // Group 1: Config management
        LinearLayout cfgGroup = makeGroup(page, "配置管理");
        addNavRow(cfgGroup, "导入 JSON 文件", "从本地选择配置", v -> openImportPicker());
        cfgGroup.addView(makeInsetDivider());
        addNavRow(cfgGroup, "从剪贴板导入", "读取已复制的 JSON", v -> importFromClipboard());
        cfgGroup.addView(makeInsetDivider());
        addNavRow(cfgGroup, "导出当前配置", "保存为 JSON 文件", v -> openExportPicker());
        cfgGroup.addView(makeInsetDivider());
        addNavRow(cfgGroup, "手动编辑参数", "修改设备名、邮箱与模板", v -> showQuickEditDialog());

        // Group 2: Permissions & system
        boolean hasSms = hasCoreSmsPermissions();
        boolean hasPhone = checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
        boolean ignoringBattery = isIgnoringBatteryOptimizations();

        LinearLayout sysGroup = makeGroup(page, "权限与系统");
        addNavRow(sysGroup, "短信权限", hasSms ? "已授权" : "未授权", v -> requestCorePermissions());
        sysGroup.addView(makeInsetDivider());
        addNavRow(sysGroup, "双卡槽识别", hasPhone ? "已授权" : "可选", v -> requestCorePermissions());
        sysGroup.addView(makeInsetDivider());
        addNavRow(sysGroup, "应用详情", "开启自启动与通知类短信", v -> openAppSettings());
        sysGroup.addView(makeInsetDivider());
        addNavRow(sysGroup, "电池优化白名单", ignoringBattery ? "已忽略" : "系统默认", v -> openBatterySettings());
        sysGroup.addView(makeInsetDivider());
        addSwitchRow(sysGroup, "隐藏最近任务", "防止在多任务界面误划关闭", cfg.hideFromRecents, checked -> {
            cfg.hideFromRecents = checked;
            saveConfigQuiet(cfg);
            applyRecentsVisibility(checked);
            toast(checked ? "已从最近任务隐藏" : "已在最近任务显示");
        });
    }

    // ==================== UI PRIMITIVES ====================
    private LinearLayout makeGroup(LinearLayout parent, String sectionTitle) {
        if (sectionTitle != null) {
            TextView tv = new TextView(this);
            tv.setText(sectionTitle);
            tv.setTextColor(C_SUB);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setPadding(dp(4), dp(14), dp(4), dp(6));
            parent.addView(tv);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_SURFACE);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), C_DIVIDER);
        box.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (sectionTitle == null && parent.getChildCount() > 0) {
            lp.topMargin = dp(12);
        }
        parent.addView(box, lp);
        return box;
    }

    private void addSwitchRow(LinearLayout parent, String title, String subtitle, boolean checked, OnToggle listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(C_TEXT);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        left.addView(tvTitle);

        if (!TextUtils.isEmpty(subtitle)) {
            TextView tvSub = new TextView(this);
            tvSub.setText(subtitle);
            tvSub.setTextColor(C_SUB);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tvSub.setPadding(0, dp(2), 0, 0);
            left.addView(tvSub);
        }
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((b, isChecked) -> {
            if (b.isPressed()) listener.onToggle(isChecked);
        });
        row.addView(sw);
        parent.addView(row);
    }

    private void addKeyValueRow(LinearLayout parent, String key, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));

        TextView tvKey = new TextView(this);
        tvKey.setText(key);
        tvKey.setTextColor(C_SUB);
        tvKey.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        row.addView(tvKey, new LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvVal = new TextView(this);
        tvVal.setText(value);
        tvVal.setTextColor(C_TEXT);
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvVal.setGravity(Gravity.END);
        tvVal.setSingleLine(true);
        tvVal.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        row.addView(tvVal, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        parent.addView(row);
    }

    private void addNavRow(LinearLayout parent, String title, String trailing, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(13), dp(14), dp(13));
        row.setOnClickListener(listener);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(C_TEXT);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        row.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!TextUtils.isEmpty(trailing)) {
            TextView tvRight = new TextView(this);
            tvRight.setText(trailing);
            tvRight.setTextColor(C_SUB);
            tvRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvRight.setPadding(dp(8), 0, dp(6), 0);
            row.addView(tvRight);
        }

        TextView chevron = new TextView(this);
        chevron.setText("›");
        chevron.setTextColor(C_SUB);
        chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        row.addView(chevron);

        parent.addView(row);
    }

    private void addFlatButton(LinearLayout row, String label, boolean primary, View.OnClickListener listener) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setTextColor(primary ? Color.WHITE : C_TEXT);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btn.setTypeface(primary ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        btn.setPadding(dp(12), dp(13), dp(12), dp(13));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? C_ACCENT : C_SURFACE);
        bg.setCornerRadius(dp(10));
        if (!primary) bg.setStroke(dp(1), C_DIVIDER);
        btn.setBackground(bg);
        btn.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(10);
        row.addView(btn, lp);
    }

    private View makeHairline() {
        View v = new View(this);
        v.setBackgroundColor(C_DIVIDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private View makeInsetDivider() {
        View v = new View(this);
        v.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        v.setLayoutParams(lp);
        return v;
    }

    // ==================== ACTIONS ====================
    private boolean hasCoreSmsPermissions() {
        return checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void requestCorePermissions() {
        List<String> needed = new ArrayList<>();
        String[] perms = {
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.READ_SMS,
                Manifest.permission.READ_PHONE_STATE
        };
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (needed.isEmpty()) {
            toast("短信与卡槽权限已全部授予");
            return;
        }
        requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            renderCurrentTab();
        }
    }

    private void openAppSettings() {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        i.setData(Uri.fromParts("package", getPackageName(), null));
        startActivity(i);
    }

    private void openBatterySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            startActivity(i);
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void openImportPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "*/*"});
        startActivityForResult(i, REQ_IMPORT_JSON);
    }

    private void openExportPicker() {
        Config cfg = AppStore.loadConfig(this);
        String name = "DaggerLinker_" + (TextUtils.isEmpty(cfg.deviceName) ? "config" : cfg.deviceName) + ".json";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, REQ_EXPORT_JSON);
    }

    private void importFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            toast("剪贴板为空");
            return;
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            toast("剪贴板无文本");
            return;
        }
        CharSequence cs = clip.getItemAt(0).coerceToText(this);
        applyImportedJson(cs == null ? "" : cs.toString());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();

        if (requestCode == REQ_IMPORT_JSON) {
            try (InputStream is = getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                if (is == null) throw new IllegalStateException("无法读取文件");
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
                applyImportedJson(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            } catch (Exception e) {
                showAlert("导入失败", e.getMessage());
            }
        } else if (requestCode == REQ_EXPORT_JSON) {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IllegalStateException("无法写入文件");
                os.write(AppStore.loadConfig(this).toPrettyJson().getBytes(StandardCharsets.UTF_8));
                toast("配置已导出");
            } catch (Exception e) {
                showAlert("导出失败", e.getMessage());
            }
        }
    }

    private void applyImportedJson(String raw) {
        try {
            Config imported = AppStore.importConfigJson(this, raw);
            applyRecentsVisibility(imported.hideFromRecents);
            currentTab = TAB_OVERVIEW;
            renderCurrentTab();
            showAlert("导入成功", "设备：" + imported.deviceName +
                    "\n发件：" + imported.smtp.username +
                    "\n收件：" + TextUtils.join(", ", imported.smtp.recipients));
        } catch (Exception e) {
            showAlert("配置无效", e.getMessage());
        }
    }

    private void runTestEmail() {
        Config cfg = AppStore.loadConfig(this);
        String err = cfg.validate();
        if (err != null) {
            showAlert("配置未完成", err);
            return;
        }
        toast("正在发送测试邮件...");
        bgExecutor.execute(() -> {
            try {
                ForwardEngine.sendTestEmail(this, cfg);
                runOnUiThread(() -> {
                    renderCurrentTab();
                    showAlert("发送成功", "已发往 " + TextUtils.join(", ", cfg.smtp.recipients));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    renderCurrentTab();
                    showAlert("发送失败", e.getMessage() != null ? e.getMessage() : e.toString());
                });
            }
        });
    }

    private void runManualFlush() {
        if (!AppStore.hasPending(this)) {
            toast("队列为空");
            return;
        }
        toast("正在重试待发队列...");
        bgExecutor.execute(() -> {
            ForwardEngine.FlushResult r = ForwardEngine.flushQueue(this);
            runOnUiThread(() -> {
                renderCurrentTab();
                String msg = "成功 " + r.sentCount + " 条，剩余 " + r.remainingPendingCount + " 条";
                if (!TextUtils.isEmpty(r.lastError)) msg += "\n错误：" + r.lastError;
                showAlert("处理完成", msg);
            });
        });
    }

    private void showHistoryDetail(HistoryEntry e) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
        StringBuilder sb = new StringBuilder();
        sb.append("号码：").append(e.from).append("\n");
        sb.append("卡槽：").append(e.simInfo).append("\n");
        sb.append("状态：").append(e.success ? "成功" : "失败").append("（第 ").append(e.attempts).append(" 次尝试）\n");
        sb.append("时间：").append(sdf.format(new Date(e.processedAtMs))).append("\n\n");
        sb.append(e.preview);
        if (!TextUtils.isEmpty(e.error)) {
            sb.append("\n\n附加信息：").append(e.error);
        }
        showAlert("转发详情", sb.toString());
    }

    private void showQuickEditDialog() {
        Config cfg = AppStore.loadConfig(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(8));
        sv.addView(box);

        EditText etDevice = addInput(box, "设备名称", cfg.deviceName, false);
        EditText etHost = addInput(box, "SMTP 主机", cfg.smtp.host, false);
        EditText etPort = addInput(box, "SMTP 端口", String.valueOf(cfg.smtp.port), false);
        EditText etUser = addInput(box, "发件邮箱", cfg.smtp.username, false);
        EditText etPass = addInput(box, "邮箱授权码", cfg.smtp.password, true);
        EditText etNick = addInput(box, "发件昵称", cfg.smtp.nickname, false);
        EditText etRcpt = addInput(box, "收件邮箱（逗号分隔）", TextUtils.join(",", cfg.smtp.recipients), false);
        EditText etSubj = addInput(box, "邮件标题", cfg.template.subject, false);

        new AlertDialog.Builder(this)
                .setTitle("编辑参数")
                .setView(sv)
                .setPositiveButton("保存", (d, w) -> {
                    cfg.deviceName = etDevice.getText().toString().trim();
                    cfg.smtp.host = etHost.getText().toString().trim();
                    try {
                        cfg.smtp.port = Integer.parseInt(etPort.getText().toString().trim());
                    } catch (NumberFormatException ignored) {
                    }
                    cfg.smtp.ssl = cfg.smtp.port == 465;
                    cfg.smtp.startTls = cfg.smtp.port == 587;
                    cfg.smtp.username = etUser.getText().toString().trim();
                    cfg.smtp.password = etPass.getText().toString().trim();
                    cfg.smtp.nickname = etNick.getText().toString().trim();
                    cfg.smtp.recipients.clear();
                    for (String part : etRcpt.getText().toString().split("[,;\\s]+")) {
                        if (!part.trim().isEmpty()) cfg.smtp.recipients.add(part.trim());
                    }
                    cfg.template.subject = etSubj.getText().toString();
                    saveConfigQuiet(cfg);
                    renderCurrentTab();
                    toast("已保存");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private EditText addInput(LinearLayout parent, String label, String value, boolean isPassword) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        parent.addView(tv);
        EditText et = new EditText(this);
        et.setText(value == null ? "" : value);
        if (isPassword) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        parent.addView(et);
        return et;
    }

    private void saveConfigQuiet(Config cfg) {
        try {
            AppStore.saveConfig(this, cfg);
        } catch (Exception e) {
            toast("保存失败: " + e.getMessage());
        }
    }

    private void showAlert(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message == null ? "" : message)
                .setPositiveButton("确定", null)
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private interface OnToggle {
        void onToggle(boolean checked);
    }
}
