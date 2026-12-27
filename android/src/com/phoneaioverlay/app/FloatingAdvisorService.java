package com.phoneaioverlay.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground Service v1.2.0:
 * - Hold Gold Floating Ball (>=240ms) -> Record Voice (AAC .m4a), slide away to cancel;
 *   Release -> Automatically capture current game screenshot + send BOTH Voice + Screenshot to LAN Gateway!
 * - Single Tap Gold Floating Ball -> Toggle Show/Hide HUD (zero accidental captures!)
 * - Drag Gold Floating Ball -> Move anywhere on screen
 * - HUD Top Bar -> 1-tap Thinking Effort switcher, silent 截屏, 折叠/展开, 新局, ✕
 * - LAN Hot-Updatable WebView HUD (/hud) with instant Native HudRenderer fallback
 */
public class FloatingAdvisorService extends Service {
    public static final String ACTION_START = "com.phoneaioverlay.app.START";
    public static final String ACTION_STOP = "com.phoneaioverlay.app.STOP";
    public static final String ACTION_MOCK_PREVIEW = "com.phoneaioverlay.app.MOCK_PREVIEW";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_AUTO_CAPTURE = "auto_capture";

    private static final String CHANNEL_ID = "s19_advisor_channel";
    private static final int NOTIF_ID = 1901;

    private WindowManager wm;
    private Handler mainHandler;
    private HandlerThread workerThread;
    private Handler workerHandler;

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private int vdWidth = 0;
    private int vdHeight = 0;

    private MediaRecorder voiceRecorder;
    private File voiceFile;
    private volatile boolean isRecordingVoice = false;
    private long voiceStartMs = 0L;

    private View ballView;
    private TextView ballLabel;
    private WindowManager.LayoutParams ballParams;

    private View hudRoot;
    private LinearLayout hudCompactBox;
    private LinearLayout hudDetailBox;
    private ScrollView nativeDetailScroll;
    private WebView hotWebView;
    private boolean webHudReady = false;
    private TextView hudToggleChip;
    private TextView hudEffortChip;
    private TextView hudStopChip;
    private TextView hudStatusTv;
    private WindowManager.LayoutParams hudParams;
    private boolean hudVisible = false;
    private boolean hudExpanded = true;
    private JSONObject lastResponseJson = null;

    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile String activeJobId = null;
    private volatile boolean cancelRequested = false;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        mainHandler = new Handler(Looper.getMainLooper());
        workerThread = new HandlerThread("s19_advisor_worker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        createNotificationChannel();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notif = buildNotification();
        if (Build.VERSION.SDK_INT >= 30) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
            startForeground(NOTIF_ID, notif, fgsType);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        ensureOverlayViews();
        refreshEffortChip();

        if (ACTION_MOCK_PREVIEW.equals(action)) {
            triggerAnalyze(true, null);
            return START_NOT_STICKY;
        }

        int rc = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        boolean autoCapture = intent.getBooleanExtra(EXTRA_AUTO_CAPTURE, false);

        if (rc != 0 && data != null) {
            releaseProjection();
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm != null) {
                mediaProjection = mpm.getMediaProjection(rc, data);
                if (mediaProjection != null) {
                    mediaProjection.registerCallback(new MediaProjection.Callback() {
                        @Override
                        public void onStop() {
                            releaseProjection();
                        }
                    }, mainHandler);
                    Toast.makeText(this, "Antigravity Neon 悬浮助手 v" + Prefs.APP_VERSION_NAME + " 已就绪：长按金球说话（无超时）", Toast.LENGTH_LONG).show();
                    if (autoCapture) {
                        mainHandler.postDelayed(() -> triggerAnalyze(false, null), 300);
                    }
                }
            }
        }
        return START_NOT_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "AI 悬浮助手", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("金铲铲 S19 局域网语音+截屏 AI 军师");
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("Antigravity Neon 悬浮助手 v" + Prefs.APP_VERSION_NAME)
                .setContentText("长按金球说话+看图（无超时后台执行）· 单击显隐浮窗")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void ensureOverlayViews() {
        if (ballView == null) buildFloatingBall();
        if (hudRoot == null) buildHudPanel();
    }

