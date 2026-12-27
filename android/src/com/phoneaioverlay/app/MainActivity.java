package com.phoneaioverlay.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/**
 * S19 LAN Floating-Ball DeepSeek Advisor v1.3.0 Setup Screen:
 * - 100% DeepSeek-native (deepseek-chat 极速 ~2s / deepseek-reasoner 深度思考)
 * - Parallel Local CUDA Whisper ASR + Local RapidOCR Chinese Screen OCR
 * - 1-tap LAN Hot-Update (auto-checks /api/version, installs in-place over Wi-Fi in ~0.2s)
 */
public class MainActivity extends Activity {
    private static final int REQ_OVERLAY = 9001;
    private static final int REQ_CAPTURE = 9002;
    private static final int REQ_INSTALL_PERM = 9003;
    private static final int REQ_AUDIO_PERM = 9004;

    private EditText urlInput;
    private TextView modelPreviewTv;
    private TextView statusTv;
    private Button updateBtn;
    private final Map<String, Button> modeBtns = new HashMap<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean pendingInstallAfterPerm = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF0D1020);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(26), dp(18), dp(26));

        TextView title = new TextView(this);
        title.setText("✦ Antigravity Neon 悬浮助手 v" + Prefs.APP_VERSION_NAME);
        title.setTextColor(HudRenderer.COL_GOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19.5f);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("无超时异步后台执行 · 金铲铲 S19 自定义棋子/羁绊推荐 & 任意通用长需求全支持");
        sub.setTextColor(HudRenderer.COL_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(14);
        root.addView(sub, subLp);

        // Config Card
        LinearLayout cfg = new LinearLayout(this);
        cfg.setOrientation(LinearLayout.VERTICAL);
        cfg.setPadding(dp(14), dp(12), dp(14), dp(14));
        cfg.setBackground(HudRenderer.roundRect(0xFF171C33, 0xFF2EC4B6, dp(1), dp(12)));

        cfg.addView(makeLabel("电脑局域网 Antigravity 网关地址（填入电脑局域网 IP）"));
        urlInput = makeInput(Prefs.getGatewayUrl(this));
        cfg.addView(urlInput);

        // Antigravity Mode Picker
        cfg.addView(makeLabel("Antigravity Neon 档位（浮窗顶部也可一键切换）"));
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        addModeBtn(modeRow, Prefs.MODEL_FAST, "⚡ 极速 (Neon 中)");
        addModeBtn(modeRow, Prefs.MODEL_DEEP, "🧠 深度 (Neon 极高)");
        cfg.addView(modeRow);

        modelPreviewTv = new TextView(this);
        modelPreviewTv.setTextColor(0xFF2EC4B6);
        modelPreviewTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        modelPreviewTv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mpLp.topMargin = dp(8);
        cfg.addView(modelPreviewTv, mpLp);

        statusTv = new TextView(this);
        statusTv.setText("状态：正在检查局域网 Antigravity 网关...");
        statusTv.setTextColor(0xFF9BD5FF);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(8);
        cfg.addView(statusTv, stLp);

        root.addView(cfg);

        // Primary Actions
        root.addView(makePrimaryBtn("1. 测试 Antigravity 网关连通", 0xFF1E3254, 0xFF7CE0FF, this::pingGateway));
        root.addView(makePrimaryBtn("2. 开启悬浮窗权限", 0xFF233058, HudRenderer.COL_GOLD, this::requestOverlayPerm));
        root.addView(makePrimaryBtn("3. 启动 AI 悬浮球助手", HudRenderer.COL_GOLD, 0xFF0D1020, this::launchFloatingAdvisor));
        updateBtn = makePrimaryBtn("🔄 局域网一键热更新 APK（v" + Prefs.APP_VERSION_NAME + "）", 0xFF1A3644, 0xFF2ED573, this::downloadAndInstallHotUpdate);
        root.addView(updateBtn);
        root.addView(makePrimaryBtn("关闭悬浮球服务", 0xFF3A1D2E, 0xFFFF9EB5, this::stopAdvisor));

        TextView hint = new TextView(this);
        hint.setText(
                "v1.4.2 核心升级：\n"
                + "• 【彻底告别 timeout】采用异步任务 + 断网自动重连轮询，思考或执行长任务再久也不会报超时，浮窗实时显示进度与耗时（可随时点「⏹停止」）；\n"
                + "• 【不限于金铲铲】在桌面或其他 App 提长需求/开发需求，自动切通用助手完整回复；\n"
                + "• 【S19 自定义棋子推荐】取消死板 20 套模板整阵，直接给发展羁绊、主C/主坦+核心装、补抓棋子与低费替换建议。");
        hint.setTextColor(HudRenderer.COL_MUTED);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(14);
        root.addView(hint, hLp);

        sv.addView(root);
        setContentView(sv);

        refreshSelectionUi();
        pingGateway();
    }

    private void addModeBtn(LinearLayout row, String modelSlug, String label) {
        Button b = makePillBtn(label, () -> {
            Prefs.setModel(this, modelSlug);
            refreshSelectionUi();
        });
        modeBtns.put(modelSlug, b);
        row.addView(b);
    }

    private Button makePillBtn(String text, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        b.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(37), 1f);
        lp.rightMargin = dp(6);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private void refreshSelectionUi() {
        String cur = Prefs.getModel(this);
        for (Map.Entry<String, Button> e : modeBtns.entrySet()) {
            boolean active = e.getKey().equals(cur);
            e.getValue().setTextColor(active ? 0xFF0D1020 : HudRenderer.COL_TEXT);
            e.getValue().setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            e.getValue().setBackground(HudRenderer.roundRect(
                    active ? 0xFF2EC4B6 : 0xFF242D52,
                    active ? 0xFF2EC4B6 : 0xFF4B5E99, dp(1), dp(8)));
        }
        modelPreviewTv.setText("当前引擎：" + cur + "（" + Prefs.getModeShortLabel(this) + "模式）");
    }

    private int dp(float v) { return HudRenderer.dp(this, v); }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(HudRenderer.COL_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private EditText makeInput(String init) {
        EditText et = new EditText(this);
        et.setText(init);
        et.setTextColor(HudRenderer.COL_TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setPadding(dp(10), dp(7), dp(10), dp(7));
        et.setBackground(HudRenderer.roundRect(0xFF0D1020, 0xFF3D4B7A, dp(1), dp(8)));
        return et;
    }

    private Button makePrimaryBtn(String text, int bg, int fg, Runnable r) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.8f);
        b.setTypeface(null, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(HudRenderer.roundRect(bg, fg == 0xFF0D1020 ? bg : fg, dp(1), dp(10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(45));
        lp.topMargin = dp(9);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    private void savePrefs() {
        Prefs.setGatewayUrl(this, urlInput.getText().toString());
    }

    private static String httpGetString(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(7000);
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[2048];
        int n;
        while (is != null && (n = is.read(buf)) != -1) baos.write(buf, 0, n);
        conn.disconnect();
        return baos.toString("UTF-8");
    }

    private void pingGateway() {
        savePrefs();
        String base = Prefs.getGatewayUrl(this);
        statusTv.setText("正在连接 " + base + " ...");
        statusTv.setTextColor(0xFF9BD5FF);
        new Thread(() -> {
            try {
                JSONObject j = new JSONObject(httpGetString(base + "/health"));
                boolean authOk = j.optBoolean("auth_ok", false);
                String asr = j.optString("asr_device", "cuda");
                String mdl = j.optString("model", Prefs.MODEL_FAST);
                int comps = j.optInt("comp_count", 20);
                String msg = "✓ 已连上 " + j.optString("host", "PC") + " (" + j.optString("lan_ip", "") + ")\n"
                        + "引擎: Antigravity (" + mdl + ") " + (authOk ? "✓ 已就绪" : "⚠ 未登录")
                        + "\n语音加速: " + asr + "  |  视觉: 原生看图  |  阵容库: " + comps + "套";

                JSONObject ver = null;
                try { ver = new JSONObject(httpGetString(base + "/api/version")); } catch (Exception ignored) {}
                final JSONObject verFinal = ver;
                mainHandler.post(() -> {
                    statusTv.setText(msg);
                    statusTv.setTextColor(authOk ? 0xFF2ED573 : 0xFFF5C451);
                    if (verFinal != null) {
                        int remoteCode = verFinal.optInt("version_code", 0);
                        String remoteName = verFinal.optString("version_name", "");
                        if (remoteCode > Prefs.APP_VERSION_CODE && verFinal.optBoolean("apk_available", false)) {
                            updateBtn.setText("🔥 发现局域网新版 v" + remoteName + "，点此秒热更！");
                            updateBtn.setTextColor(0xFF0D1020);
                            updateBtn.setBackground(HudRenderer.roundRect(0xFF2ED573, 0xFF2ED573, dp(1), dp(10)));
                        } else {
                            updateBtn.setText("🔄 局域网热更新（当前 v" + Prefs.APP_VERSION_NAME + " Antigravity版已最新）");
                        }
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    statusTv.setText("✕ 无法连接网关：" + e.getMessage());
                    statusTv.setTextColor(0xFFFF6B81);
                });
            }
        }).start();
    }

    private void downloadAndInstallHotUpdate() {
        savePrefs();
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallAfterPerm = true;
            Toast.makeText(this, "首次热更新需允许「安装未知应用」，授权后自动拉取安装", Toast.LENGTH_LONG).show();
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQ_INSTALL_PERM);
            return;
        }
        String apkUrl = Prefs.getGatewayUrl(this) + "/api/apk?t=" + System.currentTimeMillis();
        updateBtn.setText("⏳ 正在局域网拉取最新 APK...");
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(apkUrl).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(20000);
                int code = conn.getResponseCode();
                if (code != 200) throw new RuntimeException("HTTP " + code);
                File outFile = new File(getCacheDir(), "overlay_update.apk");
                try (InputStream is = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(outFile)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) fos.write(buf, 0, n);
                }
                conn.disconnect();
                mainHandler.post(() -> {
                    updateBtn.setText("✓ 下载完成，正在调起覆盖安装...");
                    Intent install = new Intent(Intent.ACTION_VIEW);
                    install.setDataAndType(ApkFileProvider.uriForUpdateApk(), "application/vnd.android.package-archive");
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(install);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    updateBtn.setText("🔄 局域网热更新失败，点此重试");
                    Toast.makeText(this, "热更拉取失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void requestOverlayPerm() {
        savePrefs();
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "✓ 悬浮窗权限已开启", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivityForResult(i, REQ_OVERLAY);
    }

    private void launchFloatingAdvisor() {
        savePrefs();
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先开启「悬浮窗权限」", Toast.LENGTH_SHORT).show();
            requestOverlayPerm();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "请授予麦克风权限以支持「长按金球语音+截屏」", Toast.LENGTH_SHORT).show();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM);
            return;
        }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm != null) {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_PERM) {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm != null) {
                startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
            }
        }
    }

    private void stopAdvisor() {
        Intent svc = new Intent(this, FloatingAdvisorService.class);
        svc.setAction(FloatingAdvisorService.ACTION_STOP);
        startService(svc);
        Toast.makeText(this, "已关闭悬浮球", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_INSTALL_PERM && pendingInstallAfterPerm) {
            pendingInstallAfterPerm = false;
            if (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls()) {
                downloadAndInstallHotUpdate();
            }
            return;
        }
        if (requestCode == REQ_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                Intent svc = new Intent(this, FloatingAdvisorService.class);
                svc.setAction(FloatingAdvisorService.ACTION_START);
                svc.putExtra(FloatingAdvisorService.EXTRA_RESULT_CODE, resultCode);
                svc.putExtra(FloatingAdvisorService.EXTRA_RESULT_DATA, data);
                if (Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                moveTaskToBack(true);
            } else {
                Toast.makeText(this, "未授予截屏权限", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