    private void setBallStyle(String text, int bg, int border, int fg) {
        if (ballLabel == null) return;
        ballLabel.setText(text);
        ballLabel.setTextColor(fg);
        ballLabel.setBackground(HudRenderer.roundRect(bg, border, HudRenderer.dp(this, 2), HudRenderer.dp(this, 26)));
    }

    private boolean startVoiceRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "未授麦克风权限：请在 App 首页开启录音权限（本次将直接截屏分析）", Toast.LENGTH_SHORT).show();
            return false;
        }
        stopVoiceRecording(true);
        try {
            voiceFile = new File(getCacheDir(), "s19_voice_" + System.currentTimeMillis() + ".m4a");
            MediaRecorder mr = (Build.VERSION.SDK_INT >= 31) ? new MediaRecorder(this) : new MediaRecorder();
            mr.setAudioSource(MediaRecorder.AudioSource.MIC);
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mr.setAudioSamplingRate(16000);
            mr.setAudioEncodingBitRate(32000);
            mr.setOutputFile(voiceFile.getAbsolutePath());
            mr.prepare();
            mr.start();
            voiceRecorder = mr;
            isRecordingVoice = true;
            voiceStartMs = System.currentTimeMillis();
            return true;
        } catch (Throwable t) {
            Toast.makeText(this, "启动录音失败(" + t.getMessage() + ")，将仅截屏发送", Toast.LENGTH_SHORT).show();
            stopVoiceRecording(true);
            return false;
        }
    }

    private byte[] stopVoiceRecording(boolean discard) {
        isRecordingVoice = false;
        long durMs = System.currentTimeMillis() - voiceStartMs;
        if (voiceRecorder != null) {
            try { voiceRecorder.stop(); } catch (Throwable ignored) {}
            try { voiceRecorder.reset(); } catch (Throwable ignored) {}
            try { voiceRecorder.release(); } catch (Throwable ignored) {}
            voiceRecorder = null;
        }
        byte[] result = null;
        if (!discard && voiceFile != null && voiceFile.isFile() && durMs >= 350 && voiceFile.length() > 400) {
            try (FileInputStream fis = new FileInputStream(voiceFile);
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = fis.read(buf)) != -1) baos.write(buf, 0, n);
                result = baos.toByteArray();
            } catch (Throwable ignored) {}
        }
        if (voiceFile != null) {
            try { voiceFile.delete(); } catch (Throwable ignored) {}
            voiceFile = null;
        }
        return result;
    }

    private void buildFloatingBall() {
        int sizePx = HudRenderer.dp(this, 52);
        TextView tv = new TextView(this);
        tv.setText("按住说");
        tv.setTextColor(HudRenderer.COL_GOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(HudRenderer.roundRect(0xDC0D1020, HudRenderer.COL_GOLD, HudRenderer.dp(this, 2), sizePx / 2f));
        tv.setElevation(HudRenderer.dp(this, 6));
        ballLabel = tv;
        ballView = tv;

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        ballParams = new WindowManager.LayoutParams(
                sizePx, sizePx, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        ballParams.gravity = Gravity.TOP | Gravity.START;
        ballParams.x = HudRenderer.dp(this, 14);
        ballParams.y = HudRenderer.dp(this, 120);

        final int cancelThresholdPx = HudRenderer.dp(this, 85);

        tv.setOnTouchListener(new View.OnTouchListener() {
            int initX, initY;
            float downRawX, downRawY;
            boolean dragging;
            boolean holdTriggered;
            boolean cancelled;
            boolean hasMicStarted;

            final Runnable startHoldRunnable = () -> {
                if (!dragging) {
                    holdTriggered = true;
                    cancelled = false;
                    hasMicStarted = startVoiceRecording();
                    if (hasMicStarted) {
                        setBallStyle("🎤松手发", 0xEE9E1B32, 0xFFFF7A93, 0xFFFFFFFF);
                    } else {
                        setBallStyle("📸松手截", 0xEE223878, 0xFF7CE0FF, 0xFFFFFFFF);
                    }
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initX = ballParams.x;
                        initY = ballParams.y;
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        dragging = false;
                        holdTriggered = false;
                        cancelled = false;
                        hasMicStarted = false;
                        if (!busy.get()) {
                            mainHandler.postDelayed(startHoldRunnable, 230);
                        }
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (!holdTriggered) {
                            if (Math.abs(dx) > 14 || Math.abs(dy) > 14) {
                                dragging = true;
                                mainHandler.removeCallbacks(startHoldRunnable);
                            }
                            if (dragging) {
                                ballParams.x = initX + Math.round(dx);
                                ballParams.y = initY + Math.round(dy);
                                try { wm.updateViewLayout(ballView, ballParams); } catch (Exception ignored) {}
                            }
                        } else {
                            boolean nowCancel = Math.hypot(dx, dy) > cancelThresholdPx;
                            if (nowCancel != cancelled) {
                                cancelled = nowCancel;
                                if (cancelled) {
                                    setBallStyle("✕取消", 0xEE3B2428, 0xFFFF9EB5, 0xFFFFC2D0);
                                } else {
                                    setBallStyle(hasMicStarted ? "🎤松手发" : "📸松手截",
                                            0xEE9E1B32, 0xFFFF7A93, 0xFFFFFFFF);
                                }
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        mainHandler.removeCallbacks(startHoldRunnable);
                        if (holdTriggered) {
                            boolean discard = cancelled || (e.getAction() == MotionEvent.ACTION_CANCEL);
                            byte[] audioBytes = hasMicStarted ? stopVoiceRecording(discard) : null;
                            setBallStyle("按住说", 0xDC0D1020, HudRenderer.COL_GOLD, HudRenderer.COL_GOLD);
                            if (discard) {
                                Toast.makeText(FloatingAdvisorService.this, "已取消发送", Toast.LENGTH_SHORT).show();
                            } else {
                                triggerAnalyze(false, audioBytes);
                            }
                        } else if (!dragging && e.getAction() == MotionEvent.ACTION_UP) {
                            // Single tap: toggle HUD visibility (zero accidental screenshots!)
                            setHudVisible(!hudVisible);
                        }
                        return true;
                }
                return false;
            }
        });

        wm.addView(ballView, ballParams);
    }

    private void buildHudPanel() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(HudRenderer.roundRect(HudRenderer.BG_CARD, HudRenderer.COL_GOLD, HudRenderer.dp(this, 1.5f), HudRenderer.dp(this, 12)));
        root.setPadding(HudRenderer.dp(this, 10), HudRenderer.dp(this, 7), HudRenderer.dp(this, 10), HudRenderer.dp(this, 8));
        root.setElevation(HudRenderer.dp(this, 8));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("✦ AGY");
        title.setTextColor(HudRenderer.COL_GOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title);

        hudStatusTv = new TextView(this);
        hudStatusTv.setText("  长按金球说话");
        hudStatusTv.setTextColor(HudRenderer.COL_MUTED);
        hudStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.2f);
        header.addView(hudStatusTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        hudEffortChip = makeActionChip("⚡极速", 0xFF1A3A3A, 0xFF2EC4B6, v -> {
            Prefs.cycleMode(this);
            refreshEffortChip();
            Toast.makeText(this, "Antigravity 已切换：" + Prefs.getModeShortLabel(this) + " (" + Prefs.getModel(this) + ")", Toast.LENGTH_SHORT).show();
        });
        header.addView(hudEffortChip);
        hudStopChip = makeActionChip("⏹停止", 0xFF5A1D2A, 0xFFFF8FA3, v -> triggerCancelJob());
        hudStopChip.setVisibility(View.GONE);
        header.addView(hudStopChip);
        header.addView(makeActionChip("截屏", 0xFF233058, HudRenderer.COL_GOLD, v -> triggerAnalyze(false, null)));
        hudToggleChip = makeActionChip("折叠▴", 0xFF1F3354, 0xFF9BD5FF, v -> toggleHudExpand());
        header.addView(hudToggleChip);
        header.addView(makeActionChip("新局", 0xFF233058, 0xFF7CE0FF, v -> triggerNewGame()));
        header.addView(makeActionChip("✕", 0xFF3A1D2E, 0xFFFF9EB5, v -> setHudVisible(false)));
        root.addView(header);

        if (Prefs.useHotHud(this)) {
            try {
                hotWebView = new WebView(this);
                hotWebView.setBackgroundColor(Color.TRANSPARENT);
                WebSettings ws = hotWebView.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
                hotWebView.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        webHudReady = true;
                        if (lastResponseJson != null) pushJsonToWebView(lastResponseJson);
                    }
                });
                hotWebView.setVisibility(View.GONE);
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                wlp.topMargin = HudRenderer.dp(this, 4);
                root.addView(hotWebView, wlp);
                hotWebView.loadUrl(Prefs.getGatewayUrl(this) + "/hud?v=" + System.currentTimeMillis());
            } catch (Throwable ignored) {
                hotWebView = null;
                webHudReady = false;
            }
        }

        hudCompactBox = new LinearLayout(this);
        hudCompactBox.setOrientation(LinearLayout.VERTICAL);
        hudCompactBox.setPadding(0, HudRenderer.dp(this, 5), 0, 0);

        TextView initMsg = new TextView(this);
        initMsg.setText("长按金球说话（松手自动带当前截图发送），单击金球展开/隐藏浮窗。");
        initMsg.setTextColor(HudRenderer.COL_MUTED);
        initMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        hudCompactBox.addView(initMsg);
        root.addView(hudCompactBox);

        nativeDetailScroll = new ScrollView(this);
        nativeDetailScroll.setVerticalScrollBarEnabled(false);
        hudDetailBox = new LinearLayout(this);
        hudDetailBox.setOrientation(LinearLayout.VERTICAL);
        nativeDetailScroll.addView(hudDetailBox);
        root.addView(nativeDetailScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        hudRoot = root;
        hudRoot.setVisibility(View.GONE);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        hudParams = new WindowManager.LayoutParams(
                computeHudWidthPx(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        hudParams.gravity = Gravity.TOP | Gravity.START;
        hudParams.x = HudRenderer.dp(this, 68);
        hudParams.y = HudRenderer.dp(this, 10);

        header.setOnTouchListener(new View.OnTouchListener() {
            int initX, initY;
            float downRawX, downRawY;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initX = hudParams.x;
                        initY = hudParams.y;
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        hudParams.x = initX + Math.round(e.getRawX() - downRawX);
                        hudParams.y = initY + Math.round(e.getRawY() - downRawY);
                        try { wm.updateViewLayout(hudRoot, hudParams); } catch (Exception ignored) {}
                        return true;
                }
                return false;
            }
        });

        wm.addView(hudRoot, hudParams);
    }

    private void refreshEffortChip() {
        if (hudEffortChip != null) {
            boolean deep = Prefs.isDeepMode(this);
            hudEffortChip.setText(deep ? "🧠深度" : "⚡极速");
        }
    }

    private void pushJsonToWebView(JSONObject json) {
        if (hotWebView == null || !webHudReady) return;
        String js = "window.renderAdvice && window.renderAdvice(" + json.toString() + ");"
                + "window.setExpanded && window.setExpanded(" + (hudExpanded ? "true" : "false") + ");";
        hotWebView.evaluateJavascript(js, null);
    }

    private TextView makeActionChip(String text, int bgColor, int fgColor, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(fgColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.6f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(HudRenderer.dp(this, 6), HudRenderer.dp(this, 3), HudRenderer.dp(this, 6), HudRenderer.dp(this, 3));
        tv.setBackground(HudRenderer.roundRect(bgColor, fgColor, HudRenderer.dp(this, 0.8f), HudRenderer.dp(this, 5)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = HudRenderer.dp(this, 4);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private int computeHudWidthPx() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        int w = dm.widthPixels;
        int h = dm.heightPixels;
        if (w > h) {
            return Math.min(HudRenderer.dp(this, 520), Math.max(HudRenderer.dp(this, 380), (int) (w * 0.54f)));
        } else {
            return Math.min(HudRenderer.dp(this, 360), (int) (w * 0.90f));
        }
    }

    private void setHudVisible(boolean show) {
        hudVisible = show;
        if (hudRoot != null) {
            if (show) {
                hudParams.width = computeHudWidthPx();
                hudRoot.setVisibility(View.VISIBLE);
                applyExpandState();
                try { wm.updateViewLayout(hudRoot, hudParams); } catch (Exception ignored) {}
            } else {
                hudRoot.setVisibility(View.GONE);
            }
        }
    }

    private void toggleHudExpand() {
        hudExpanded = !hudExpanded;
        applyExpandState();
    }

    private void applyExpandState() {
        boolean usingWeb = (hotWebView != null && webHudReady && Prefs.useHotHud(this));
        if (usingWeb) {
            hotWebView.setVisibility(View.VISIBLE);
            hudCompactBox.setVisibility(View.GONE);
            nativeDetailScroll.setVisibility(View.GONE);
            hotWebView.evaluateJavascript("window.setExpanded && window.setExpanded(" + (hudExpanded ? "true" : "false") + ");", null);
        } else {
            if (hotWebView != null) hotWebView.setVisibility(View.GONE);
            hudCompactBox.setVisibility(View.VISIBLE);
            nativeDetailScroll.setVisibility(hudExpanded ? View.VISIBLE : View.GONE);
        }
        if (hudToggleChip != null) {
            hudToggleChip.setText(hudExpanded ? "折叠▴" : "展开▾");
        }
        if (hudRoot != null && hudVisible) {
            try { wm.updateViewLayout(hudRoot, hudParams); } catch (Exception ignored) {}
        }
    }

    private void setBallBusy(boolean isBusy, String text) {
        mainHandler.post(() -> {
            if (hudStopChip != null) {
                hudStopChip.setVisibility(isBusy ? View.VISIBLE : View.GONE);
            }
            if (isBusy) {
                setBallStyle(text, 0xE6223878, 0xFF4EA8DE, 0xFFFFFFFF);
                if (hudStatusTv != null) {
                    hudStatusTv.setText("  ⚡ " + Prefs.getModeShortLabel(this) + "执行中...");
                }
            } else {
                setBallStyle("按住说", 0xDC0D1020, HudRenderer.COL_GOLD, HudRenderer.COL_GOLD);
            }
        });
    }

    private void triggerCancelJob() {
        cancelRequested = true;
        final String jid = activeJobId;
        Toast.makeText(this, "正在停止当前任务...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            if (jid != null && !jid.isEmpty()) {
                try {
                    String url = Prefs.getGatewayUrl(this) + "/api/jobs/" + URLEncoder.encode(jid, "UTF-8") + "/cancel";
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(4000);
                    conn.setReadTimeout(6000);
                    conn.setDoOutput(true);
                    conn.getOutputStream().close();
                    conn.getResponseCode();
                    conn.disconnect();
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void triggerNewGame() {
        cancelRequested = true;
        if (hotWebView != null && Prefs.useHotHud(this)) {
            mainHandler.post(() -> hotWebView.loadUrl(Prefs.getGatewayUrl(this) + "/hud?v=" + System.currentTimeMillis()));
        }
        new Thread(() -> {
            try {
                String url = Prefs.getGatewayUrl(this) + "/api/new_game?model=" + URLEncoder.encode(Prefs.getModel(this), "UTF-8");
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(8000);
                conn.setDoOutput(true);
                conn.getOutputStream().close();
                int code = conn.getResponseCode();
                conn.disconnect();
                mainHandler.post(() -> {
                    Toast.makeText(this, code == 200 ? "已开启新对话（并刷新热更HUD）" : ("重置失败 HTTP " + code), Toast.LENGTH_SHORT).show();
                    if (hudStatusTv != null) hudStatusTv.setText("  🆕 新对话已重置");
                });
            } catch (Exception e) {
                mainHandler.post(() -> Toast.makeText(this, "连不上网关: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void triggerAnalyze(boolean mockMode, byte[] audioBytes) {
        if (!busy.compareAndSet(false, true)) {
            Toast.makeText(this, "上一轮还在分析中，稍等一下...", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!mockMode && mediaProjection == null) {
            busy.set(false);
            Toast.makeText(this, "录屏权限已失效，正在重新申请...", Toast.LENGTH_SHORT).show();
            Intent re = new Intent(this, CapturePermActivity.class);
            re.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(re);
            return;
        }

        if (mockMode) {
            setBallBusy(true, "测试");
            workerHandler.post(() -> {
                try { postAndRender(new byte[0], null, true); }
                finally { busy.set(false); setBallBusy(false, "按住说"); }
            });
            return;
        }

        final boolean wasHudVisible = hudVisible;
        mainHandler.post(() -> {
            if (ballView != null) ballView.setVisibility(View.INVISIBLE);
            if (hudRoot != null) hudRoot.setVisibility(View.INVISIBLE);
        });

        workerHandler.postDelayed(() -> {
            byte[] jpeg = null;
            String capErr = null;
            try { jpeg = captureCurrentScreenJpeg(); }
            catch (Exception e) { capErr = e.getMessage(); }

            final String errFinal = capErr;
            final byte[] jpegFinal = jpeg;
            mainHandler.post(() -> {
                if (ballView != null) ballView.setVisibility(View.VISIBLE);
                if (wasHudVisible && hudRoot != null) hudRoot.setVisibility(View.VISIBLE);
            });

            if (jpegFinal == null || jpegFinal.length < 100) {
                busy.set(false);
                setBallBusy(false, "按住说");
                mainHandler.post(() -> Toast.makeText(this,
                        "截屏失败(" + (errFinal == null ? "空帧" : errFinal) + ")，请重试", Toast.LENGTH_SHORT).show());
                return;
            }

            setBallBusy(true, audioBytes != null ? "听+看" : "分析中");
            try { postAndRender(jpegFinal, audioBytes, false); }
            finally { busy.set(false); setBallBusy(false, "按住说"); }
        }, 150);
    }

    private byte[] captureCurrentScreenJpeg() throws Exception {
        if (mediaProjection == null) throw new IllegalStateException("MediaProjection is null");

        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        int rawW = dm.widthPixels;
        int rawH = dm.heightPixels;
        int dpi = dm.densityDpi;

        // 1120px long-edge balances crisp item/stage OCR with super fast vision latency!
        float scale = Math.min(1.0f, 1120f / Math.max(rawW, rawH));
        int tw = Math.max(2, (Math.round(rawW * scale) / 2) * 2);
        int th = Math.max(2, (Math.round(rawH * scale) / 2) * 2);

        boolean resized = false;
        if (virtualDisplay == null) {
            imageReader = ImageReader.newInstance(tw, th, PixelFormat.RGBA_8888, 2);
            vdWidth = tw;
            vdHeight = th;
            virtualDisplay = mediaProjection.createVirtualDisplay(
                    "S19AdvisorCapture", tw, th, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(), null, workerHandler);
            resized = true;
        } else if (tw != vdWidth || th != vdHeight) {
            ImageReader oldReader = imageReader;
            imageReader = ImageReader.newInstance(tw, th, PixelFormat.RGBA_8888, 2);
            vdWidth = tw;
            vdHeight = th;
            virtualDisplay.resize(tw, th, dpi);
            virtualDisplay.setSurface(imageReader.getSurface());
            if (oldReader != null) {
                try { oldReader.close(); } catch (Exception ignored) {}
            }
            resized = true;
        }

        if (resized) Thread.sleep(210);

        Image img = null;
        for (int attempt = 0; attempt < 10; attempt++) {
            img = imageReader.acquireLatestImage();
            if (img != null) break;
            Thread.sleep(50);
        }
        if (img == null) throw new IllegalStateException("未获取到屏幕帧");

        try {
            int w = img.getWidth();
            int h = img.getHeight();
            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int rowPadding = rowStride - pixelStride * w;

            Bitmap padded = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888);
            padded.copyPixelsFromBuffer(buf);
            Bitmap cropped = (rowPadding == 0) ? padded : Bitmap.createBitmap(padded, 0, 0, w, h);
            if (cropped != padded) padded.recycle();

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            cropped.compress(Bitmap.CompressFormat.JPEG, 80, baos);
            cropped.recycle();
            return baos.toByteArray();
        } finally {
            img.close();
        }
    }

    private static String fmtElapsedShort(long sec) {
        if (sec < 60) return sec + "s";
        return (sec / 60) + "m" + String.format("%02d", sec % 60);
    }

    private void updateProgressUi(String model, long elapsedSec, String stageMsg, boolean reconnecting) {
        final String shortT = fmtElapsedShort(elapsedSec);
        mainHandler.post(() -> {
            setBallStyle(shortT, reconnecting ? 0xEE5C3B0E : 0xE6223878,
                    reconnecting ? 0xFFF5C451 : 0xFF4EA8DE, 0xFFFFFFFF);
            if (hudStatusTv != null) {
                hudStatusTv.setText(reconnecting ? ("  📶 重连中 " + shortT) : ("  ⏱ " + shortT + " · 运行中"));
            }
            if (hotWebView != null && webHudReady && Prefs.useHotHud(this)) {
                try {
                    JSONObject p = new JSONObject();
                    p.put("model", model);
                    p.put("elapsed_s", elapsedSec);
                    p.put("stage_msg", stageMsg);
                    p.put("reconnecting", reconnecting);
                    hotWebView.evaluateJavascript("window.renderProgress && window.renderProgress(" + p.toString() + ");", null);
                } catch (Exception ignored) {}
            } else {
                hudCompactBox.removeAllViews();
                hudDetailBox.removeAllViews();
                TextView tv = new TextView(this);
                tv.setText((reconnecting ? "📶 网络波动重连中 · " : "⏱ 执行中 · ") + shortT + "\n" + stageMsg);
                tv.setTextColor(0xFF9BD5FF);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                hudCompactBox.addView(tv);
            }
            setHudVisible(true);
        });
    }

    private void postAndRender(byte[] jpegBytes, byte[] audioBytes, boolean mockMode) {
        cancelRequested = false;
        activeJobId = null;
        final long startMs = System.currentTimeMillis();
        try {
            String base = Prefs.getGatewayUrl(this);
            String model = Prefs.getModel(this);
            String submitUrl = base + "/api/jobs?model=" + URLEncoder.encode(model, "UTF-8")
                    + (mockMode ? "&mock=1" : "");

            byte[] payload;
            String contentType;
            if (mockMode) {
                contentType = "image/jpeg";
                payload = "mock".getBytes(StandardCharsets.UTF_8);
            } else if (audioBytes != null && audioBytes.length > 0) {
                contentType = "application/json; charset=utf-8";
                JSONObject req = new JSONObject();
                req.put("image_b64", Base64.encodeToString(jpegBytes, Base64.NO_WRAP));
                req.put("audio_b64", Base64.encodeToString(audioBytes, Base64.NO_WRAP));
                req.put("audio_ext", ".m4a");
                payload = req.toString().getBytes(StandardCharsets.UTF_8);
            } else {
                contentType = "image/jpeg";
                payload = jpegBytes;
            }

            // Step 1: Submit async job (<200ms fast return, zero long-lived HTTP blocking!)
            HttpURLConnection conn = (HttpURLConnection) new URL(submitUrl).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(25000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", contentType);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String respText = readAll(is);
            conn.disconnect();

            JSONObject submitJson = new JSONObject(respText);
            if (!submitJson.optBoolean("ok", false)) {
                showHudError("任务提交失败：" + submitJson.optString("error", "HTTP " + code));
                return;
            }

            // Mock or instant response
            if ("done".equals(submitJson.optString("status")) && submitJson.has("result")) {
                renderFinalResult(submitJson.getJSONObject("result"), mockMode);
                return;
            }

            String jobId = submitJson.optString("job_id", "");
            if (jobId.isEmpty()) {
                showHudError("网关未返回有效 job_id");
                return;
            }
            activeJobId = jobId;
            updateProgressUi(model, 0, submitJson.optString("stage_msg", "已提交，后台执行中..."), false);

            // Step 2: Resilient polling loop (NEVER fails on transient Wi-Fi blip or long thinking!)
            String pollUrl = base + "/api/jobs/" + URLEncoder.encode(jobId, "UTF-8");
            String lastStage = "正在读取语音与屏幕画面...";
            while (true) {
                if (cancelRequested) {
                    showHudError("已停止当前任务");
                    return;
                }
                try { Thread.sleep(1300); } catch (InterruptedException ie) { return; }
                if (cancelRequested) {
                    showHudError("已停止当前任务");
                    return;
                }

                long localElapsed = Math.max(0L, (System.currentTimeMillis() - startMs) / 1000L);
                try {
                    HttpURLConnection pc = (HttpURLConnection) new URL(pollUrl).openConnection();
                    pc.setRequestMethod("GET");
                    pc.setConnectTimeout(4500);
                    pc.setReadTimeout(6500);
                    int pcode = pc.getResponseCode();
                    InputStream pis = (pcode >= 200 && pcode < 300) ? pc.getInputStream() : pc.getErrorStream();
                    String ptext = readAll(pis);
                    pc.disconnect();

                    if (pcode == 404) {
                        showHudError("网关已重启或任务不存在，请重新发送");
                        return;
                    }
                    JSONObject pj = new JSONObject(ptext);
                    String status = pj.optString("status", "running");
                    long srvElapsed = Math.round(pj.optDouble("elapsed_s", localElapsed));
                    lastStage = pj.optString("stage_msg", lastStage);

                    if ("running".equals(status)) {
                        updateProgressUi(model, Math.max(localElapsed, srvElapsed), lastStage, false);
                    } else if ("done".equals(status)) {
                        JSONObject finalRes = pj.optJSONObject("result");
                        if (finalRes == null) {
                            showHudError("任务完成但结果为空");
                        } else {
                            renderFinalResult(finalRes, mockMode);
                        }
                        return;
                    } else if ("cancelled".equals(status)) {
                        showHudError("当前任务已取消");
                        return;
                    } else {
                        showHudError("执行异常：" + pj.optString("error", "未知错误"));
                        return;
                    }
                } catch (Exception pollErr) {
                    // Network blip / app switch / screen dim: DO NOT FAIL! Keep polling cleanly!
                    updateProgressUi(model, localElapsed, lastStage, true);
                }
            }
        } catch (Exception e) {
            showHudError("连不上电脑网关（请确认电脑与手机在同一Wi-Fi）：" + e.getMessage());
        } finally {
            activeJobId = null;
        }
    }

    private void renderFinalResult(JSONObject json, boolean mockMode) {
        if (!json.optBoolean("ok", false)) {
            showHudError("网关返回错误：" + json.optString("error", "unknown"));
            return;
        }
        mainHandler.post(() -> {
            lastResponseJson = json;
            hudExpanded = true;
            HudRenderer.populateAdviceBody(this, hudCompactBox, hudDetailBox, json);
            pushJsonToWebView(json);
            if (hudStatusTv != null) {
                boolean hasAud = json.optBoolean("has_audio", false);
                long latMs = json.optLong("latency_ms", 0L);
                String tStr = latMs > 0 ? (" · " + fmtElapsedShort(latMs / 1000L)) : "";
                hudStatusTv.setText(mockMode ? "  ✓ 预览" : ("  ✓ " + (hasAud ? "🎤" : "👁") + Prefs.getModeShortLabel(this) + tStr));
            }
            setHudVisible(true);
        });
    }

    private void showHudError(String msg) {
        mainHandler.post(() -> {
            hudCompactBox.removeAllViews();
            hudDetailBox.removeAllViews();
            TextView tv = new TextView(this);
            tv.setText("⚠ " + msg);
            tv.setTextColor(0xFFFFB3C1);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            hudCompactBox.addView(tv);
            if (hotWebView != null && webHudReady) {
                hotWebView.evaluateJavascript("window.renderError && window.renderError(" + JSONObject.quote(msg) + ");", null);
            }
            if (hudStatusTv != null) hudStatusTv.setText("  ✕ 异常");
            setHudVisible(true);
        });
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "{}";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
        return baos.toString("UTF-8");
    }

    private void releaseProjection() {
        try { if (virtualDisplay != null) virtualDisplay.release(); } catch (Exception ignored) {}
        virtualDisplay = null;
        try { if (imageReader != null) imageReader.close(); } catch (Exception ignored) {}
        imageReader = null;
        try { if (mediaProjection != null) mediaProjection.stop(); } catch (Exception ignored) {}
        mediaProjection = null;
        vdWidth = 0;
        vdHeight = 0;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopVoiceRecording(true);
        releaseProjection();
        try { if (hotWebView != null) hotWebView.destroy(); } catch (Exception ignored) {}
        try { if (ballView != null) wm.removeView(ballView); } catch (Exception ignored) {}
        try { if (hudRoot != null) wm.removeView(hudRoot); } catch (Exception ignored) {}
        ballView = null;
        hudRoot = null;
        if (workerThread != null) workerThread.quitSafely();
    }
}
