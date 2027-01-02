package com.xiaoyu.codexmobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.HorizontalScrollView;
import java.util.Locale;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Codex 远程：纯原生 Android UI（不使用 WebView）。
 * 通过 HTTP + SSE 直接连接电脑端 codex-mobile 桥接服务。
 */
public class MainActivity extends Activity {
    private static final int REQ_SCAN = 1001;
    private static final int REQ_PAIR = 1002;
    private static final int REQ_FILE = 1003;
    private static final int REQ_VOICE = 1004;
    private static final int REQ_STORAGE = 1005;
    private static final int REQ_CAMERA = 1006;
    private static final int REQ_CAMERA_PERMISSION = 1007;
    private Uri capture;
    private final ExecutorService uploads = Executors.newSingleThreadExecutor();

    private static final String[] EFFORT_KEYS = {"low", "medium", "high", "xhigh", "max", "ultra", "persistent"};
    private static final Map<String, String> EFFORT_ZH = new HashMap<>();
    static {
        EFFORT_ZH.put("low", "轻度"); EFFORT_ZH.put("medium", "中"); EFFORT_ZH.put("high", "高");
        EFFORT_ZH.put("xhigh", "极高"); EFFORT_ZH.put("max", "Max"); EFFORT_ZH.put("ultra", "Ultra");
        EFFORT_ZH.put("persistent", "Persistent");
    }

    // 颜色
    private int cBg, cBg2, cCard, cCard2, cTx, cTx2, cTx3, cLine, cLine2, cUser, cPurple, cGreen, cRed;
    private boolean dark = true;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();
    private SharedPreferences prefs;

    // 连接与状态
    private String baseUrl = "", themeMode = "dark";
    private boolean online, ready, sseStarted, selecting, foreground, following = true;
    private String connectionIssue = "";
    private int snapshotVersion, eventRevision, modelRevision;
    private final Runnable retryConnect = this::loadState;
    private final Runnable checkExternal = this::refreshReadOnly;
    private final Runnable checkBridge = () -> { if (foreground && online && !ready) loadState(); };
    private volatile boolean destroyed;
    private ConnectionManager connection;
    private volatile RemoteResponse sseConn;
    private String eventCursor = "";
    private volatile long lastWire, lastResponseAt;
    private boolean liveSync, checkingTail, resettingTimeline;
    private int tailFailures, visibleItems = 64;
    private long lastTailCheck, lastDeltaAt, activitySince;
    private String activityKey = "";
    private final Runnable checkLive = this::watchLive;
    private final Runnable elapsedTick = this::tickActivity;
    private volatile int sseRun;
    private int failedAttempts;
    private final Runnable reconnectStream = this::startSse;
    private final Runnable taskCheck = this::recoverTask;
    private boolean checkingTask;
    private PendingTasks pendingTasks;
    private final Map<String,Runnable> acceptedDrafts = new HashMap<>();
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private String pendingDownloadPath, pendingDownloadName;
    private JSONObject stateObj = new JSONObject();
    private JSONObject curThread = null;
    private JSONArray modelsArr = new JSONArray();
    private JSONArray threadsArr = new JSONArray();
    private JSONArray archivedArr = new JSONArray();
    private volatile String cwd = "";
    private String userName = "我", appName = "Codex 远程", effort = "medium", model = "", currentThreadId = "";

    // 原生界面引用
    private FrameLayout root;
    private LinearLayout mainCol, msgBox, drawer, drawerList, pageBox;
    private ScrollView scroll;
    private View scrim, busyBar;
    private TextView tvTopTitle, tvTopSub, tvBusyText, tvNote, tvPageTitle, tvBrand, tvDrawerName, tvDrawerStatus, tvDrawerAvatar, tvEmptyTitle, tvEmptySub;
    private Glyph tvSend, mic, jumpLatest;
    private LinearLayout composer, composeCard, composeTools, homeNav, homeIntro, inputs, toolbarTitle, attachmentRow;
    private Glyph newButton, optionsButton, menuButton, expandButton;
    private boolean wide, sidebarPinned;
    private TextView approvalShortcut;
    private int chatWidth;
    private int glassMode;
    private boolean reduceMotion;
    private static final android.view.animation.Interpolator EASE =
            new android.view.animation.PathInterpolator(.18f,.8f,.25f,1f);
    private static final android.view.animation.Interpolator SPRING =
            new android.view.animation.PathInterpolator(.2f,1.12f,.36f,1f);
    private TextView profile;
    private LinearLayout promptRow, navContainer;
    private HorizontalScrollView fileRail;
    private static final String[][] DESTINATIONS = {
        {"library", "资料库"}, {"folder", "项目"}, {"shield", "等待确认"},
        {"photo", "图片"}, {"archive", "已归档"}, {"settings", "设置"}
    };
    private FrameLayout chatStage;
    private LinearLayout modelPill;
    private TextView composerModel, composerEffort;
    private EditText searchThreads;
    private boolean showArchived, composing, keyboardShown, home, browseMore;
    private float gestureX, gestureY;
    private boolean swipeCandidate;
    private String draftOwner = "", pickerTarget = "";
    private int selectionVersion, pageVersion, loadVersion;
    private final Map<String, Draft> drafts = new HashMap<>();
    private final Map<String,JSONObject> dirtyItems = new HashMap<>();
    private boolean framePending;
    private final List<String> shortcuts = new ArrayList<>();
    private final ExecutorService images = Executors.newFixedThreadPool(2);
    private final android.util.LruCache<String, Bitmap> thumbnails = new android.util.LruCache<String, Bitmap>(
            (int)Math.min(16 * 1024 * 1024, Runtime.getRuntime().maxMemory() / 12)) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private final Map<String, List<java.lang.ref.WeakReference<ImageView>>> waitingImages = new HashMap<>();
    private android.speech.tts.TextToSpeech speech;
    private String speaking = "";
    private Glyph speechButton;
    private long speechRequest;
    private static final class Draft {
        String text = "", mode = "", warning = "";
        int pending;
        final List<String> files = new ArrayList<>();
    }
    private Draft draft() { return drafts.computeIfAbsent(draftOwner, k -> new Draft()); }
    private EditText input;
    private Dialog sheetDlg;
    private boolean drawerOpen = false, pageOpen = false, sending = false;

    // 消息实时视图
    private final Map<String, TextView> assistantViews = new HashMap<>();
    private final Map<String, MessageRow> messageRows = new HashMap<>();
    private static final class MessageRow {
        final JSONObject item;
        final String text, kind;
        final boolean live, readOnly;
        final View row;
        final TextView body;
        MessageRow(JSONObject item, View row, TextView body, boolean live, boolean readOnly) {
            this.item=item; this.row=row; this.body=body; this.live=live; this.readOnly=readOnly;
            this.text=item.optString("text"); this.kind=item.optString("kind");
        }
        boolean matches(JSONObject other,boolean streaming,boolean locked) {
            return item==other && live==streaming && readOnly==locked &&
                    kind.equals(other.optString("kind")) && text.equals(other.optString("text"));
        }
    }
    private final Map<String, TextView> traceViews = new HashMap<>();
    private final Set<String> expandedTraces = new HashSet<>();
    private boolean renderPending = false;

    private ModelPopover modelPopover;
    private boolean syncingModel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("codex_mobile", MODE_PRIVATE);
        pendingTasks = new PendingTasks(prefs.getStringSet(PendingTasks.KEY,null),
                prefs.getString("pendingRequest",""),prefs.getString("pendingOwner",""));
        if (savedInstanceState != null) {
            pickerTarget = savedInstanceState.getString("pickOwner", "");
            String path = savedInstanceState.getString("capture");
            if (path != null) capture = Uri.parse(path);
        }
        themeMode = prefs.getString("theme", "system");
        applyColorSet();
        if (getPackageName().endsWith(".studio")) {
            if (getIntent().getBooleanExtra("wide",false))
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            practice();
            return;
        }
        DeviceProfile profile = DeviceProfile.load(prefs);
        if (profile != null && !getIntent().getBooleanExtra("practice",false)) {
            baseUrl = profile.primary();
            connection = new ConnectionManager(this, prefs, profile, () -> ui.post(this::routeChanged));
            buildUi();
            askNotification();
            loadState();
        } else {
            if (getIntent().getBooleanExtra("practice",false)) practice();
            else showWelcome(null);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        promptApproval();
        scheduleStatusCheck(); tickActivity();
    }
    @Override protected void onPause() {
        foreground = false;
        ui.removeCallbacks(checkLive); ui.removeCallbacks(elapsedTick);
        ui.removeCallbacks(checkExternal);
        ui.removeCallbacks(checkBridge);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pickOwner", pickerTarget);
        if (capture != null) out.putString("capture", capture.toString());
    }

    @Override
    protected void onDestroy() {
        if(approvalDialog!=null){approvalDialog.dismiss();approvalDialog=null;}
        destroyed = true;
        if (!lastStage.isEmpty() && !(demoMode && getIntent().getBooleanExtra("practice",false))) stopService(new Intent(this,ProgressService.class));
        ui.removeCallbacksAndMessages(null);
        closeSheet();
        ++sseRun;
        if (connection != null) connection.close();
        downloads.shutdownNow();
        stopSpeech();
        uploads.shutdownNow();
        images.shutdownNow();
        waitingImages.clear(); thumbnails.evictAll();
        io.shutdownNow();
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) thumbnails.evictAll();
    }

    @Override
    public void onBackPressed() {
        if (modelPopover != null) { modelPopover.back(); return; }
        if (sheetDlg != null && sheetDlg.isShowing()) { closeSheet(); return; }
        if (drawerOpen) { closeDrawer(); return; }
        if (pageOpen) { closePage(); return; }
        if (composing) { input.clearFocus(); setComposing(false); return; }
        if (demoMode) { exitDemo(); return; }
        super.onBackPressed();
    }

    // ==================== 基础工具 ====================
    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private int sp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }

    private void applyColorSet() {
        glassMode = prefs.getInt("surface", 0);
        reduceMotion = prefs.getBoolean("reduceMotion",false) || !android.animation.ValueAnimator.areAnimatorsEnabled();
        dark = !"light".equals(effectiveTheme());
        if (dark) {
            cBg = 0xFF212121; cBg2 = 0xFF181818; cCard = 0xFF2F2F2F; cCard2 = 0xFF393939;
            cTx = 0xFFF5F5F5; cTx2 = 0xFFD1D1D1; cTx3 = 0xFFACACAC; cLine = 0xFF3A3A3A; cLine2 = 0xFF565656;
            cUser = 0xFF303030;
        } else {
            cBg = 0xFFFFFFFF; cBg2 = 0xFFF9F9F9; cCard = 0xFFFFFFFF; cCard2 = 0xFFF3F3F3;
            cTx = 0xFF171717; cTx2 = 0xFF454545; cTx3 = 0xFF686868; cLine = 0xFFE8E8E8; cLine2 = 0xFFDADADA;
            cUser = 0xFFF4F4F4;
        }
        cPurple = dark ? 0xFF91C5FF : 0xFF1468C3; cGreen = dark ? 0xFF62D8AD : 0xFF087E62; cRed = dark ? 0xFFFF928C : 0xFFC5332A;
    }

    private String effectiveTheme() {
        if ("light".equals(themeMode)) return "light";
        if ("system".equals(themeMode)) {
            int night = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return night == android.content.res.Configuration.UI_MODE_NIGHT_YES ? "dark" : "light";
        }
        return "dark";
    }

    private void applySystemBars() {
        SystemBars.apply(getWindow(), dark, cBg, cBg);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && !destroyed) applySystemBars();
    }

    private GradientDrawable roundBg(int fill, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(1)), strokeColor);
        return g;
    }

    private GradientDrawable topRoundBg(int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        float r = dp(radiusDp);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    private GradientDrawable circleBg(int fill, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(1)), strokeColor);
        return g;
    }

    private RippleDrawable touch(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x24FFFFFF : 0x15000000),
                roundBg(fill, radius, 0), roundBg(Color.WHITE, radius, 0));
    }

    private Glyph action(String icon, String label, View.OnClickListener listener) {
        Glyph view = new Glyph(this, icon, cTx, 23);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        view.setContentDescription(label);
        view.setTooltipText(label);
        view.setBackground(touch(0, 25));
        view.setLayoutParams(llp(dp(48), dp(48)));
        view.setOnClickListener(listener);
        view.setFocusable(true);
        return view;
    }

    private LinearLayout stack(boolean vertical) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!vertical) box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    private LinearLayout.LayoutParams grow() { return new LinearLayout.LayoutParams(0, WRAP, 1f); }
    private TextView single(String label, float size, int color, boolean bold) {
        TextView tv = textView(label, size, color, bold);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }
    private static String value(JSONObject object, String key, String fallback) {
        if (object == null || object.isNull(key)) return fallback;
        String s = object.optString(key, "");
        return s.trim().isEmpty() || "null".equals(s) ? fallback : s;
    }
    private void hideKeyboard() {
        View view = getCurrentFocus();
        if (view != null) {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(view.getWindowToken(), 0);
            view.clearFocus();
        }
    }
    private void focusInput() {
        if (isReadOnly() || input == null) return;
        input.requestFocus();
        input.setSelection(input.length());
        input.post(() -> ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT));
    }
    private void onChanged(EditText box, Runnable action) {
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { action.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private TextView textView(String text, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setLineSpacing(dp(2), 1f);
        return tv;
    }

    private LinearLayout.LayoutParams llp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private LinearLayout.LayoutParams llpMargin(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }
    private FrameLayout.LayoutParams flp(int w, int h, int gravity) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h);
        p.gravity = gravity;
        return p;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private String effortLabel(String e) { return EFFORT_ZH.containsKey(e) ? EFFORT_ZH.get(e) : (e == null ? "" : e); }
    private int effortColor(String key) {
        return "ultra".equals(key) || "persistent".equals(key) ? (dark ? 0xffc5acff : 0xff674091) : cTx;
    }

    private String modelShort() { return modelShort(model); }
    private String modelShort(String model) {
        String n = model;
        for (int i = 0; i < modelsArr.length(); i++) {
            JSONObject m = modelsArr.optJSONObject(i);
            if (m != null && model.equals(m.optString("id"))) { n = value(m, "displayName", model); break; }
        }
        n = n == null ? "GPT" : n.replaceFirst("(?i)^gpt[-\\s]*", "").replace('-', ' ').trim();
        n = n.replace("__via__", " · ");
        StringBuilder sb = new StringBuilder();
        for (String part : n.split(" ")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.length() > 0 ? sb.toString() : "GPT";
    }

    private String baseName(String p) {
        if (p == null || p.isEmpty()) return "";
        String s = p.replaceAll("[\\\\/]+$", "");
        int i = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        return i >= 0 ? s.substring(i + 1) : s;
    }

    private String fmtSize(long n) {
        if (n < 1024) return n + " B";
        if (n < 1048576) return String.format("%.1f KB", n / 1024.0);
        return String.format("%.1f MB", n / 1048576.0);
    }

    private String enc(String s) { try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); } catch (Exception e) { return ""; } }

    // ==================== 配对地址 ====================
    private void openPairing(String scanned) {
        closeSheet();
        Intent it = new Intent(this, PairingActivity.class);
        if (scanned == null) it.putExtra(PairingActivity.PASTE_EXTRA, true);
        else it.putExtra(PairingActivity.URL_EXTRA, scanned);
        startActivityForResult(it, REQ_PAIR);
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return ""; }
    }

    private void startScan() {
        try {
            Intent it = new Intent(this, ScanActivity.class);
            startActivityForResult(it, REQ_SCAN);
        } catch (Exception e) { toast("无法打开扫码： " + e.getMessage()); }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCAN && resultCode == RESULT_OK && data != null) {
            String url = data.getStringExtra(PairingActivity.URL_EXTRA);
            if (PairingCode.normalize(url) != null) openPairing(url);
            else toast("二维码内容不是可用的配对地址");
            return;
        }
        if (requestCode == REQ_PAIR && resultCode == RESULT_OK && data != null) {
            String encoded = data.getStringExtra(PairingActivity.PROFILE_EXTRA);
            DeviceProfile profile = DeviceProfile.parse(encoded);
            PairingLink legacy = PairingLink.parse(data.getStringExtra(PairingActivity.URL_EXTRA));
            if (profile == null && legacy == null) return;
            SharedPreferences.Editor editor = prefs.edit();
            DeviceProfile.clearOptions(editor);
            if (profile != null) editor.putString("pairedDevice", encoded);
            else editor.putString("url",legacy.savedUrl()).putString("legacyNetwork",data.getStringExtra(PairingActivity.NETWORK_EXTRA));
            if (data.getBooleanExtra(PairingActivity.RELAY_EXTRA,false)) editor.putBoolean("relayAllowed",true);
            editor.apply();
            if(connection!=null)connection.close();
            recreate();
            return;
        }
        if ((requestCode == REQ_VOICE || requestCode == REQ_FILE || requestCode == REQ_CAMERA)
                && (!pickerTarget.equals(draftOwner) || isReadOnly())) {
            discardCapture();
            toast("对话已变化，未添加内容");
            return;
        }
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty() && input != null) {
                String cur = input.getText().toString();
                input.setText(cur + (cur.isEmpty() ? "" : " ") + list.get(0));
                input.setSelection(input.getText().length());
            }
            return;
        }
        if (requestCode == REQ_FILE && resultCode == RESULT_OK) {
            java.util.LinkedHashSet<Uri> picked = new java.util.LinkedHashSet<>();
            ClipData selected = data == null ? null : data.getClipData();
            if (data != null && data.getData() != null) picked.add(data.getData());
            if (selected != null) for (int i = 0; i < selected.getItemCount(); i++) {
                Uri item = selected.getItemAt(i).getUri();
                if (item != null) picked.add(item);
            }
            if (picked.isEmpty()) toast("没有可读取的文件，请重新选择");
            for (Uri item : picked) uploadPickedFile(item);
        }
        if (requestCode == REQ_CAMERA) {
            if (resultCode == RESULT_OK && capture != null) uploadPickedFile(capture);
            else {
                if (resultCode == RESULT_OK) toast("未能读取照片，请重新拍摄");
                discardCapture();
            }
        }
    }

    // ==================== 网络层 ====================
    private String resourcePath(String path) {
        if (!path.startsWith("/api/")) throw new IllegalArgumentException("无效的文件路径");
        return path;
    }

    private interface JsonCb { void onOk(JSONObject j); void onErr(String msg); }

    private void apiGet(final String path, final JsonCb cb) {
        if (demoMode) { offlineRequest(path,null,cb);return; }
        io.execute(() -> request("GET", path, null, cb));
    }

    private void apiPost(final String path, final JSONObject body, final JsonCb cb) {
        if (demoMode) { offlineRequest(path,body,cb);return; }
        io.execute(() -> request("POST", path, body == null ? new JSONObject() : body, cb));
    }

    private void request(String method, String path, Object body, JsonCb cb) {
        try {
            byte[] payload = body == null ? null : body instanceof byte[] ? (byte[])body : PairingCode.utf8(body.toString());
            if ((payload == null) != "GET".equals(method)) throw new java.io.IOException();
            try (RemoteResponse response = connection.open(path, payload, path.startsWith("/api/events?poll=1") ? 1800 : 60000)) {
                JSONObject json = response.json(24 * 1024 * 1024);
                if (response.status != 200 || !json.optBoolean("ok",true)) {
                    final String reason = response.status == 401 || response.status == 403 ? "设备验证失败，请核对配对、时间与中继设置" : json.optString("error", "电脑返回 HTTP " + response.status);
                    ui.post(() -> { if (!destroyed) cb.onErr(reason); });
                } else ui.post(() -> { if (!destroyed) cb.onOk(json); });
            }
        } catch (Exception | LinkageError e) {
            String message = connection != null && !connection.problem.isEmpty() ? connection.problem : "未收到电脑响应，请检查连接设置";
            ui.post(() -> { if (!destroyed) cb.onErr(message); });
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private void loadState() {
        if (destroyed || connection!=null && connection.paused()) return;
        ui.removeCallbacks(retryConnect);
        final int ticket = ++snapshotVersion, revision = eventRevision;
        apiGet("/api/state", new JsonCb() {
            @Override public void onOk(JSONObject j) {
                if (ticket != snapshotVersion || destroyed) return;
                // An in-flight HTTP snapshot may predate a complete SSE selection or new deltas.
                if (revision != eventRevision && online) { scheduleStatusCheck(); return; }
                if (j.optJSONObject("state") == null) { onErr("电脑没有返回有效状态"); return; }
                if (!sseStarted || LiveCursor.valid(value(j,"cursor",""))) eventCursor = value(j, "cursor", "");
                liveSync = j.optInt("liveSync",0) >= 1;
                resettingTimeline = false;
                showSnapshot(j);
                failedAttempts = 0;
                startSse();
                recoverTask();
                refreshThreads();
            }
            @Override public void onErr(String msg) {
                if (ticket != snapshotVersion || destroyed) return;
                if (revision != eventRevision && online) { scheduleStatusCheck(); return; }
                if (baseUrl.isEmpty()) { showWelcome(msg); return; }
                if (!sseStarted || !online) {
                    disconnected(msg);
                    if (!sseStarted && connection != null && connection.automatic()) {
                        connection.retries++;
                        ui.postDelayed(retryConnect, ConnectionManager.backoff(failedAttempts++));
                    }
                } else { toast(msg); scheduleStatusCheck(); }
            }
        });
    }
    private void disconnected(String msg) {
        pendingApprovals.clear();deferredRequests.clear();resolveRequest(shownApproval);if(!lastStage.isEmpty())stage("已断开");
        online = false;
        connectionIssue = msg;
        ui.removeCallbacks(checkLive);
        ui.removeCallbacks(checkExternal);
        ui.removeCallbacks(checkBridge);
        updateBusy();
    }
    private void showSnapshot(JSONObject snapshot) {
        ++loadVersion;
        ++modelRevision;
        online = true;
        connectionIssue = "";
        ready = snapshot.optBoolean("ready", ready);
        JSONObject state = snapshot.optJSONObject("state");
        applyState(state);
        if(state!=null)syncApprovals(state.optJSONArray("approvals"));
        curThread = snapshot.optJSONObject("thread");
        if (curThread != null) {
            String id = value(curThread, "id", "");
            if (state != null && state.has("currentThreadId") && !currentThreadId.equals(id)) curThread = null;
            else currentThreadId = id;
        }
        if (!draftOwner.equals(currentThreadId)) {
            following = true; expandedTraces.clear();
            closeSheet();
        }
        renderAll();
        scheduleStatusCheck();
    }
    private void scheduleStatusCheck() {
        ui.removeCallbacks(checkExternal);
        ui.removeCallbacks(checkBridge);
        if (destroyed || !foreground || !online) return;
        ui.removeCallbacks(checkLive);
        if (!ready) ui.postDelayed(checkBridge, 1000);
        else if (!isArchived() && isReadOnly() && (!liveSync || curThread==null || !curThread.optBoolean("externalBusy"))) ui.postDelayed(checkExternal, 650);
        if (connection != null && liveSync) ui.postDelayed(checkLive, 125);
    }
    private static long nowMs() { return android.os.SystemClock.elapsedRealtime(); }
    private void resetTimeline() {
        if (destroyed || resettingTimeline || connection==null || connection.paused()) return;
        resettingTimeline=true; eventCursor="";
        routeChanged();
    }
    // The normal path is push. Only a stalled stream uses bounded GETs, never a task submission.
    private long silenceLimit() { return watchingTask() || sending ? 360 : 925; }
    private void watchLive() {
        ui.removeCallbacks(checkLive);
        if (destroyed || !foreground || !online || !liveSync || connection==null || connection.paused()) return;
        ui.postDelayed(checkLive,100);
        long now=nowMs();
        if (!sseStarted || checkingTail || selecting || !LiveCursor.valid(eventCursor) || now-lastWire < silenceLimit() || now-lastTailCheck < 215) return;
        final int run=sseRun, version=selectionVersion;
        final String cursor=eventCursor, owner=currentThreadId;
        checkingTail=true; lastTailCheck=now;
        apiGet("/api/events?poll=1&after="+enc(cursor)+"&threadId="+enc(owner),new JsonCb(){
            private boolean current(){return run==sseRun && !destroyed && version==selectionVersion && owner.equals(currentThreadId);}
            public void onOk(JSONObject j){
                if(run!=sseRun)return;
                checkingTail=false;
                if(!current() || !foreground || selecting)return;
                tailFailures=0; lastResponseAt=nowMs();
                JSONArray frames=j.optJSONArray("frames");
                if(j.optBoolean("reset") || frames==null){if(cursor.equals(eventCursor))resetTimeline();return;}
                for(int i=0;i<frames.length() && run==sseRun;i++){
                    JSONObject f=frames.optJSONObject(i);
                    if(f==null || !LiveCursor.valid(f.optString("id"))){resetTimeline();return;}
                    receiveEvent(f.optString("type"),f.optString("data"),f.optString("id"));
                }
                if(j.optBoolean("more") && current()){lastTailCheck=0;ui.removeCallbacks(checkLive);ui.post(checkLive);}
            }
            public void onErr(String message){
                if(run!=sseRun)return;
                checkingTail=false;
                if(current() && nowMs()-lastWire>=silenceLimit() && ++tailFailures>=2 && connection.automatic())connection.reset(false);
            }
        });
    }
    private void receiveEvent(String name,String payload,String seq){
        int action=LiveCursor.action(eventCursor,seq,name);
        if(action==LiveCursor.IGNORE)return;
        if(action==LiveCursor.RESET){resetTimeline();return;}
        if("init".equals(name)||"resumed".equals(name))failedAttempts=0;
        eventCursor=LiveCursor.valid(seq)?seq:"";
        if(!handleSse(name,payload) && liveSync)resetTimeline();
    }
    private void refreshReadOnly() {
        if (!online || destroyed || !foreground || !isReadOnly() || isArchived()) return;
        final int version = selectionVersion, revision = eventRevision;
        final String id = currentThreadId;
        apiGet("/api/state", new JsonCb() {
            @Override public void onOk(JSONObject snapshot) {
                JSONObject t = snapshot.optJSONObject("thread");
                if (foreground && online && revision == eventRevision && version == selectionVersion
                        && isReadOnly() && !isArchived() && id.equals(value(t, "id", ""))
                        && id.equals(value(snapshot.optJSONObject("state"), "currentThreadId", ""))) {
                    showSnapshot(snapshot);
                } else scheduleStatusCheck();
            }
            @Override public void onErr(String msg) { scheduleStatusCheck(); }
        });
    }

    private void applyState(JSONObject st) {
        if (st == null) return;
        stateObj = st;
        cwd = value(st, "cwd", cwd);
        effort = value(st, "effort", value(st, "defaultEffort", "medium"));
        model = value(st, "model", value(st, "defaultModel", ""));
        userName = value(st, "userName", "我");
        if (userName.isEmpty()) userName = "我";
        appName = value(st, "appName", "Codex 远程");
        if (appName.isEmpty()) appName = "Codex 远程";
        JSONArray m = st.optJSONArray("models");
        if (m != null) modelsArr = m;
        JSONArray th = st.optJSONArray("threads");
        if (th != null) threadsArr = th;
        if (st.has("currentThreadId")) currentThreadId = value(st, "currentThreadId", "");
        if (st.optJSONArray("archived") != null) archivedArr = st.optJSONArray("archived");
    }

    private void refreshThreads() {
        final int ticket = ++loadVersion;
        apiGet("/api/threads", new JsonCb() {
            @Override public void onOk(JSONObject j) {
                if (ticket != loadVersion) return;
                JSONArray th = j.optJSONArray("threads");
                if (th != null) threadsArr = th;
                JSONArray ar = j.optJSONArray("archived");
                archivedArr = ar != null ? ar : new JSONArray();
                // List refreshes must never change the conversation bound to the composer.
                try { stateObj.put("threads", threadsArr); stateObj.put("archived", archivedArr); } catch (Exception ignored) {}
                updateBusy();
                if (drawerOpen || sidebarPinned) renderDrawerList();
            }
            @Override public void onErr(String msg) {
                if (ticket == loadVersion && drawerOpen) toast("无法刷新，当前显示上次的对话列表");
            }
        });
    }

    // ==================== SSE 实时流 ====================
    private void startSse() {
        if (destroyed || connection == null || connection.paused() || sseStarted) return;
        ui.removeCallbacks(reconnectStream);
        sseStarted = true;
        final int run = ++sseRun;
        final String cursor = eventCursor, owner = currentThreadId;
        lastWire=nowMs(); lastTailCheck=0; tailFailures=0; checkingTail=false;
        final String path = "/api/events?live=1" + (cursor.isEmpty() ? "" : "&after=" + enc(cursor) + "&threadId=" + enc(owner));
        io.execute(() -> {
            RemoteTransport route = null;
            RemoteResponse response = null;
            try {
                route = connection.route();
                if (destroyed || run != sseRun) return;
                response = route.open(path, null, 45000);
                if (destroyed || run != sseRun || response.status != 200 || !response.type.startsWith("text/event-stream")) return;
                sseConn = response;
                BufferedReader br = new BufferedReader(new InputStreamReader(response.stream, StandardCharsets.UTF_8));
                String line, event = null, id = "";StringBuilder data = new StringBuilder();
                while (!destroyed && run == sseRun && (line = br.readLine()) != null) {
                    if(run!=sseRun || destroyed)return;
                    lastWire=nowMs(); lastResponseAt=lastWire;
                    if (line.startsWith("event:")) event = line.substring(6).trim();
                    else if (line.startsWith("id:")) id = line.substring(3).trim();
                    else if (line.startsWith("data:")) {
                        if (data.length() > 0) data.append('\n');
                        data.append(line.substring(5).trim());
                        if (data.length() > 24*1024*1024) throw new java.io.IOException();
                    } else if (line.isEmpty()) {
                        if (event != null && data.length() > 0) {
                            final String name=event, payload=data.toString(), seq=id;
                            ui.post(() -> {
                                if (destroyed || run != sseRun) return;
                                receiveEvent(name,payload,seq);
                            });
                        }
                        event=null;id="";data.setLength(0);
                    }
                }
            } catch (Exception | LinkageError ignored) {
            } finally {
                if (response != null) response.close();
                if (response != null && sseConn == response) sseConn=null;
                final RemoteTransport finished=route;
                ui.post(() -> {
                    if (destroyed || run != sseRun) return;
                    sseStarted=false;
                    connection.streamFailed(finished);
                    disconnected(connection.problem.isEmpty()?"与电脑的连接已中断":connection.problem);
                    if (connection.automatic()) ui.postDelayed(reconnectStream,ConnectionManager.backoff(failedAttempts++));
                });
            }
        });
    }

    private void routeChanged() {
        if (destroyed || connection == null) return;
        ++sseRun; ++snapshotVersion; ++loadVersion; failedAttempts = 0; checkingTail=false; tailFailures=0;
        final RemoteResponse previous=sseConn; sseConn=null; sseStarted=false;
        if (previous!=null) io.execute(previous::close);
        ui.removeCallbacks(retryConnect); ui.removeCallbacks(reconnectStream);
        if (connection.paused()) { disconnected("自动重连已关闭，请点「重新连接」"); return; }
        disconnected("正在重新验证电脑");
        if (eventCursor.isEmpty()) loadState(); else startSse();
    }
    private void persistTasks(){
        DeviceProfile active=DeviceProfile.load(prefs);
        if(active==null || connection==null || !active.id().equals(connection.device.id()))return;
        prefs.edit().putStringSet(PendingTasks.KEY,pendingTasks.snapshot()).remove("pendingRequest").remove("pendingOwner").apply();
    }
    private void accepted(String request){
        Runnable clear=acceptedDrafts.remove(request);
        if(clear!=null)clear.run();
    }
    private void recoverTask() {
        ui.removeCallbacks(taskCheck);
        if (destroyed || connection==null || connection.paused() || !online || sending || checkingTask || connection.device.legacy!=null) return;
        final String request=pendingTasks.forStatus(currentThreadId), screen=currentThreadId;
        if (request==null) return;
        if(isBusy() && liveSync && nowMs()-lastDeltaAt<650 && !pendingTasks.isUncertain(request)){
            ui.postDelayed(taskCheck, 700);return;
        }
        checkingTask=true;
        apiGet("/api/tasks/"+request+"/status", new JsonCb(){
            private void checked(){
                checkingTask=false;
                if(!screen.equals(currentThreadId))ui.post(taskCheck);
            }
            @Override public void onOk(JSONObject data) {
                checked();
                JSONObject task=data.optJSONObject("task");
                String owner=value(task,"threadId",""), state=value(task,"status","unknown");
                if(!request.equals(value(task,"requestId","")) || "unknown".equals(state)){uncertain(request);return;}
                if(!pendingTasks.confirm(request,owner)){uncertain(request);return;}
                if("running".equals(state)||"submitting".equals(state)){
                    if("running".equals(state))accepted(request);
                    persistTasks();
                    if(online && !owner.isEmpty() && owner.equals(currentThreadId) && !isBusy()) ui.postDelayed(retryConnect,180);
                    if(screen.equals(currentThreadId))ui.postDelayed(taskCheck,900);
                    return;
                }
                if(!"completed".equals(state) && !"failed".equals(state) && !"interrupted".equals(state) && !"rejected".equals(state)){
                    uncertain(request);return;
                }
                if("completed".equals(state))accepted(request);
                acceptedDrafts.remove(request);
                pendingTasks.finish(request);persistTasks();
                if(online && !owner.isEmpty() && owner.equals(currentThreadId)) loadState();
            }
            @Override public void onErr(String reason){checked();uncertain(request);}
        });
    }
    private void uncertain(String request){
        if(pendingTasks.markUncertain(request) && request.equals(pendingTasks.forStatus(currentThreadId))){
            toast("上次提交结果未确认，未自动重发。请检查电脑上的任务。");
        }
    }
    private boolean handleSse(String ev, String data) {
        if (destroyed) return false;
        try {
            JSONObject d = new JSONObject(data);
            if (d.has("liveSync") && ("init".equals(ev)||"resumed".equals(ev))) liveSync=d.optInt("liveSync",0)>=1;
            if (d.has("threadId") && currentThreadId.equals(value(d, "threadId", "")) && !"notice".equals(ev)) {
                ++eventRevision;
                if ("delta".equals(ev) || "item".equals(ev) || "turn".equals(ev)) lastDeltaAt=nowMs();
            }
            switch (ev) {
                case "approval": acceptRequest(d); break;
                case "approvalResolved": resolveRequest(d.optString("id"));break;
                case "resumed":
                    refreshApprovals();
                    if (!currentThreadId.equals(value(d,"currentThreadId",""))) { eventCursor=""; loadState(); break; }
                    online=true; ready=d.optBoolean("ready",ready); connectionIssue="";
                    updateBusy();refreshThreads();scheduleStatusCheck();recoverTask();
                    break;
                case "init":
                    if (d.optJSONObject("state") == null) return false;
                    ++snapshotVersion;
                    ++eventRevision;
                    ui.removeCallbacks(retryConnect);
                    showSnapshot(d);
                    recoverTask();
                    if (stateObj.optJSONArray("archived") == null) refreshThreads();
                    break;
                case "bridge":
                    ready = d.optBoolean("online", false);
                    updateBusy();
                    scheduleStatusCheck();
                    if (ready) loadState();
                    break;
                case "settings":
                    if (d.has("threadId") && !currentThreadId.equals(value(d, "threadId", ""))) break;
                    ++modelRevision;
                    if (stateObj != null) {
                        if (d.has("cwd")) stateObj.put("cwd", d.opt("cwd"));
                        if (d.has("effort")) stateObj.put("effort", d.opt("effort"));
                        if (d.has("model")) stateObj.put("model", d.opt("model"));
                        if (d.has("userName")) stateObj.put("userName", d.opt("userName"));
                        if (d.has("appName")) stateObj.put("appName", d.opt("appName"));
                        if (d.optJSONArray("models") != null) stateObj.put("models", d.opt("models"));
                    }
                    applyState(stateObj);
                    applyIdentity(); updateHeader();
                    break;
                case "threads":
                    loadVersion++;
                    stateObj.put("threads", d.optJSONArray("threads"));
                    threadsArr = d.optJSONArray("threads") != null ? d.optJSONArray("threads") : new JSONArray();
                    if (d.has("archived")) {
                        archivedArr = d.optJSONArray("archived") != null ? d.optJSONArray("archived") : new JSONArray();
                        stateObj.put("archived", archivedArr);
                    }
                    updateBusy();
                    if (drawerOpen || sidebarPinned) renderDrawerList();
                    break;
                case "threadname":
                    if (curThread != null && d.optString("threadId").equals(curThread.optString("id"))) {
                        curThread.put("title", d.optString("title"));
                        updateHeader();
                    }
                    for (int i = 0; i < threadsArr.length(); i++) {
                        JSONObject th = threadsArr.optJSONObject(i);
                        if (th != null && d.optString("threadId").equals(th.optString("id"))) th.put("title", d.optString("title"));
                    }
                    for (int i = 0; i < archivedArr.length(); i++) {
                        JSONObject th = archivedArr.optJSONObject(i);
                        if (th != null && d.optString("threadId").equals(th.optString("id"))) th.put("title", d.optString("title"));
                    }
                    if (drawerOpen || sidebarPinned) renderDrawerList();
                    break;
                case "turn":
                    if(currentThreadId.equals(d.optString("threadId")))stage(d.optBoolean("busy")?"正在思考":value(d,"error","").isEmpty()?"已完成":"失败");
                    if (curThread != null && d.optString("threadId").equals(curThread.optString("id"))) {
                        curThread.put("busy", d.optBoolean("busy", false));
                        if(d.has("turnId") || d.optBoolean("busy"))curThread.put("turnId",value(d,"turnId",""));
                        if(!d.optBoolean("busy"))curThread.put("liveFiles",new JSONArray());
                        if(d.has("startedAt"))curThread.put("startedAt",d.optLong("startedAt"));
                        if (d.has("error")) { if (d.isNull("error")) curThread.remove("error"); else curThread.put("error", d.optString("error")); }
                        if (d.optBoolean("busy", false)) { following = true; curThread.put("liveFiles", new JSONArray()); }
                        renderMessages();
                        updateBusy();
                        if (!d.optBoolean("busy", false)) { refreshThreads(); recoverTask(); }
                    }
                    break;
                case "item":
                    if (curThread != null && d.optString("threadId").equals(curThread.optString("id"))) {
                        JSONObject it = d.optJSONObject("item");
                        if (it != null) {
                            String activity=it.optString("kind");
                            stage("command".equals(activity)?"执行命令":"filechange".equals(activity)?"修改文件":"assistant".equals(activity)?"生成回复":"正在思考");
                            upsertItem(curThread, it);
                            if ("assistant".equals(it.optString("kind")) && assistantViews.containsKey(itemKey(it))) queueDelta(it);
                            else scheduleRender();
                        }
                        updateBusy();
                    }
                    break;
                case "delta":
                    if (curThread != null && d.optString("threadId").equals(curThread.optString("id"))) {
                        String id = value(d,"itemId","");
                        if (id.isEmpty()) return false;
                        JSONObject it = findItem(curThread, id, value(d,"turnId",""));
                        if (it == null) {
                            String kind = value(d,"kind","assistant");
                            if (!"assistant".equals(kind) && !"command".equals(kind) && !"reasoning".equals(kind)) return false;
                            it = new JSONObject().put("id",id).put("kind",kind).put("turnId",value(d,"turnId",""));
                            if ("command".equals(kind)) it.put("status","inProgress");
                            upsertItem(curThread,it);scheduleRender();
                        }
                        String field = "output".equals(d.optString("field")) ? "output" : "text";
                        it.put(field,it.optString(field,"")+d.optString("delta",""));
                        queueDelta(it);
                    }
                    break;
                case "livefiles":
                    if (curThread != null && d.optString("threadId").equals(curThread.optString("id"))) {
                        String current=value(curThread,"turnId","");
                        if(current.isEmpty() || !current.equals(value(d,"turnId",current)) || !watchingTask())break;
                        curThread.put("liveFiles", d.optJSONArray("files") != null ? d.optJSONArray("files") : new JSONArray());
                        scheduleRender();
                    }
                    break;
                case "files":
                    if (curThread != null && d.optString("threadId").equals(curThread.optString("id"))) {
                        JSONObject fbt = curThread.optJSONObject("filesByTurn");
                        if (fbt == null) { fbt = new JSONObject(); curThread.put("filesByTurn", fbt); }
                        String completed=value(d,"turnId","");
                        if(completed.isEmpty())break;
                        fbt.put(completed, d.optJSONArray("files") != null ? d.optJSONArray("files") : new JSONArray());
                        if(completed.equals(value(curThread,"turnId","")))curThread.put("liveFiles", new JSONArray());
                        renderMessages();
                    }
                    break;
                case "notice":
                    if ((!d.has("threadId") || currentThreadId.equals(value(d, "threadId", ""))) && !value(d, "text", "").isEmpty()) toast(d.optString("text"));
                    break;
                default: break;
            }
            return true;
        } catch (Exception ignored) { return false; }
    }

    private static String itemKey(JSONObject it){
        String turn=value(it,"turnId","");
        return turn.length()+":"+turn+it.optString("id");
    }
    private JSONObject findItem(JSONObject thread, String id,String turn) {
        JSONArray items = thread.optJSONArray("items");
        if (items == null) return null;
        for (int i = items.length() - 1; i >= 0; i--) {
            JSONObject it = items.optJSONObject(i);
            if (it != null && id.equals(it.optString("id")) && (turn.isEmpty() || turn.equals(value(it,"turnId","")))) return it;
        }
        return null;
    }

    private void upsertItem(JSONObject thread, JSONObject item) {
        JSONArray items = thread.optJSONArray("items");
        if (items == null) { items = new JSONArray(); try { thread.put("items", items); } catch (Exception ignored) {} }
        for (int i = items.length() - 1; i >= 0; i--) {
            JSONObject old = items.optJSONObject(i);
            if (old != null && old.optString("id").equals(item.optString("id")) && (value(item,"turnId","").isEmpty() || itemKey(item).equals(itemKey(old)))) {
                // 保留已有文本，按合并方式更新状态
                try {
                    Iterator<String> keys = item.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        Object v = item.opt(k);
                        if (v != null && v != JSONObject.NULL) old.put(k, v);
                    }
                } catch (Exception ignored) {}
                return;
            }
        }
        items.put(item);
    }

    // ==================== 欢迎页与主界面 ====================
    private boolean demoMode;
    private OfflineChat offline;
    private int demoRun;
    private boolean demoApproval;
    private String lastStage="";
    private final java.util.LinkedHashMap<String, JSONObject> pendingApprovals=new java.util.LinkedHashMap<>();
    private Dialog approvalDialog;
    private String shownApproval="";
    private final java.util.Set<String> deferredRequests=new java.util.HashSet<>();
    private void reviewApprovals(){
        deferredRequests.clear();
        promptApproval();
    }
    private void arrive(View v) {
        v.animate().cancel();
        if (reduceMotion) { v.setAlpha(1); v.setScaleX(1); v.setScaleY(1); v.setTranslationY(0); return; }
        v.setAlpha(.45f); v.setTranslationY(dp(22));
        v.setScaleX(.976f); v.setScaleY(.976f);
        v.animate().alpha(1f).scaleX(1).scaleY(1).translationY(0).setDuration(320).setInterpolator(SPRING).start();
    }

    private LinearLayout floatingSurface(int radius) {
        if (glassMode != 2) return new GlassSurface(this,dark,glassMode==1,!reduceMotion,radius);
        LinearLayout box = stack(true);
        box.setBackground(roundBg(cCard,radius,cLine));
        return box;
    }
    private void prepareOverlay(Window window) {
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        if (Build.VERSION.SDK_INT >= 31) window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        if (Build.VERSION.SDK_INT >= 31 && glassMode == 0 && getWindowManager().isCrossWindowBlurEnabled()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.setBlurBehindRadius(dp(9));
            window.setAttributes(attrs);
        }
    }
    private void legal(){
        LinearLayout card=sheetCard("关于 Codex 远程");
        addHint(card,"© 2026 1720491553-web and Codex Mobile contributors");
        for(String name:new String[]{"LICENSE","v1.8.0-MIT.txt","Apache-2.0.txt","webrtc-sdk-MIT.txt","WebRTC-notices.txt"}){
            card.addView(makeSheetRow("folder",name,"",v->{
                try(java.io.InputStream in=getAssets().open("licenses/"+name);
                    java.util.Scanner input=new java.util.Scanner(in,"UTF-8").useDelimiter("\\A")){
                    new android.app.AlertDialog.Builder(this).setTitle(name).setMessage(input.next()).setPositiveButton("关闭",null).show();
                }catch(Exception e){toast("无法读取许可文件");}
            }));
        }
        showSheetCard(card);
    }
    private void practice(){
        demoMode=true;
        pendingTasks = new PendingTasks(null,"","");
        try{
            offline = new OfflineChat(EFFORT_KEYS);
            applyState(offline.respond("/api/state",null).getJSONObject("state"));
            online=ready=true;
            buildUi();
        }catch(org.json.JSONException error){ throw new IllegalStateException(error); }
    }
    private void exitDemo(){
        if(getIntent().getBooleanExtra("practice",false)) finish(); else recreate();
    }
    private void demoOptions(){
        LinearLayout body=sheetCard("离线模拟");
        addHint(body,"仅使用本地示例，不连接电脑，不调用模型。退出后清除模拟对话。");
        body.addView(makeSheetRow("shield","模拟任务与审批",lastStage,v->{
            closeSheet();
            if(!pendingApprovals.isEmpty()){reviewApprovals();return;}
            if (isBusy() || isReadOnly() || sending || syncingModel || selecting) { toast("请先结束当前任务或打开新对话"); return; }
            if (input.length()>0 || !draft().files.isEmpty()) {toast("请先发送或清空当前草稿");return;}
            askNotification();
            demoApproval=true;
            input.setText("创建一个示例文件，并在执行前询问我。");
            onSendClicked();
        }));
        body.addView(makeSheetRow("effort","模型与思考强度",modelShort()+" · "+effortLabel(effort),v->openModelSheet(false)));
        body.addView(makeSheetRow("settings","设置","外观与动态效果",v->openSettingsSheet()));
        body.addView(makeSheetRow("close","退出模拟","",v->{closeSheet();exitDemo();}));
        showSheetCard(body);
    }
    private void offlineRequest(String path, JSONObject body, JsonCb callback){
        ui.post(()->{
            if (destroyed) return;
            try {
                if ("/api/stop".equals(path)) {
                    ++demoRun;
                    resolveRequest("demo");
                    finishDemoTurn("已停止生成。","已停止");
                    callback.onOk(new JSONObject());
                    return;
                }
                if ("/api/approvals".equals(path)) {
                    callback.onOk(new JSONObject().put("approvals",new JSONArray(pendingApprovals.values())));
                    return;
                }
                JSONObject result=offline.respond(path,body);
                callback.onOk(result);
                if ("/api/send".equals(path)) startDemoTurn();
                else if ("/api/rename".equals(path) || "/api/archive".equals(path)) renderAll();
            } catch(org.json.JSONException e){callback.onErr(e.getMessage());}
        });
    }
    private void startDemoTurn() throws org.json.JSONException {
        int run=++demoRun;
        boolean approve=demoApproval;
        demoApproval=false;
        stage("正在思考");
        JSONObject trace=offline.add(curThread,"reasoning","正在整理示例内容。").put("status","inProgress");
        renderAll();
        ui.postDelayed(()->{
            if (destroyed || run!=demoRun || !isBusy()) return;
            try {
                trace.put("status","completed");
                if (!approve) {
                    stage("生成回复");
                    JSONObject answer=offline.add(curThread,"assistant","");
                    renderMessages();
                    streamDemo(answer,run,"这是一次**离线演示**。已在本机接收消息，电脑和模型服务均未参与。\n\n"+OfflineChat.NOTES,0);
                    return;
                }
                stage("执行命令");
                renderMessages();
                ui.postDelayed(()->{
                    if (destroyed || run!=demoRun || !isBusy()) return;
                    try{
                        boolean command=getIntent().getBooleanExtra("longPreview",false);
                        String detail=command?"echo offline-preview"+new String(new char[32]).replace("\0","\n  --example <模拟参数>"):"创建文件  ·  example.txt";
                        acceptRequest(new JSONObject().put("id","demo").put("threadId",currentThreadId).put("title",command?"执行命令":"修改文件").put("detail",detail));
                    }catch(org.json.JSONException ex){throw new IllegalStateException(ex);}
                },720);
            } catch(org.json.JSONException ex){throw new IllegalStateException(ex);}
        },620);
    }
    private void streamDemo(JSONObject item,int run,String text,int offset){
        if (destroyed || run!=demoRun || !isBusy())return;
        int end=Math.min(offset+2,text.length());
        try {
            item.put("text",text.substring(0,end));
            lastDeltaAt=nowMs();
            queueDelta(item);
            if (end==text.length()) finishDemoTurn("","已完成");
            else ui.postDelayed(()->streamDemo(item,run,text,end),32);
        }catch(org.json.JSONException ex){throw new IllegalStateException(ex);}
    }
    private void finishDemoApproval(boolean allow,boolean files) {
        if (!allow) {finishDemoTurn("已拒绝本次请求，没有执行任何操作。","已拒绝");return;}
        stage(files?"修改文件":"执行命令");
        final int run=demoRun;
        ui.postDelayed(()->{if(run==demoRun)finishDemoTurn("模拟操作已完成，没有修改真实文件。","已完成");},900);
    }
    private void finishDemoTurn(String answer,String status){
        if(destroyed || curThread==null)return;
        try{
            if(!answer.isEmpty())offline.add(curThread,"assistant",answer);
            curThread.put("busy",false);
            stage(status);
            renderAll();
            refreshThreads();
        }catch(org.json.JSONException ex){ throw new IllegalStateException(ex); }
    }
    private void askNotification(){
        if(getPackageName().endsWith(".studio"))return;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED
            && !prefs.getBoolean("askedProgress",false)){
            prefs.edit().putBoolean("askedProgress",true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},2008);
        }
    }
    private void stage(String text){
        if(destroyed)return;
        updateApprovals();
        if(!pendingApprovals.isEmpty())text="等待确认";
        if(text.equals(lastStage))return;
        if (demoMode && (getPackageName().endsWith(".studio") || getIntent().getBooleanExtra("practice",false))) {lastStage=text;return;}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)return;
        try{startForegroundService(new Intent(this,ProgressService.class).putExtra("state",text));lastStage=text;}
        catch(IllegalStateException | SecurityException ignored){}
    }
    private void updateApprovals(){
        if (approvalShortcut==null)return;
        boolean changed = (approvalShortcut.getVisibility()==View.VISIBLE) != !pendingApprovals.isEmpty();
        approvalShortcut.setVisibility(pendingApprovals.isEmpty()?View.GONE:View.VISIBLE);
        approvalShortcut.setText(pendingApprovals.size()+" 项操作等待确认");
        if(changed && following && !home && scroll!=null)approvalShortcut.post(this::toBottom);
    }
    private void acceptRequest(JSONObject data){
        String key=value(data,"id","");
        if(key.isEmpty())return;
        pendingApprovals.put(key,data);stage("等待确认");promptApproval();
    }
    private void syncApprovals(JSONArray list){
        if(list==null)return;
        pendingApprovals.clear();
        for(int i=0;i<list.length();i++){
            JSONObject item=list.optJSONObject(i);
            if(item!=null && item.has("id"))pendingApprovals.put(item.optString("id"),item);
        }
        deferredRequests.retainAll(pendingApprovals.keySet());
        updateApprovals();
        if(!pendingApprovals.containsKey(shownApproval))resolveRequest(shownApproval);
        if(!pendingApprovals.isEmpty()){stage("等待确认");promptApproval();}
    }
    private void resolveRequest(String key){
        pendingApprovals.remove(key);
        updateApprovals();
        deferredRequests.remove(key);
        if(key.equals(shownApproval) && approvalDialog!=null){approvalDialog.dismiss(); approvalDialog=null;shownApproval="";}
        if(pendingApprovals.isEmpty() && "等待确认".equals(lastStage))stage("等待电脑更新");
        ui.post(this::promptApproval);
    }
    private void promptApproval(){
        if(destroyed || !foreground || isFinishing() || approvalDialog!=null || pendingApprovals.isEmpty())return;
        JSONObject first=null;
        for(String key:pendingApprovals.keySet()){
            if(!deferredRequests.contains(key)){first=pendingApprovals.get(key);break;}
        }
        if(first==null)return;
        final JSONObject req=first;
        String id=req.optString("id");
        boolean turn="turn".equals(req.optString("scope"));
        boolean sessionWrite="session".equals(req.optString("scope"));
        boolean files=sessionWrite || "修改文件".equals(req.optString("title"));
        String session=value(req,"threadId","当前会话");
        for(int i=0;i<threadsArr.length();i++){
            JSONObject t=threadsArr.optJSONObject(i);
            if(session.equals(value(t,"id",""))){ session=value(t,"title",session); break; }
        }
        final Dialog dialog=new Dialog(this,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        approvalDialog=dialog;
        shownApproval=id;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout overlay=new FrameLayout(this);
        overlay.setBackgroundColor(dark?0x99000000:0x55000000);
        LinearLayout sheet=floatingSurface(26);
        sheet.setPadding(dp(18),dp(10),dp(18),dp(18));
        View grab=new View(this);
        grab.setBackground(roundBg(cLine2,2,0));
        LinearLayout.LayoutParams grip=llpMargin(dp(36),dp(4),0,0,0,16);
        grip.gravity=Gravity.CENTER_HORIZONTAL;
        sheet.addView(grab,grip);
        LinearLayout heading=stack(false);
        Glyph badge=new Glyph(this,"shield",cTx,23);
        badge.setBackground(circleBg(cCard2,0));
        heading.addView(badge,llpMargin(dp(40),dp(40),0,0,10,0));
        LinearLayout title=stack(true);
        TextView action=textView(turn?"授予本轮权限？":sessionWrite?"授权目录写入？":files?"允许修改文件？":"允许执行命令？",18,cTx,true);
        if(Build.VERSION.SDK_INT>=28)action.setAccessibilityHeading(true);
        title.addView(action);
        TextView subtitle=single("会话  ·  "+session,13,cTx2,false);
        subtitle.setOnClickListener(v->{subtitle.setSingleLine(false);subtitle.setText("会话  ·  "+sessionTitle(req));});
        title.addView(subtitle,llpMargin(MATCH,WRAP,0,3,0,0));
        heading.addView(title,grow());
        TextView later=textView("稍后",15,cTx2,false);
        later.setGravity(Gravity.CENTER);
        later.setBackground(touch(0,12));
        later.setOnClickListener(v->dialog.cancel());
        heading.addView(later,llp(dp(55),dp(48)));
        sheet.addView(heading);
        LinearLayout detail=stack(true);
        detail.setBackground(roundBg(dark?0xff1f1f1f:0xfff2f3f5,14,cLine));
        detail.setPadding(dp(18),dp(15),dp(18),dp(17));
        LinearLayout caption=stack(false);
        caption.addView(new Glyph(this,files?"fileEdit":"terminal",cPurple,18),llp(dp(19),dp(19)));
        caption.addView(textView(turn?"申请的权限":sessionWrite?"目录授权":files?"文件操作":"即将执行",14,cPurple,true),llpMargin(WRAP,WRAP,7,0,0,0));
        if(demoMode){
            caption.addView(new Space(this),grow());
            caption.addView(textView("仅模拟",12,cTx2,false));
        }
        detail.addView(caption);
        String raw=value(req,"detail","电脑未提供操作详情");
        TextView content=textView(raw,16,cTx,false);
        content.setTextIsSelectable(true);
        content.setLineSpacing(dp(4),1f);
        if(!files)content.setTypeface(Typeface.MONOSPACE);
        detail.addView(content,llpMargin(MATCH,WRAP,0,10,0,0));
        String context=value(req,"cwd","");
        String reason=value(req,"reason","");
        if(!context.isEmpty())detail.addView(textView("工作目录  "+context,13,cTx2,false),llpMargin(MATCH,WRAP,0,8,0,0));
        if(!reason.isEmpty() && !reason.equals(raw))detail.addView(textView(reason,14,cTx2,false),llpMargin(MATCH,WRAP,0,8,0,0));
        MaxScrollView scroller=new MaxScrollView(this,(int)(getResources().getDisplayMetrics().heightPixels*.39f));
        scroller.addView(detail);
        LinearLayout.LayoutParams bodyParams=llpMargin(MATCH,WRAP,0,22,0,15);
        bodyParams.weight=1f;
        sheet.addView(scroller,bodyParams);
        TextView hint=textView(turn?"授权仅在当前轮次有效。":sessionWrite?"在本次会话中允许写入此目录。":"授权仅对本次操作有效。",14,cTx2,false);
        sheet.addView(hint,llpMargin(MATCH,WRAP,0,0,0,20));
        LinearLayout controls=stack(false);
        TextView refuse=approvalButton("拒绝",cCard2,cRed);
        TextView allowOnce=approvalButton(turn?"允许本轮":sessionWrite?"允许本会话":"允许一次",cTx,cBg);
        controls.addView(refuse,new LinearLayout.LayoutParams(0,WRAP,1f));
        controls.addView(new Space(this),llp(dp(12),1));
        controls.addView(allowOnce,new LinearLayout.LayoutParams(0,WRAP,1.42f));
        sheet.addView(controls);
        overlay.addView(sheet,overlayBounds(500));
        dialog.setContentView(overlay);
        Window window=dialog.getWindow();
        prepareOverlay(window);
        dialog.setOnCancelListener(d->{
            if(approvalDialog==dialog){
                deferredRequests.add(id);
                shownApproval="";approvalDialog=null;
                ui.post(this::promptApproval);
                updateApprovals();
            }
        });
        View.OnClickListener choose=v->{
            if(approvalDialog!=dialog || !pendingApprovals.containsKey(id))return;
            boolean allow=v==allowOnce;
            if(demoMode){resolveRequest(id);finishDemoApproval(allow,files);return;}
            refuse.setEnabled(false);allowOnce.setEnabled(false);later.setEnabled(false);
            dialog.setCancelable(false);
            hint.setText("正在同步到电脑…");
            JSONObject body=new JSONObject();
            try{body.put("id",id).put("allow",allow);}catch(Exception ignored){}
            apiPost("/api/approval",body,new JsonCb(){
                public void onOk(JSONObject j){resolveRequest(id);}
                public void onErr(String msg){
                    if(dialog!=approvalDialog)return;
                    hint.setText("同步失败，正在核对审批状态");hint.setTextColor(cRed);
                    refuse.setEnabled(true);allowOnce.setEnabled(true);later.setEnabled(true);dialog.setCancelable(true);
                    refreshApprovals();
                }
            });
        };
        allowOnce.setOnClickListener(choose);refuse.setOnClickListener(choose);
        dialog.show();
        window.setLayout(MATCH,MATCH);
        SystemBars.apply(window,dark,dark?0xff0d0d0d:0xffaaaaaa,dark?0xff0d0d0d:0xffaaaaaa);
        arrive(sheet);
    }
    private String sessionTitle(JSONObject req){
        return value(req,"threadId","当前会话");
    }
    private TextView approvalButton(String name,int bg,int fg){
        TextView button=textView(name,16,fg,true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(54));button.setPadding(dp(8),dp(11),dp(8),dp(11));
        button.setBackground(touch(bg,28));button.setFocusable(true);
        button.setFilterTouchesWhenObscured(true);
        return button;
    }
    private void refreshApprovals(){
        apiGet("/api/approvals",new JsonCb(){
            public void onOk(JSONObject data){syncApprovals(data.optJSONArray("approvals"));}
            public void onErr(String msg){if(!pendingApprovals.isEmpty())toast("审批列表同步失败");}
        });
    }

    private void showWelcome(String err) {
        applySystemBars();
        root = new FrameLayout(this);
        root.setBackgroundColor(cBg);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(28), dp(20), dp(28), dp(28));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setLayoutParams(llp(dp(68), dp(68)));
        box.addView(icon);
        TextView title = textView(appName, 27, cTx, true);
        title.setGravity(Gravity.CENTER);
        title.setLayoutParams(llpMargin(WRAP, WRAP, 0, 18, 0, 0));
        box.addView(title);
        TextView sub = textView("在手机上继续电脑里的对话", 14, cTx2, false);
        sub.setGravity(Gravity.CENTER);
        sub.setLayoutParams(llpMargin(WRAP, WRAP, 0, 8, 0, 0));
        box.addView(sub);
        if (err != null && !err.isEmpty()) {
            TextView e = textView(err, 12.5f, cRed, false);
            e.setGravity(Gravity.CENTER);
            e.setLayoutParams(llpMargin(WRAP, WRAP, 0, 18, 0, 0));
            box.addView(e);
        }
        TextView link = textView("扫码连接电脑", 16, cBg, true);
        link.setGravity(Gravity.CENTER);
        link.setBackground(touch(cTx, 26));
        link.setOnClickListener(v -> startScan());
        box.addView(link, llpMargin(Math.min(dp(310), getResources().getDisplayMetrics().widthPixels - dp(56)), dp(52), 0, 32, 0, 0));
        TextView scan = textView("粘贴连接码", 15, cTx, false);
        scan.setGravity(Gravity.CENTER);
        scan.setBackground(roundBg(cCard, 26, cLine2));
        scan.setLayoutParams(llpMargin(link.getLayoutParams().width, dp(52), 0, 12, 0, 0));
        scan.setOnClickListener(v -> openPairing(null));
        box.addView(scan);
        TextView tip = textView("在电脑上打开 Codex 远程，启动远程服务\n连接码仅可使用一次，10 分钟内有效", 13, cTx2, false);
        tip.setGravity(Gravity.CENTER);
        tip.setLayoutParams(llpMargin(WRAP, WRAP, 0, 18, 0, 0));
        box.addView(tip);
        TextView help = textView("电脑上如何获取连接码？", 14, cTx, true);
        help.setGravity(Gravity.CENTER);
        help.setMinHeight(dp(48));
        help.setOnClickListener(v -> PairingActivity.showComputerHelp(this, dark));
        box.addView(help, llp(WRAP, WRAP));
        TextView demo=textView("体验离线模拟",15,cGreen,true);
        demo.setGravity(Gravity.CENTER); demo.setOnClickListener(v->practice());
        box.addView(demo,llp(MATCH,dp(48)));
        TextView about=textView("关于与许可",13,cTx3,false);
        about.setGravity(Gravity.CENTER); about.setOnClickListener(v->legal());
        box.addView(about,llp(MATCH,dp(44)));
        arrive(box);
        ScrollView welcome = new ScrollView(this);
        welcome.setFillViewport(true);
        box.setGravity(Gravity.CENTER);
        welcome.addView(box, new ScrollView.LayoutParams(MATCH, WRAP));
        root.addView(welcome, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);
    }

    private void rebuildThemedUi() {
        int position = input.getSelectionStart(), previousScroll = scroll.getScrollY();
        boolean atEnd = following;
        ++pageVersion;
        buildUi();
        input.setText(draft().text);
        input.setSelection(Math.max(0, Math.min(position, input.length())));
        renderAttachments();
        if (!atEnd) scroll.post(() -> scroll.scrollTo(0, previousScroll));
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        boolean changeTheme = "system".equals(themeMode) && dark != "dark".equals(effectiveTheme());
        if (!changeTheme) {
            if (input != null) adaptLayout(getResources().getDisplayMetrics().widthPixels);
            applySystemBars();
            return;
        }
        closeSheet();
        if (input != null) rebuildThemedUi();
        else { applyColorSet(); showWelcome(null); }
    }

    private void buildUi() {
        messageRows.clear();
        applyColorSet();
        applySystemBars();
        root = new FrameLayout(this);
        root.setBackgroundColor(cBg);
        wide = false;
        sidebarPinned = false;
        chatWidth = 0;
        mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setClipChildren(false);
        mainCol.setBackgroundColor(cBg);
        root.addView(mainCol, new FrameLayout.LayoutParams(MATCH, MATCH));

        drawerOpen = pageOpen = composing = keyboardShown = false;
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        LinearLayout header = stack(false);
        header.setPadding(dp(6), dp(4), dp(8), dp(4));
        menuButton = action("menu", "打开侧边栏", v -> openDrawer());
        header.addView(menuButton);
        toolbarTitle = stack(true);
        toolbarTitle.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        toolbarTitle.setPadding(dp(6),0,dp(4),0);
        toolbarTitle.setMinimumHeight(dp(48));
        toolbarTitle.setBackground(touch(0, 18));
        toolbarTitle.setOnClickListener(v -> openModelSheet(false));
        toolbarTitle.setContentDescription("选择模型和思考强度");
        LinearLayout brand = stack(false);
        tvTopTitle = single(appName, 18, cTx, true);
        brand.addView(tvTopTitle, new LinearLayout.LayoutParams(WRAP, WRAP, 1f));
        brand.addView(new Glyph(this, "down", cTx3, 14), llpMargin(dp(18), dp(18), 3, 0, 0, 0));
        toolbarTitle.addView(brand, llp(WRAP, WRAP));
        tvTopSub = single("正在连接", 12, cTx3, false);
        toolbarTitle.addView(tvTopSub, llp(WRAP, WRAP));
        header.addView(toolbarTitle, grow());
        if (demoMode) {
            TextView badge = single("离线模拟", 12, cGreen, false);
            badge.setBackground(touch(dark ? 0xff1e3a32 : 0xffe6f6ee, 16));
            badge.setPadding(dp(10),dp(5),dp(10),dp(5));
            badge.setOnClickListener(v -> demoOptions());
            header.addView(badge, llpMargin(WRAP,WRAP,2,0,4,0));
        }
        newButton = action("compose", "新建对话", v -> newThread());
        header.addView(newButton);
        optionsButton = action("more", "对话选项", v -> openMoreSheet());
        header.addView(optionsButton);
        profile = textView("我", 15, Color.WHITE, true);
        profile.setGravity(Gravity.CENTER);
        profile.setBackground(touch(0xFF157B68, 24));
        profile.setContentDescription("个人资料与设置");
        profile.setOnClickListener(v -> openSettingsSheet());
        header.addView(profile, llpMargin(dp(34), dp(34), 6,0,6,0));
        mainCol.addView(header, llp(MATCH, WRAP));
        busyBar = buildBusyBar();
        busyBar.setVisibility(View.GONE);
        mainCol.addView(busyBar, llp(MATCH, WRAP));
        approvalShortcut = single("",14,cTx,true);
        approvalShortcut.setGravity(Gravity.CENTER);
        approvalShortcut.setBackground(touch(cCard2,12));
        approvalShortcut.setOnClickListener(v -> reviewApprovals());
        mainCol.addView(approvalShortcut,llpMargin(MATCH,dp(44),16,0,16,4));
        updateApprovals();
        chatStage = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        msgBox = stack(true);
        msgBox.setPadding(dp(18), dp(8), dp(18), dp(10));
        scroll.addView(msgBox, new ScrollView.LayoutParams(MATCH, WRAP));
        chatStage.addView(scroll, flp(MATCH, MATCH, Gravity.TOP));
        jumpLatest = action("latest", "回到最新消息", v -> { following = true; toBottom(); });
        jumpLatest.setVisibility(View.GONE);
        jumpLatest.setBackground(touch(cCard, 24));
        jumpLatest.setElevation(dp(4));
        FrameLayout.LayoutParams jump = flp(dp(48), dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        jump.bottomMargin = dp(10);
        chatStage.addView(jumpLatest, jump);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (home) return;
            invalidateGlass();
            following = scrollEnd() - y < dp(64);
            jumpLatest.setVisibility(following ? View.GONE : View.VISIBLE);
        });
        mainCol.addView(chatStage, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        composer = stack(true);
        composer.setGravity(Gravity.CENTER_HORIZONTAL);
        composer.setClipChildren(false);
        composer.setClipToPadding(false);
        composer.setPadding(dp(13), dp(8), dp(13), dp(10));
        composer.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{cBg & 0x00ffffff,cBg & 0xafffffff,cBg,cBg}));
        composeCard = floatingSurface(27);
        composeCard.setClickable(true);
        composeCard.setElevation(dp(dark ? 1 : 3));
        composeCard.setPadding(dp(5), dp(3), dp(5), dp(4));
        fileRail = new HorizontalScrollView(this);
        fileRail.setHorizontalScrollBarEnabled(false);
        attachmentRow = stack(false);
        fileRail.addView(attachmentRow, new HorizontalScrollView.LayoutParams(WRAP, WRAP));
        fileRail.setVisibility(View.GONE);
        composeCard.addView(fileRail, llp(MATCH, WRAP));
        inputs = stack(false);
        inputs.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(this);
        input.setHint("有问题，尽管问");
        input.setContentDescription("输入消息");
        input.setHintTextColor(cTx3);
        input.setTextColor(cTx);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        input.setBackground(null);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setMaxLines(5);
        input.setMinHeight(dp(48));
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setPadding(dp(14), dp(11), dp(6), dp(7));
        input.setOnKeyListener((v,key,event) -> {
            if (key != KeyEvent.KEYCODE_ENTER || event.isShiftPressed() || event.getDeviceId() < 0) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0
                    && !isBusy() && tvSend.isEnabled() && (input.length()>0 || !draft().files.isEmpty())) onSendClicked();
            return true;
        });
        input.setOnFocusChangeListener((v, focused) -> setComposing(focused));
        input.setOnClickListener(v -> setComposing(true));
        onChanged(input, () -> { draft().text = input.getText().toString(); updateSendButton(); });
        inputs.addView(input, grow());
        expandButton = action("expand", "展开输入框", v -> expandDraft());
        expandButton.setIcon("expand", cTx3, 0);
        inputs.addView(expandButton);
        composeCard.addView(inputs, llp(MATCH, WRAP));
        composeTools = stack(false);
        composeTools.addView(action("add", "添加文件与工具", v -> openPlusSheet()));
        mic = action("mic", "语音输入", v -> startVoice());
        inputs.addView(mic, inputs.getChildCount()-1, llp(dp(42),dp(48)));
        FrameLayout pillSlot = new FrameLayout(this);
        modelPill = stack(false);
        modelPill.setOnClickListener(v -> openModelSheet(true));
        modelPill.setBackground(touch(dark ? 0xff444448 : 0xffeff0f2, 22));
        modelPill.setPadding(dp(11),0,dp(11),0);
        modelPill.setFocusable(true);
        composerModel = single("", 13.5f, cTx, false);
        composerEffort = single("", 13.5f, cTx, false);
        composerEffort.setPadding(dp(5),0,0,0);
        modelPill.addView(composerModel,new LinearLayout.LayoutParams(WRAP,WRAP,1));
        modelPill.addView(composerEffort,llp(WRAP,WRAP));
        pillSlot.addView(modelPill,flp(WRAP,Math.max(dp(35),sp(23)),Gravity.END | Gravity.CENTER_VERTICAL));
        composeTools.addView(pillSlot,new LinearLayout.LayoutParams(0,Math.max(dp(48),sp(25)),1));
        tvSend = action("send", "发送消息", v -> onSendClicked());
        composeTools.addView(tvSend,llpMargin(dp(48),dp(48),4,0,0,0));
        composeCard.addView(composeTools, llp(MATCH, WRAP));
        composer.addView(composeCard, llp(MATCH, WRAP));
        tvNote = textView("", 11.5f, cTx3, false);
        tvNote.setGravity(Gravity.CENTER);
        composer.addView(tvNote, llpMargin(MATCH, WRAP, 0, 6, 0, 0));
        mainCol.addView(composer, llp(MATCH, WRAP));
        composer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (v == composer) { alignComposer(); invalidateGlass(); }
        });
        msgBox.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> invalidateGlass());
        homeIntro = stack(true);
        homeIntro.setGravity(Gravity.CENTER_HORIZONTAL);
        promptRow = stack(false);
        promptRow.setGravity(Gravity.CENTER);
        HorizontalScrollView prompts = new HorizontalScrollView(this);
        prompts.setHorizontalScrollBarEnabled(false);
        prompts.addView(promptRow, new HorizontalScrollView.LayoutParams(WRAP, WRAP));
        homeIntro.addView(prompts, llp(WRAP, WRAP));
        mainCol.addView(homeIntro, new LinearLayout.LayoutParams(MATCH, 0, .82f));
        homeNav = stack(true);
        homeNav.setClipChildren(false);
        homeNav.setClipToPadding(false);
        homeNav.setGravity(Gravity.CENTER_HORIZONTAL);
        homeNav.setPadding(0,0,0,dp(4));
        navContainer = stack(false);
        navContainer.setGravity(Gravity.CENTER);
        homeNav.addView(navContainer, llp(WRAP, WRAP));
        readShortcuts();
        rebuildNav();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                boolean shown = insets.isVisible(android.view.WindowInsets.Type.ime());
                if (keyboardShown && !shown && input.hasFocus() && sheetDlg == null && hasWindowFocus()) input.clearFocus();
                if (shown != keyboardShown) { keyboardShown = shown; updateHome(); }
            }
            return v.onApplyWindowInsets(insets);
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (v != root) return;
            if (r-l != or-ol) adaptLayout(r-l);
            if (Build.VERSION.SDK_INT < 30) {
                boolean shown = getResources().getDisplayMetrics().heightPixels - (b - t) > dp(150);
                if (keyboardShown && !shown && input.hasFocus() && sheetDlg == null) input.clearFocus();
                if (shown != keyboardShown) { keyboardShown = shown; updateHome(); }
            }
            sizeInput();
            if (keyboardShown && !home && following) toBottom();
        });
        chatStage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> fitGreeting());

        // 抽屉遮罩与抽屉
        scrim = new View(this);
        scrim.setBackgroundColor(dark ? 0x88000000 : 0x47000000);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer());
        root.addView(scrim, new FrameLayout.LayoutParams(MATCH, MATCH));
        drawer = buildDrawer();
        drawer.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(Math.min(dp(460), (int) (getResources().getDisplayMetrics().widthPixels * .88f)), MATCH);
        dlp.gravity = Gravity.START;
        root.addView(drawer, dlp);

        // 全屏页面（资料库/项目）
        pageBox = new LinearLayout(this);
        pageBox.setOrientation(LinearLayout.VERTICAL);
        pageBox.setClickable(true);
        pageBox.setBackgroundColor(cBg);
        pageBox.setVisibility(View.GONE);
        root.addView(pageBox, new FrameLayout.LayoutParams(MATCH, MATCH));
        pageOpen = false;

        setContentView(root);
        root.requestFocus();
        adaptLayout(getResources().getDisplayMetrics().widthPixels);
        renderAll();
    }

    private void adaptLayout(int width) {
        if (width <= 0 || drawer == null) return;
        boolean desktop = width >= dp(800) || width >= dp(620) && getResources().getConfiguration().screenHeightDp <= 450;
        if (wide != desktop || chatWidth == 0) {
            drawerOpen = false;
            wide = desktop;
            sidebarPinned = wide && !prefs.getBoolean("sidebarCollapsed", false);
            drawer.animate().cancel();
            scrim.animate().cancel();
            mainCol.animate().cancel();
            mainCol.setTranslationX(0); mainCol.setScaleX(1); mainCol.setScaleY(1);
            drawer.setTranslationX(0);
            drawer.setVisibility(sidebarPinned ? View.VISIBLE : View.GONE);
            scrim.setVisibility(View.GONE);
            if (!pageOpen) mainCol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            if (sidebarPinned) renderDrawerList();
        }
        int panel = wide ? Math.min(dp(268), (int)(width*.36f)) : Math.min(dp(344), (int)(width*.87f));
        FrameLayout.LayoutParams side = (FrameLayout.LayoutParams)drawer.getLayoutParams();
        if (side.width != panel) { side.width=panel; drawer.setLayoutParams(side); }
        int offset = sidebarPinned ? panel : 0;
        FrameLayout.LayoutParams main = (FrameLayout.LayoutParams)mainCol.getLayoutParams();
        if (main.leftMargin != offset) { main.leftMargin=offset; mainCol.setLayoutParams(main); }
        chatWidth = width - offset;
        menuButton.setVisibility(sidebarPinned ? View.GONE : View.VISIBLE);
        menuButton.setIcon(wide ? "sidebar":"menu", cTx, 0);
        composerEffort.setMaxWidth(Math.max(dp(72),(chatWidth-dp(155))*2/3));
        int gutter = Math.max(dp(13), (chatWidth-dp(740))/2);
        composer.setPadding(gutter,dp(8),gutter,dp(10));
        int textGutter = Math.max(dp(20), (chatWidth-dp(704))/2);
        msgBox.setPadding(textGutter,dp(10),textGutter,dp(12));
        boolean shortPanel = wide && getResources().getConfiguration().screenHeightDp <= 450;
        for(int i=0; i<drawerShortcuts.getChildCount()-1;i++){
            View child=drawerShortcuts.getChildAt(i);
            child.setVisibility(shortPanel && i>0 && i<3 ? View.GONE : View.VISIBLE);
        }
        updateHeader();
        updateHome();
    }

    private View buildBusyBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(5), dp(16), dp(5));
        bar.setBackgroundColor(cBg);
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        pb.setIndeterminateTintList(ColorStateList.valueOf(cTx2));
        bar.addView(pb, llp(dp(16), dp(16)));
        tvBusyText = textView("正在思考…", 12, cTx2, false);
        tvBusyText.setSingleLine(true);
        tvBusyText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tvBusyText.setLayoutParams(llpMargin(0, WRAP, 8, 0, 0, 0));
        ((LinearLayout.LayoutParams) tvBusyText.getLayoutParams()).weight = 1f;
        bar.addView(tvBusyText);
        return bar;
    }

    private void invalidateGlass() {
        if (composeCard instanceof GlassSurface && !home) ((GlassSurface)composeCard).contentChanged();
        if (modelPopover != null && modelPopover.panel instanceof GlassSurface)
            ((GlassSurface)modelPopover.panel).contentChanged();
    }
    private void alignComposer() {
        if (composer == null || composeCard == null) return;
        int overlap = home || isReadOnly() || glassMode == 2 ? 0 : composer.getHeight();
        if (composeCard instanceof GlassSurface) ((GlassSurface)composeCard).over(overlap > 0 ? msgBox : null);
        LinearLayout.LayoutParams layout = (LinearLayout.LayoutParams)composer.getLayoutParams();
        if (layout.topMargin == -overlap) return;
        layout.topMargin = -overlap;
        composer.setLayoutParams(layout);
        scroll.setPadding(0,0,0,overlap);
        FrameLayout.LayoutParams jump = (FrameLayout.LayoutParams)jumpLatest.getLayoutParams();
        jump.bottomMargin = dp(8)+overlap;
        jumpLatest.setLayoutParams(jump);
        if (following && !home) toBottom();
    }
    private int scrollEnd() {
        return Math.max(0,msgBox.getHeight()+scroll.getPaddingBottom()-scroll.getHeight());
    }
    private final Runnable followLatest = () -> {
        if (following && !home && scroll != null) scroll.scrollTo(0,scrollEnd());
    };
    private void toBottom() {
        scroll.removeCallbacks(followLatest);
        scroll.post(followLatest);
    }

    private void sizeInput() {
        if (root == null || root.getHeight() == 0 || input == null) return;
        // The textbox scrolls internally. Always reserve the toolbar, attachment rail and IME space.
        int fixed = dp(60 + 26 + 20) + (fileRail.getVisibility() == View.VISIBLE ? dp(56) : 0)
                + (composeTools.getVisibility() == View.VISIBLE ? dp(48) : 0)
                + (tvNote.getVisibility() == View.VISIBLE ? Math.max(dp(24), tvNote.getHeight()) : 0)
                + (busyBar.getVisibility() == View.VISIBLE ? dp(29) : 0);
        int lines = Math.min(5, Math.max(1, (root.getHeight() - fixed - dp(40)) / Math.max(1, input.getLineHeight())));
        if (input.getMaxLines() != lines) input.setMaxLines(lines);
    }
    private void fitGreeting() {
        if (!home || tvEmptyTitle == null) return;
        int available = chatStage.getHeight() - msgBox.getPaddingTop() - msgBox.getPaddingBottom();
        int title = tvEmptyTitle.getLineHeight() * Math.max(1, tvEmptyTitle.getLineCount()) + dp(25);
        boolean project = !composing && !cwd.isEmpty() && available >= title + dp(38);
        tvEmptySub.setVisibility(project ? View.VISIBLE : View.GONE);
        tvEmptyTitle.setVisibility(available < title ? View.INVISIBLE : View.VISIBLE);
    }

    private void setComposing(boolean expanded) {
        composing = expanded;
        updateHome();
    }

    private void updateHome() {
        if (homeNav == null) return;
        boolean idle = home && !keyboardShown;
        homeIntro.setVisibility(idle ? View.VISIBLE : View.GONE);
        profile.setVisibility(home && !sidebarPinned && !demoMode ? View.VISIBLE : View.GONE);
        optionsButton.setVisibility(home ? View.GONE : View.VISIBLE);
        newButton.setVisibility(!sidebarPinned && !home ? View.VISIBLE : View.GONE);
        composeTools.setVisibility(!isReadOnly() ? View.VISIBLE : View.GONE);
        tvNote.setVisibility(!home || !online || !ready ? View.VISIBLE : View.GONE);
        msgBox.setGravity(home ? Gravity.CENTER_HORIZONTAL | (idle ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL) : Gravity.TOP);
        if (home) {
            jumpLatest.setVisibility(View.GONE);
            fitGreeting();
        }
        updateSendButton();
        alignComposer();
    }

    private void expandDraft() {
        final String owner = draftOwner;
        LinearLayout card = sheetCard("编辑消息");
        EditText editor = makeInput("输入消息", input.getText().toString());
        editor.setSingleLine(false);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setMinLines(6);
        editor.setMaxLines(15);
        editor.setSelection(editor.length());
        card.addView(editor, llpMargin(MATCH, WRAP, 0, 0, 0, 14));
        TextView done = makePrimary("完成");
        done.setOnClickListener(v -> {
            if (!owner.equals(draftOwner) || isReadOnly()) { closeSheet(); return; }
            input.setText(editor.getText());
            closeSheet(); focusInput();
        });
        card.addView(done, llp(MATCH, WRAP));
        showSheetCard(card);
        editor.requestFocus();
        sheetDlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void readShortcuts() {
        shortcuts.clear();
        for (String id : prefs.getString("home.shortcuts", "").split(",")) {
            if (shortcuts.size() >= 2) break;
            for (String[] dest : DESTINATIONS) if (dest[0].equals(id) && !shortcuts.contains(id)) shortcuts.add(id);
        }
    }
    private void toggleShortcut(String id) {
        boolean removed = shortcuts.remove(id);
        if (!removed) {
            if (shortcuts.size() >= 2) { toast("最多固定两项，长按已固定的工具可移除"); return; }
            shortcuts.add(id);
        }
        prefs.edit().putString("home.shortcuts", TextUtils.join(",", shortcuts)).apply();
        rebuildNav();
        if (browseMore) showDestinations();
        toast(removed ? "已从侧栏移除" : "已固定到侧栏");
    }
    private void rebuildNav() {
        navContainer.removeAllViews();
        for (String id : shortcuts) for (String[] d : DESTINATIONS) if (id.equals(d[0]))
            navItem(id, d[1], false, v -> destination(id));
        navItem("grid", "更多", false, v -> showDestinations());
        homeNav.setVisibility(shortcuts.isEmpty() ? View.GONE : View.VISIBLE);
    }
    private void navItem(String id, String label, boolean selected, View.OnClickListener click) {
        LinearLayout tab = stack(true);
        tab.setGravity(Gravity.CENTER);
        tab.setBackground(touch(selected ? (dark ? 0xFF3C3C3C : 0xFFEFEFEF) : 0, 30));
        tab.setSelected(selected);
        Glyph glyph = new Glyph(this, id, cTx, 23);
        glyph.setSelected(selected);
        tab.addView(glyph, llp(dp(27), dp(26)));
        TextView caption = single(label, 12, cTx, selected);
        caption.setGravity(Gravity.CENTER);
        caption.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tab.addView(caption, llp(MATCH, WRAP));
        tab.setOnClickListener(click);
        if (shortcuts.contains(id)) tab.setOnLongClickListener(v -> { toggleShortcut(id); return true; });
        int width = Math.min(dp(77), (getResources().getDisplayMetrics().widthPixels - dp(70)) / (shortcuts.size() + 1));
        int height = Math.max(dp(56), dp(36) + caption.getLineHeight());
        navContainer.addView(tab, llp(width, height));
    }
    private void destination(String id) {
        closeSheet();
        switch (id) {
            case "library": openLibraryPage(); break;
            case "photo": openLibraryPage(1); break;
            case "folder": openProjectsPage(); break;
            case "shield": closeSheet();refreshApprovals();reviewApprovals();break;
            case "archive": showArchived = true; openDrawer(); break;
            case "settings": openSettingsSheet(); break;
        }
    }
    private void showDestinations() {
        LinearLayout card = sheetCard("更多");
        for (int i = 0; i < DESTINATIONS.length; i+=2) {
            LinearLayout row = stack(false);
            for (int j = i; j < i+2; j++) {
                String[] d = DESTINATIONS[j];
                LinearLayout tile = stack(true);
                tile.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                tile.setPadding(dp(16), dp(11), dp(12), dp(11));
                tile.setBackground(touch(cCard2, 20));
                LinearLayout icons = stack(false);
                icons.addView(new Glyph(this, d[0], cTx, 24), llp(dp(27), dp(27)));
                icons.addView(new Space(this), grow());
                boolean pinned = shortcuts.contains(d[0]);
                if (pinned) icons.addView(new Glyph(this, "pin", cPurple, 17), llp(dp(22), dp(22)));
                tile.addView(icons, llp(MATCH, WRAP));
                tile.addView(single(d[1], 15, cTx, true), llpMargin(MATCH, WRAP, 0, 9, 0, 0));
                tile.setOnClickListener(v -> destination(d[0]));
                tile.setOnLongClickListener(v -> { toggleShortcut(d[0]); return true; });
                LinearLayout.LayoutParams lp = llpMargin(0, WRAP, 4, 4, 4, 4);
                lp.weight = 1;
                row.addView(tile, lp);
            }
            card.addView(row, llp(MATCH, WRAP));
        }
        addHint(card, "长按工具可固定到侧栏，最多两项。再次长按即可移除。");
        card.addView(makeSheetRow("more", "对话选项", "新建对话、刷新连接或更换电脑", v -> openMoreSheet()));
        showSheetCard(card);
        browseMore = true;
    }

    // ==================== 抽屉 ====================
    private LinearLayout drawerTabs, drawerShortcuts;
    private ScrollView drawerScroll;

    private EditText searchBox(LinearLayout host, String hint, Runnable changed) {
        LinearLayout wrap = stack(false);
        wrap.setBackground(roundBg(dark ? 0xFF292929 : 0xFFEFEFEF, 25, 0));
        wrap.setPadding(dp(14), 0, 0, 0);
        wrap.addView(new Glyph(this, "search", cTx3, 20), llp(dp(24), dp(24)));
        EditText field = makeInput(hint, "");
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setBackground(null);
        field.setHintTextColor(cTx3);
        field.setOnEditorActionListener((v, action, event) -> { hideKeyboard(); return true; });
        field.setContentDescription(hint);
        field.setMinHeight(dp(48));
        wrap.addView(field, grow());
        Glyph clear = action("close", "清空搜索", v -> field.setText(""));
        clear.setVisibility(View.GONE);
        wrap.addView(clear);
        onChanged(field, () -> { clear.setVisibility(field.length() == 0 ? View.GONE : View.VISIBLE); changed.run(); });
        host.addView(wrap, llpMargin(MATCH, WRAP, 2, 4, 2, 8));
        return field;
    }

    private GlassTabs tabs(String[] labels, int chosen, java.util.function.IntConsumer change) {
        return new GlassTabs(this,labels,chosen,dark,glassMode,reduceMotion,change);
    }

    private LinearLayout buildDrawer() {
        LinearLayout d = stack(true);
        d.setBackgroundColor(cBg2);
        d.setPadding(dp(12), dp(6), dp(12), dp(4));
        d.setClickable(true);
        d.setFocusableInTouchMode(true);
        LinearLayout top = stack(false);
        top.setPadding(dp(6), 0, 0, 0);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        top.addView(icon, llpMargin(dp(32), dp(32), 0, 0, 8, 0));
        tvBrand = single(appName, 18, cTx, true);
        top.addView(tvBrand, grow());
        top.addView(action("sidebar", "收起侧边栏", v -> { if (wide) pinSidebar(false); else closeDrawer(); }));
        d.addView(top, llp(MATCH, dp(54)));
        drawerShortcuts = stack(true);
        drawerScroll = new ScrollView(this);
        searchThreads = searchBox(d, "搜索对话或项目", () -> {
            drawerShortcuts.setVisibility(searchThreads.length() == 0 ? View.VISIBLE : View.GONE);
            renderDrawerList(); drawerScroll.scrollTo(0, 0);
        });
        drawerShortcuts.addView(makeDrawerRow("compose", "新建对话", v -> newThread()));
        drawerShortcuts.addView(makeDrawerRow("library", "资料库", v -> openLibraryPage()));
        drawerShortcuts.addView(makeDrawerRow("folder", "项目", v -> openProjectsPage()));
        drawerShortcuts.addView(makeDrawerRow("grid", "更多工具", v -> showDestinations()));
        drawerShortcuts.addView(homeNav,llp(MATCH,WRAP));
        drawerTabs = stack(false);
        drawerList = stack(true);
        LinearLayout content = stack(true);
        content.addView(drawerShortcuts,llp(MATCH,WRAP));
        content.addView(drawerTabs,llpMargin(MATCH,WRAP,0,8,0,5));
        content.addView(drawerList,llp(MATCH,WRAP));
        drawerScroll.addView(content, new ScrollView.LayoutParams(MATCH, WRAP));
        drawerScroll.setVerticalScrollBarEnabled(false);
        d.addView(drawerScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        View separator = new View(this); separator.setBackgroundColor(cLine);
        d.addView(separator, llp(MATCH, 1));
        LinearLayout foot = stack(false);
        foot.setBackground(touch(0, 16));
        foot.setPadding(dp(6), dp(11), dp(8), dp(11));
        foot.setContentDescription("打开设置");
        foot.setOnClickListener(v -> { closeDrawer(); openSettingsSheet(); });
        tvDrawerAvatar = textView("我", 15, Color.WHITE, true);
        tvDrawerAvatar.setGravity(Gravity.CENTER);
        tvDrawerAvatar.setBackground(circleBg(0xFF157B68, 0));
        foot.addView(tvDrawerAvatar, llp(dp(38), dp(38)));
        LinearLayout acct = stack(true);
        acct.setPadding(dp(12), 0, dp(6), 0);
        tvDrawerName = single(userName, 15, cTx, true);
        tvDrawerStatus = single("连接中…", 12, cTx3, false);
        acct.addView(tvDrawerName); acct.addView(tvDrawerStatus);
        foot.addView(acct, grow());
        foot.addView(new Glyph(this, "settings", cTx, 22), llp(dp(28), dp(30)));
        d.addView(foot, llp(MATCH, WRAP));
        return d;
    }

    private View makeDrawerRow(String icon, String label, View.OnClickListener click) {
        LinearLayout row = stack(false);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(10), dp(7), dp(10), dp(7));
        row.setBackground(touch(0, 14));
        row.setOnClickListener(click);
        row.addView(new Glyph(this, icon, cTx, 22), llp(dp(25), dp(25)));
        TextView tx = single(label, 15.5f, cTx, false);
        tx.setPadding(dp(13), 0, 0, 0);
        row.addView(tx, grow());
        return row;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (modelPopover != null) return super.dispatchTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            gestureX = event.getX(); gestureY = event.getY();
            swipeCandidate = drawer != null && !pageOpen && !composing && !wide && (drawerOpen || gestureX <= dp(32));
        } else if (action == MotionEvent.ACTION_MOVE && swipeCandidate) {
            float dx = event.getX() - gestureX, dy = Math.abs(event.getY() - gestureY);
            if (dy > dp(24) || event.getPointerCount() != 1) swipeCandidate = false;
            else if ((drawerOpen ? -dx : dx) > dp(56) && Math.abs(dx) > dy * 2) {
                swipeCandidate = false;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
                if (drawerOpen) closeDrawer(); else openDrawer();
                return true;
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void pinSidebar(boolean pinned) {
        sidebarPinned = pinned;
        prefs.edit().putBoolean("sidebarCollapsed",!pinned).apply();
        drawer.animate().cancel();
        drawer.setVisibility(View.VISIBLE);
        adaptLayout(root.getWidth());
        if (pinned) {
            renderDrawerList();
            drawer.setTranslationX(-drawer.getLayoutParams().width);
        }
        drawer.animate().translationX(pinned ? 0 : -drawer.getLayoutParams().width)
                .setDuration(reduceMotion?0:300).setInterpolator(EASE)
                .withEndAction(() -> { if (!sidebarPinned && !drawerOpen) drawer.setVisibility(View.GONE); }).start();
        mainCol.setTranslationX((pinned?-1:1)*dp(72));
        mainCol.animate().translationX(0).setDuration(reduceMotion?0:320).setInterpolator(EASE).start();
    }
    private void openDrawer() {
        if (drawer == null || drawerOpen) return;
        hideKeyboard();
        if (searchThreads.length() > 0) searchThreads.setText("");
        if (wide) {
            if (!sidebarPinned) pinSidebar(true); else renderDrawerList();
            return;
        }
        renderDrawerList();
        refreshThreads();
        drawerOpen = true;
        mainCol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        drawer.setVisibility(View.VISIBLE);
        drawer.requestFocus();
        drawer.setTranslationX(-drawer.getLayoutParams().width);
        drawer.animate().translationX(0).setDuration(reduceMotion?0:320).setInterpolator(EASE).start();
        if (!reduceMotion) mainCol.animate().translationX(dp(22)).scaleX(.975f).scaleY(.975f).setDuration(310).setInterpolator(EASE).start();
        scrim.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(reduceMotion?0:240).setInterpolator(EASE).start();
    }

    private void closeDrawer() {
        if (drawer == null || !drawerOpen) return;
        hideKeyboard();
        drawerOpen = false;
        showArchived = false;
        if (!pageOpen) mainCol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        mainCol.animate().translationX(0).scaleX(1).scaleY(1).setDuration(reduceMotion?0:280).setInterpolator(EASE).start();
        drawer.animate().translationX(-drawer.getLayoutParams().width).setDuration(reduceMotion?0:240).setInterpolator(EASE).withEndAction(() -> { if (!drawerOpen && !sidebarPinned) drawer.setVisibility(View.GONE); }).start();
        scrim.animate().alpha(0f).setDuration(reduceMotion?0:240).setInterpolator(EASE).withEndAction(() -> { if (!drawerOpen) scrim.setVisibility(View.GONE); }).start();
    }

    private void renderDrawerList() {
        if (drawerList == null) return;
        drawerList.removeAllViews();
        drawerTabs.removeAllViews();
        drawerTabs.setPadding(dp(11),0,dp(4),0);
        drawerTabs.addView(single(showArchived ? "已归档" : "最近对话",13,cTx3,true),grow());
        TextView toggle=single(showArchived?"返回对话":"归档",13,cTx2,false);
        toggle.setGravity(Gravity.CENTER);
        toggle.setBackground(touch(0,12));
        toggle.setOnClickListener(v->{ showArchived=!showArchived; renderDrawerList(); arrive(drawerList); });
        drawerTabs.addView(toggle,llp(dp(68),dp(42)));
        String query = searchThreads.getText().toString().trim().toLowerCase(Locale.ROOT);
        JSONArray rows = showArchived ? archivedArr : threadsArr;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject th = rows.optJSONObject(i);
            if (th == null || value(th, "id", "").isEmpty()) continue;
            String text = value(th, "title", "新对话") + " " + value(th, "cwd", "");
            if (!text.toLowerCase(Locale.ROOT).contains(query)) continue;
            drawerList.addView(makeThreadRow(th, showArchived), llpMargin(MATCH, WRAP, 0, 0, 0, 2));
        }
        if (drawerList.getChildCount() == 0) {
            addEmptyHint(drawerList, "search", query.isEmpty() ? (showArchived ? "还没有归档对话" : "还没有对话") : "未找到匹配的对话", query.isEmpty() ? "" : "可以尝试其他标题或项目名");
        }
    }

    private void addEmptyHint(LinearLayout parent, String icon, String title, String hint) {
        LinearLayout center = stack(true); center.setGravity(Gravity.CENTER);
        center.setPadding(dp(12), dp(36), dp(12), dp(24));
        center.addView(new Glyph(this, icon, cTx3, 28), llp(dp(42), dp(42)));
        center.addView(textView(title, 16, cTx, true));
        if (!hint.isEmpty()) center.addView(textView(hint, 13, cTx3, false), llpMargin(WRAP, WRAP, 0, 8, 0, 0));
        parent.addView(center, llp(MATCH, WRAP));
    }

    private LinearLayout makeThreadRow(final JSONObject th, final boolean archived) {
        final String id = th.optString("id");
        boolean cur = !archived && (id.equals(currentThreadId) || (curThread != null && id.equals(curThread.optString("id"))));
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(11), dp(4), 0, dp(4));
        item.setBackground(touch(cur ? (dark ? 0xFF303030 : 0xFFEAEAEA) : 0, 12));
        item.setMinimumHeight(dp(46));
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = textView(value(th, "title", "新对话"), 15, cTx, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        item.addView(name, grow());
        String sub = baseName(value(th, "cwd", ""));
        if (sub.isEmpty()) sub = "未知项目";
        String thEff = th.optString("effort", "");
        if (!thEff.isEmpty() && !"null".equals(thEff)) sub += " · " + effortLabel(thEff);
        if (th.optBoolean("busy", false)) sub += " · 运行中";
        if (archived) sub = "已归档 · " + sub;
        item.setTooltipText(sub);
        if (th.optBoolean("busy")) item.addView(single("运行中",11,cGreen,false));
        Glyph more = action("more","对话操作，"+name.getText(),v->openThreadActionsSheet(th,archived));
        more.setIcon("more",cTx3,0);
        item.addView(more,llp(dp(42),dp(40)));
        item.setOnClickListener(v -> { closeDrawer(); if (!id.equals(currentThreadId)) switchThread(id); });
        item.setOnLongClickListener(v -> { openThreadActionsSheet(th, archived); return true; });
        return item;
    }

    private void openThreadActionsSheet(JSONObject th, final boolean archived) {
        final String id = th.optString("id");
        LinearLayout card = sheetCard(th.optString("title", "对话"));
        if (!archived && (th.optBoolean("busy") || id.equals(currentThreadId) && (isReadOnly() || isBusy()))) {
            addHint(card, "对话仍在运行，完成后可重命名或归档。");
        } else if (archived) {
            card.addView(makeSheetRow("restore", "取消归档", "移回正常对话列表，电脑端同步恢复", v -> { closeSheet(); archiveThread(id, false); }));
        } else {
            card.addView(makeSheetRow("rename", "重命名", "修改对话标题", v -> renameDialog(id, value(th, "title", "新对话"))));
            card.addView(makeSheetRow("archive", "归档对话", "移到「已归档」，电脑端同步隐藏", v -> { closeSheet(); archiveThread(id, true); }));
        }
        showSheetCard(card);
    }

    private void renameDialog(String id, String title) {
        LinearLayout card = sheetCard("重命名对话");
        EditText name = makeInput("对话标题", title);
        name.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(60) });
        card.addView(name, llpMargin(MATCH, WRAP, 0, 0, 0, 12));
        TextView confirm = makePrimary("保存");
        confirm.setOnClickListener(v -> {
            String next = name.getText().toString().trim();
            if (next.isEmpty()) { name.setError("请输入对话标题"); return; }
            final Dialog dialog = sheetDlg;
            JSONObject body = new JSONObject();
            try { body.put("threadId", id); body.put("title", next); } catch (Exception ignored) {}
            v.setEnabled(false);
            apiPost("/api/rename", body, new JsonCb() {
                @Override public void onOk(JSONObject j) {
                    if (sheetDlg == dialog) closeSheet();
                    refreshThreads();
                }
                @Override public void onErr(String msg) { v.setEnabled(true); toast(msg); }
            });
        });
        card.addView(confirm, llp(MATCH, WRAP));
        showSheetCard(card);
    }

    private void archiveThread(final String threadId, final boolean archived) {
        if (archived && threadId.equals(currentThreadId) && (isBusy() || isReadOnly() || sending)) {
            toast("任务仍在运行，完成后再归档"); return;
        }
        final int version = selectionVersion;
        JSONObject body = new JSONObject();
        try { body.put("threadId", threadId); body.put("archived", archived); } catch (Exception ignored) {}
        apiPost("/api/archive", body, new JsonCb() {
            @Override public void onOk(JSONObject j) {
                JSONObject state = j.optJSONObject("state");
                if (version == selectionVersion && threadId.equals(currentThreadId) && state != null) {
                    String selected = value(state, "currentThreadId", "");
                    if (archived && selected.isEmpty()) {
                        applyState(state);
                        curThread = null; following = true; expandedTraces.clear();
                        renderAll();
                    } else if (!archived && threadId.equals(selected)) {
                        // Only a fresh snapshot can distinguish an archive from a still-running desktop task.
                        loadState();
                    }
                }
                refreshThreads();
                toast(archived ? "已归档，电脑端同步" : "已取消归档");
            }
            @Override public void onErr(String msg) { toast("操作失败：" + msg); }
        });
    }

    // ==================== 状态刷新 ====================
    private void applyIdentity() {
        if (tvTopTitle == null) return;
        tvBrand.setText(appName);
        tvDrawerName.setText(userName);
        String u = userName.trim();
        String initial = u.isEmpty() ? "我" : u.substring(0, u.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
        tvDrawerAvatar.setText(initial); profile.setText(initial);
        if (tvEmptyTitle != null) tvEmptyTitle.setText(greeting());
        if (tvEmptySub != null) { tvEmptySub.setText(baseName(cwd)); fitGreeting(); }
        updateComposerNote();
    }

    private String greeting() {
        return "我".equals(userName) ? "有什么可以帮你？" : "你好，" + userName;
    }

    private void updateComposerNote() {
        if (tvNote == null) return;
        String note = !online ? (connectionIssue.isEmpty() ? "正在连接电脑 · 连接设置" : connection!=null && !connection.automatic() ? "连接中断 · 连接设置" : "连接中断，正在重试 · 连接设置")
                : !ready ? "正在等待电脑就绪" : isArchived() ? "归档对话仅供查看，可在对话选项中取消归档"
                : isReadOnly() ? "电脑端正在处理，进度会自动同步" : "请核实重要信息。";
        tvNote.setText(note);
        tvNote.setVisibility(!home || !online || !ready ? View.VISIBLE : View.GONE);
        tvNote.setMinHeight(isReadOnly() || !online ? dp(48) : 0);
        tvNote.setOnClickListener(!online ? v -> openConnectionSheet() : isArchived() ? v -> openMoreSheet()
                : isReadOnly() ? v -> refreshReadOnly() : null);
    }
    private void updateHeader() {
        if (tvTopSub == null) return;
        String shortName = modelShort();
        String title = sidebarPinned && !model.isEmpty() ? shortName : appName;
        if(!TextUtils.equals(tvTopTitle.getText(),title))tvTopTitle.setText(title);
        String sub = sidebarPinned ? value(curThread,"title",baseName(cwd)) : shortName;
        if (!online) sub = connectionIssue.isEmpty() ? "正在连接" : connection!=null && !connection.automatic() ? "连接已中断" : "正在重新连接";
        else if (!ready) sub = "电脑未就绪";
        else if (isArchived()) sub = "已归档 · 只读";
        else if (isReadOnly()) sub = "电脑端处理中 · 只读";
        if(!TextUtils.equals(tvTopSub.getText(),sub))tvTopSub.setText(sub);
        toolbarTitle.setContentDescription("选择模型和思考强度，" + title+"，"+sub);
        if (!TextUtils.equals(composerModel.getText(),shortName)) composerModel.setText(shortName);
        String label = effortLabel(effort);
        if (!TextUtils.equals(composerEffort.getText(),label)) composerEffort.setText(label);
        composerEffort.setTextColor(effortColor(effort));
        modelPill.setContentDescription("模型，"+shortName+"，思考强度，"+label);
        if (modelPopover != null) modelPopover.onSettingsChanged();
        if (demoMode) tvDrawerStatus.setText("离线模拟");
        else if (!online) tvDrawerStatus.setText("连接已中断");
        else if (!ready) tvDrawerStatus.setText("电脑未就绪");
        else if (isBusy()) tvDrawerStatus.setText("正在处理任务…");
        else tvDrawerStatus.setText("已连接" + (baseName(cwd).isEmpty() ? "" : " · " + baseName(cwd)));
        if (tvEmptySub != null) { tvEmptySub.setText(baseName(cwd)); fitGreeting(); }
        updateComposerNote();
    }

    private boolean isReadOnly() {
        return isArchived() || (curThread == null ? !currentThreadId.isEmpty()
                : curThread.optBoolean("readOnly") || curThread.optBoolean("externalBusy"));
    }
    private boolean isArchived() {
        if (curThread != null && curThread.optBoolean("archived", false)) return true;
        if (currentThreadId.isEmpty()) return false;
        for (int i = 0; i < archivedArr.length(); i++)
            if (currentThreadId.equals(value(archivedArr.optJSONObject(i), "id", ""))) return true;
        return false;
    }

    private void bindDraft() {
        if (draftOwner.equals(currentThreadId)) return;
        ++selectionVersion;
        ++snapshotVersion;
        ++loadVersion;
        ++modelRevision;
        stopSpeech();
        hideKeyboard();
        draftOwner = currentThreadId; visibleItems=64;
        if(pendingTasks.forStatus(currentThreadId)!=null)ui.post(taskCheck);
        input.setText(draft().text);
        input.setSelection(input.length());
        renderAttachments();
    }
    private void renderAttachments() {
        if (attachmentRow == null) return;
        attachmentRow.removeAllViews();
        Draft d = draft();
        if (!d.mode.isEmpty()) addAttachment(d.mode, "globe", () -> { d.mode = ""; renderAttachments(); });
        for (String path : d.files) {
            addAttachment(baseName(path), isImageName(path) ? "photo" : "file", () -> { d.files.remove(path); renderAttachments(); });
        }
        if (!d.warning.isEmpty()) addAttachment(d.warning, "file", () -> { d.warning = ""; renderAttachments(); });
        if (d.pending > 0) {
            TextView busy = textView("正在上传 " + d.pending + " 个文件…", 13, cTx2, false);
            busy.setGravity(Gravity.CENTER);
            attachmentRow.addView(busy, llpMargin(WRAP, dp(48), 12, 0, 12, 0));
        }
        fileRail.setVisibility(attachmentRow.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        updateSendButton();
    }
    private void addAttachment(String title, String icon, Runnable remove) {
        LinearLayout chip = stack(false);
        chip.setBackground(roundBg(dark ? 0xFF383838 : 0xFFF0F3F7, 18, 0));
        chip.setPadding(dp(12), 0, 0, 0);
        chip.addView(new Glyph(this, icon, cPurple, 19), llp(dp(22), dp(22)));
        TextView name = single(title, 13, cTx, false);
        name.setMaxWidth(dp(178));
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        chip.addView(name, llpMargin(WRAP, WRAP, 6, 0, 0, 0));
        chip.addView(action("close", "移除" + title, v -> remove.run()));
        attachmentRow.addView(chip, llpMargin(WRAP, WRAP, 6, 4, 0, 3));
    }

    private boolean isBusy() { return curThread != null && curThread.optBoolean("busy", false); }

    private boolean watchingTask() {
        return curThread!=null && (isBusy() || curThread.optBoolean("externalBusy")) && !isArchived();
    }
    private void tickActivity() {
        ui.removeCallbacks(elapsedTick);
        if (destroyed || !foreground || !watchingTask() || tvBusyText==null) return;
        long now=nowMs();
        String key=currentThreadId+"/"+value(curThread,"turnId","");
        if(!key.equals(activityKey)) {activityKey=key;activitySince=now;lastDeltaAt=now;}
        long elapsed=Math.max(0,now-activitySince)/1000;
        String action=!pendingApprovals.isEmpty() ? "等待确认" : demoMode && !lastStage.isEmpty() ? lastStage
                : now-lastDeltaAt>=3000?"等待电脑更新":currentActivity();
        String line = action+"  ·  "+elapsed+" 秒";
        if(!TextUtils.equals(line,tvBusyText.getText()))tvBusyText.setText(line);
        ui.postDelayed(elapsedTick,500);
    }
    private String currentActivity() {
        if (curThread == null) return "正在思考…";
        JSONArray items = curThread.optJSONArray("items");
        if (items != null) {
            for (int i = items.length() - 1; i >= 0; i--) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                String kind = it.optString("kind");
                String status = it.optString("status");
                if ("command".equals(kind) && "inProgress".equals(status)) return "正在执行：" + firstLine(it.optString("command")).substring(0, Math.min(48, firstLine(it.optString("command")).length()));
                if ("tool".equals(kind) && "inProgress".equals(status)) return "调用工具：" + it.optString("tool");
                if ("subagent".equals(kind) && "inProgress".equals(status)) return "子代理工作中…";
                if ("filechange".equals(kind) && "inProgress".equals(status)) return "正在应用文件修改…";
                if ("websearch".equals(kind)) return "正在搜索：" + it.optString("query");
                if (i == items.length() - 1) {
                    if ("reasoning".equals(kind)) return "正在思考…";
                    if ("assistant".equals(kind)) return "正在输出…";
                }
            }
        }
        return "正在思考…";
    }

    private String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return i >= 0 ? s.substring(0, i) : s;
    }

    private void updateBusy() {
        if (busyBar == null) return;
        boolean busy = watchingTask();
        busyBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!busy) {activityKey="";ui.removeCallbacks(elapsedTick);}
        tickActivity();
        updateSendButton();
        updateHeader();
    }

    private void updateSendButton() {
        if (tvSend == null || input == null) return;
        boolean archived = isReadOnly();
        if (archived && input.hasFocus()) hideKeyboard();
        if (input.isEnabled() == archived) input.setEnabled(!archived);
        composeCard.setVisibility(archived ? View.GONE : View.VISIBLE);
        String hint = archived ? (isArchived() ? "已归档 · 只读" : "电脑端正在处理 · 只读") : "有问题，尽管问";
        if (!TextUtils.equals(input.getHint(),hint)) input.setHint(hint);
        composeTools.setVisibility(!archived ? View.VISIBLE : View.GONE);
        boolean busy = isBusy();
        boolean content = !draft().text.trim().isEmpty() || !draft().files.isEmpty();
        boolean enabled = !archived && !selecting && !sending && (busy ? online : content && online && ready && !syncingModel && draft().pending == 0);
        String label = busy ? "停止生成" : "发送消息";
        if (!TextUtils.equals(tvSend.getContentDescription(),label)) {
            tvSend.setContentDescription(label);
            tvSend.setTooltipText(label);
        }
        tvSend.setIcon(busy ? "stop" : "send", cBg, cTx);
        tvSend.setEnabled(enabled);
        tvSend.setAlpha(enabled ? 1 : .36f);
        tvSend.setVisibility(archived ? View.GONE : View.VISIBLE);
        mic.setVisibility(archived ? View.GONE : View.VISIBLE);
        fileRail.setVisibility(!archived && attachmentRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        sizeInput();
    }

    private void onSendClicked() {
        if (isReadOnly() || sending || selecting) return;
        if (isBusy()) { stopTurn(); return; }
        if (input.getText().toString().trim().isEmpty() && draft().files.isEmpty()) { startVoice(); return; }
        final String owner=draftOwner, previous=pendingTasks.lookup(owner);
        if(previous!=null){
            final int version=selectionVersion;
            LinearLayout card=sheetCard("确认上次提交");
            boolean uncertain=pendingTasks.isUncertain(previous);
            addHint(card,uncertain?"电脑尚未确认上次请求。请先查看会话，重复提交可能重复执行并使用额度。":"正在核对上次任务。确认结束后即可提交新的草稿。");
            card.addView(makeSheetRow("refresh","查询任务状态","只读取，不会重新提交",v->{closeSheet();recoverTask();loadState();}));
            if(uncertain)card.addView(makeSheetRow("send","仍要发送当前草稿","将作为新任务提交",v->{
                closeSheet();
                if(version!=selectionVersion || !owner.equals(draftOwner) || !previous.equals(pendingTasks.lookup(owner)) || !pendingTasks.isUncertain(previous)){
                    toast("会话或任务状态已变化，请重新确认");return;
                }
                sendMessage(previous);
            }));
            showSheetCard(card);if(!uncertain)recoverTask();return;
        }
        sendMessage(null);
    }
    private JSONObject selectionBody() {
        JSONObject body = new JSONObject();
        try { body.put("threadId", currentThreadId); } catch (Exception ignored) {}
        return body;
    }
    private void sendMessage(String replace) {
        if (input == null || selecting || isBusy() || sending || isReadOnly() || !ready || !online || !draftOwner.equals(currentThreadId)) return;
        final Draft sent = draft();
        if (sent.pending != 0) return;
        String text = sent.text.trim();
        final String original = sent.text, originalMode = sent.mode;
        final List<String> files = new ArrayList<>(sent.files);
        if (text.isEmpty() && files.isEmpty()) return;
        if (!sent.mode.isEmpty()) text = "请联网搜索，核对资料并附上来源。如果无法联网请说明。\n" + text;
        for (String path : files) text += "\n[附件] " + path;
        sending = true;
        updateSendButton();
        following = true;
        final int version = selectionVersion;
        final String owner = draftOwner;
        JSONObject body = selectionBody();
        final String requestId = PairingCode.nonce();
        try { body.put("text", text).put("requestId", requestId); } catch (Exception ignored) { sending=false; updateSendButton();return; }
        final Runnable clearDraft=()->{
            if(sent.text.equals(original))sent.text="";
            sent.files.removeAll(files);
            if(sent.mode.equals(originalMode))sent.mode="";
            sent.warning="";
            if(draft()==sent){input.setText(sent.text);renderAttachments();}
        };
        final boolean tracked=connection!=null && connection.device.legacy==null;
        if(tracked){
            if(!pendingTasks.begin(requestId,owner,replace)){
                sending=false;updateSendButton();toast("请先确认上次任务状态");recoverTask();return;
            }
            if(replace!=null)acceptedDrafts.remove(replace);
            acceptedDrafts.put(requestId,clearDraft);persistTasks();
        }
        apiPost("/api/send", body, new JsonCb() {
            @Override public void onOk(JSONObject j) {
                sending = false;
                ui.removeCallbacks(taskCheck);ui.postDelayed(taskCheck,600);
                if(tracked){
                    if(pendingTasks.confirm(requestId,value(j,"threadId",owner)))persistTasks();
                    accepted(requestId);
                }else clearDraft.run();
                JSONObject result = j.optJSONObject("thread");
                if (selectionVersion == version && owner.equals(currentThreadId) && result != null && owner.isEmpty()) {
                    curThread = result;
                    currentThreadId = value(result, "id", owner);
                    try { stateObj.put("currentThreadId", currentThreadId); } catch (Exception ignored) {}
                    renderMessages();
                }
                updateBusy();
                refreshThreads();
            }
            @Override public void onErr(String msg) {
                sending = false;
                updateSendButton();
                toast("提交结果未确认，已保留草稿。请先检查任务，避免重复发送。" + msg);
                if (connection!=null && connection.device.legacy==null) {
                    pendingTasks.markUncertain(requestId);ui.postDelayed(taskCheck,800);
                }
            }
        });
    }

    private void stopTurn() {
        if (!isBusy() || isReadOnly() || selecting) return;
        apiPost("/api/stop", selectionBody(), new JsonCb() {
            @Override public void onOk(JSONObject j) { toast("已请求停止任务"); }
            @Override public void onErr(String msg) { toast("停止失败：" + msg); }
        });
    }
    private void newThread() {
        if (isBusy() || sending || selecting) { toast("请等当前任务结束后再新建对话"); return; }
        if (!online || !ready) { toast("连接电脑后再新建对话"); return; }
        selecting = true;
        updateSendButton();
        closeDrawer();
        final int version = selectionVersion;
        apiPost("/api/new", selectionBody(), new JsonCb() {
            @Override public void onOk(JSONObject j) {
                selecting = false; updateSendButton();
                if (version != selectionVersion) return;
                ++snapshotVersion; ++eventRevision;
                if (j.optJSONObject("state") != null) applyState(j.optJSONObject("state"));
                curThread = null;
                currentThreadId = "";
                following = true;
                expandedTraces.clear();
                renderAll(); scheduleStatusCheck();
            }
            @Override public void onErr(String msg) { selecting = false; updateSendButton(); toast(msg); }
        });
    }
    private void switchThread(String id) {
        if(demoMode && isBusy()){toast("请先结束当前模拟任务");return;}
        if (sending || selecting || id.isEmpty()) return;
        if (!online || !ready) { toast("连接电脑后再切换对话"); return; }
        selecting = true;
        updateSendButton();
        JSONObject body = new JSONObject();
        try { body.put("threadId", id); } catch (Exception ignored) {}
        final int version = selectionVersion;
        apiPost("/api/switch", body, new JsonCb() {
            @Override public void onOk(JSONObject j) {
                selecting = false; updateSendButton();
                if (version != selectionVersion) return;
                ++snapshotVersion; ++eventRevision;
                JSONObject next = j.optJSONObject("thread");
                if (next == null || !id.equals(value(next, "id", ""))) { toast("未能打开对话"); return; }
                if (j.optJSONObject("state") != null) applyState(j.optJSONObject("state"));
                curThread = next;
                currentThreadId = id;
                effort = value(next, "effort", effort);
                model = value(next, "model", model);
                following = true;
                expandedTraces.clear();
                renderAll(); scheduleStatusCheck();
            }
            @Override public void onErr(String msg) { selecting = false; updateSendButton(); toast(msg); }
        });
    }

    private void scheduleRender() {
        if (renderPending) return;
        renderPending = true;
        msgBox.postOnAnimation(() -> {
            renderPending = false;
            if (!destroyed) { renderMessages(); updateBusy(); }
        });
    }

    // ==================== 消息渲染 ====================
    private void renderAll() {
        if (root == null || tvTopTitle == null) return;
        applyIdentity();
        updateBusy();
        renderMessages();
        if (drawerOpen || sidebarPinned) renderDrawerList();
    }

    private void renderMessages() {
        if (msgBox == null) return;
        bindDraft();
        dirtyItems.clear();
        assistantViews.clear();
        traceViews.clear();
        Map<String, MessageRow> previous = new HashMap<>(messageRows);
        messageRows.clear();
        tvEmptyTitle = null; tvEmptySub = null;
        msgBox.removeAllViews();
        JSONArray items = curThread != null ? curThread.optJSONArray("items") : null;
        ArtifactIndex artifacts=indexArtifacts(items);
        boolean hasFiles=!artifacts.empty();
        boolean empty = curThread == null || ((items == null || items.length() == 0) && !isBusy() && !hasFiles);
        home = empty && currentThreadId.isEmpty() && !isArchived();
        updateHome();
        if (empty) {
            if (!home) {
                addEmptyHint(msgBox, "archive", isArchived() ? "此对话已归档" : "暂无消息", "");
                return;
            }
            addEmptyState();
            return;
        }
        msgBox.setGravity(Gravity.TOP);
        renderArtifacts(artifacts,ArtifactIndex.UNASSIGNED);
        if (items != null) {
            // Keep layout work bounded while tokens arrive. Earlier messages remain available on demand.
            int first=Math.max(0,items.length()-visibleItems);
            if(first>0){
                TextView earlier=textView("加载更早的消息",14,cTx2,true);
                earlier.setGravity(Gravity.CENTER);earlier.setMinHeight(dp(48));
                earlier.setOnClickListener(v->{
                    int height=msgBox.getHeight(), position=scroll.getScrollY(), version=selectionVersion;
                    following=false;visibleItems+=64;renderMessages();
                    scroll.post(()->{if(!destroyed && !following && version==selectionVersion)scroll.scrollTo(0,Math.max(0,position+msgBox.getHeight()-height));});
                });
                msgBox.addView(earlier,llp(MATCH,WRAP));
            }
            boolean locked = isReadOnly(), streaming = watchingTask();
            for (int i = first; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it != null) {
                    String key = itemKey(it), kind = it.optString("kind");
                    boolean last = i == items.length()-1;
                    boolean live = streaming && last;
                    MessageRow cached = previous.remove(key);
                    if (cached != null && cached.matches(it,live,locked)) {
                        msgBox.addView(cached.row);
                        if(cached.body!=null)assistantViews.put(key,cached.body);
                        messageRows.put(key,cached);
                    } else {
                        addItemView(it,last);
                        if (("user".equals(kind) || "assistant".equals(kind)) && !it.optString("id").isEmpty()) {
                            View row = msgBox.getChildAt(msgBox.getChildCount()-1);
                            messageRows.put(key,new MessageRow(it,row,assistantViews.get(key),live,locked));
                        }
                    }
                }
                renderArtifacts(artifacts,i);
            }
        }
        if (curThread != null) {
            if (!value(curThread, "error", "").isEmpty()) {
                TextView e = textView("⚠ " + curThread.optString("error"), 12, cRed, false);
                e.setPadding(dp(38), dp(4), 0, dp(4));
                msgBox.addView(e, llp(MATCH, WRAP));
            }
            if (!isBusy() && !isReadOnly() && !value(curThread, "notice", "").isEmpty()) {
                TextView n = textView(curThread.optString("notice"), 12, 0xFFD97706, false);
                n.setPadding(dp(38), dp(4), 0, dp(4));
                msgBox.addView(n, llp(MATCH, WRAP));
            }
        }
        if (following) {
            toBottom();
        }
    }

    private void addEmptyState() {
        tvEmptyTitle = textView(greeting(), wide ? 30 : 25, cTx, false);
        tvEmptyTitle.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        tvEmptyTitle.setGravity(Gravity.CENTER);
        tvEmptyTitle.setMaxLines(2);
        tvEmptyTitle.setEllipsize(TextUtils.TruncateAt.END);
        msgBox.addView(tvEmptyTitle, llpMargin(MATCH, WRAP, 0, 0, 0, 6));
        tvEmptySub = single(baseName(cwd), 13.5f, cTx3, false);
        tvEmptySub.setGravity(Gravity.CENTER);
        tvEmptySub.setMaxWidth(dp(280));
        tvEmptySub.setOnClickListener(v -> openProjectsPage());
        tvEmptySub.setContentDescription("当前工作区，查看项目");
        tvEmptySub.setVisibility(cwd.isEmpty() || composing ? View.GONE : View.VISIBLE);
        msgBox.addView(tvEmptySub, llp(WRAP, dp(38)));
        tvEmptyTitle.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> fitGreeting());
        msgBox.post(this::fitGreeting);
        promptRow.removeAllViews();
        promptRow.addView(suggestion("code", "写代码", v -> insertPrompt("请帮我写一段代码，实现")));
        promptRow.addView(suggestion("photo", "生成图片", v -> insertPrompt("帮我生成一张图片，内容是")));
        promptRow.addView(suggestion("idea", "灵感", v -> openIdeas()));
        if (wide) promptRow.addView(suggestion("file","总结文本",v -> insertPrompt("请总结以下内容：\n")));
    }
    private View suggestion(String icon, String label, View.OnClickListener click) {
        LinearLayout chip = stack(false);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(11), dp(7), dp(11), dp(7));
        chip.setMinimumHeight(dp(42));
        chip.setBackground(roundBg(cBg, 22,cLine));
        chip.setLayoutParams(llpMargin(WRAP, WRAP, 4, 4, 4, 4));
        int tone = "photo".equals(icon) ? cGreen : "idea".equals(icon) ? (dark?0xffffcf68:0xffbc7806) : cPurple;
        chip.addView(new Glyph(this, icon, tone, 18), llp(dp(21), dp(21)));
        chip.addView(single(label, 14, cTx2, false), llpMargin(WRAP, WRAP, 5, 0, 0, 0));
        chip.setOnClickListener(click);
        return chip;
    }
    private void insertPrompt(String text) {
        if (isReadOnly()) return;
        closeSheet();
        input.append((input.length() > 0 ? "\n" : "") + text);
        focusInput();
    }
    private void openIdeas() {
        LinearLayout sheet = sheetCard("可以试试");
        String[][] prompts = {{"file", "总结文本", "请概括以下内容，列出重点和待办事项。"},
                {"idea", "头脑风暴", "请给我三个不同方向的创意，主题是"},
                {"code", "写代码", "请帮我写一段代码，实现"}, {"photo", "生成图片", "请帮我生成一张图片，画面是"},
                {"rename", "润色文字", "请保留原意，让下面的表达更自然。"}, {"search", "检查代码", "请检查下面的代码，解释问题并给出修复思路。"}};
        for (String[] p : prompts) sheet.addView(makeSheetRow(p[0], p[1], p[2], v -> insertPrompt(p[2])));
        showSheetCard(sheet);
    }

    private void addItemView(JSONObject it, boolean isLast) {
        String kind = it.optString("kind");
        String id = it.optString("id");
        if ("user".equals(kind)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.END);
            TextView bubble = textView(value(it, "text", ""), 16, dark ? 0xFFF2F2F2 : 0xFF171717, false);
            bubble.setPadding(dp(15), dp(10), dp(15), dp(10));
            bubble.setBackground(roundBg(cUser, 20, 0));
            bubble.setMaxWidth((int)(Math.min(chatWidth,dp(704)) * .78));
            bubble.setTextIsSelectable(true);
            bubble.setOnLongClickListener(v -> { messageActions(it); return true; });
            row.addView(bubble);
            msgBox.addView(row, llpMargin(MATCH, WRAP, 0, 4, 0, 12));
            return;
        }
        if ("assistant".equals(kind)) {
            LinearLayout row = stack(true);
            String txt = value(it, "text", "");
            boolean live = isLast && watchingTask();
            if (!live && txt.contains("```")) {
                addRichAnswer(row,txt);
            } else {
                TextView body = answerText();
                if (live) {
                    body.setText("▍",TextView.BufferType.EDITABLE);
                    LiveAnswer answer = new LiveAnswer(body);
                    body.setTag(answer);
                    answer.update(txt);
                } else body.setText(markdown(txt),TextView.BufferType.SPANNABLE);
                row.addView(body, llp(MATCH, WRAP));
                assistantViews.put(itemKey(it), body);
            }
            if (!watchingTask() || !isLast) {
                LinearLayout buttons = stack(false);
                buttons.addView(messageTool("copy", "复制回答", v -> copyText(value(it, "text", ""))));
                Glyph speaker = messageTool("speaker", "朗读回答", v -> readAloud(it, (Glyph)v));
                if (id.equals(speaking) && speech != null) {
                    speechButton = speaker;
                    speaker.setIcon("stop", cTx2, 0); speaker.setContentDescription("停止朗读");
                }
                buttons.addView(speaker);
                if (!isReadOnly()) buttons.addView(messageTool("quote", "引用回答", v -> quoteText(it)));
                buttons.addView(messageTool("more", "回答操作", v -> messageActions(it)));
                row.addView(buttons, llp(MATCH, WRAP));
            }
            msgBox.addView(row, llpMargin(MATCH, WRAP, 0, 3, 0, 12));
            return;
        }
        if ("image".equals(kind)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(2), 0, dp(8));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(roundBg(cCard, 14, 0));
            final String url = resourcePath("/api/media?threadId=" + enc(curThread != null ? curThread.optString("id") : "") + "&turnId=" + enc(value(it,"turnId","")) + "&itemId=" + enc(id));
            loadImage(url, iv, 720);
            String label = it.optString("name", it.optString("path", ""));
            iv.setOnClickListener(v -> showImageDialog(url, label.isEmpty() ? "图片" : baseName(label)));
            row.addView(iv, llp(dp(220), dp(165)));
            msgBox.addView(row, llp(MATCH, WRAP));
            return;
        }
        if ("reasoning".equals(kind) || "command".equals(kind) || "tool".equals(kind) || "filechange".equals(kind) || "websearch".equals(kind) || "subagent".equals(kind) || "plan".equals(kind) || "compaction".equals(kind) || "other".equals(kind)) {
            final String key = itemKey(it) + "|" + kind;
            boolean expanded = expandedTraces.contains(key);
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setPadding(0, dp(2), 0, dp(4));
            boolean inProg = "inProgress".equals(it.optString("status"));
            String label = traceLabel(kind, inProg, it);
            TextView head = textView(label, 14, cTx3, false);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setMinHeight(dp(44));
            head.setSingleLine(true);
            head.setEllipsize(android.text.TextUtils.TruncateAt.END);
            wrap.addView(head, llp(MATCH, WRAP));
            TextView content = textView(expanded ? traceContent(it) : "", 12.5f, cTx2, false);
            content.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            content.setLineSpacing(dp(2), 1f);
            content.setPadding(dp(8), dp(4), dp(6), dp(4));
            content.setVisibility(expanded ? View.VISIBLE : View.GONE);
            content.setMaxLines(expanded ? Integer.MAX_VALUE : 4);
            content.setEllipsize(expanded ? null : android.text.TextUtils.TruncateAt.END);
            content.setTag(expanded ? "open" : "closed");
            content.setOnClickListener(v -> toggleTrace(key, content));
            head.setOnClickListener(v -> {
                if (!expandedTraces.contains(key)) content.setText(traceContent(it));
                toggleTrace(key, content);
            });
            wrap.addView(content, llpMargin(MATCH, WRAP, 0, 3, 0, 0));
            traceViews.put(itemKey(it), content);
            msgBox.addView(wrap, llp(MATCH, WRAP));
            return;
        }
        // 其他未知类型简单略过
    }

    private Glyph messageTool(String icon,String label, View.OnClickListener click) {
        Glyph tool = new Glyph(this,icon,cTx3,18);
        tool.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        tool.setTooltipText(label);tool.setContentDescription(label);
        tool.setFocusable(true);tool.setOnClickListener(click);
        tool.setBackground(touch(0,22));
        tool.setLayoutParams(llp(dp(44),dp(44)));
        return tool;
    }
    private TextView answerText() {
        TextView body=textView("",16,cTx,false);
        body.setLineSpacing(dp(3),1.05f);
        body.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        body.setTextIsSelectable(true);
        return body;
    }
    private void addRichAnswer(LinearLayout row,String text) {
        String src = text.replace("\r\n","\n");
        int cursor = 0;
        while(cursor<src.length()){
            int open=src.indexOf("```",cursor);
            String paragraph=src.substring(cursor,open<0 ? src.length() : open).trim();
            if(!paragraph.isEmpty()){
                TextView body=answerText();
                body.setText(markdown(paragraph));
                row.addView(body,llp(MATCH,WRAP));
            }
            if(open<0)break;
            int end=src.indexOf("```",open+3);
            if(end<0)end=src.length();
            int start=open+3, nl=src.indexOf('\n',start);
            String lang="代码";
            if(nl>=start && nl<end){
                String syntax=src.substring(start,nl).trim();
                if(!syntax.isEmpty())lang=syntax;
                start=nl+1;
            }
            String code=src.substring(start,end);
            LinearLayout block=stack(true);
            block.setBackground(roundBg(dark ? 0xff181818 : 0xfff6f6f6,14,cLine));
            LinearLayout top=stack(false);
            top.setPadding(dp(14),0,dp(3),0);
            top.addView(single(lang,13,cTx2,true),grow());
            top.addView(messageTool("copy","复制代码",v->copyText(code)));
            block.addView(top,llp(MATCH,WRAP));
            HorizontalScrollView pan=new HorizontalScrollView(this);
            TextView lines=textView(code.endsWith("\n") ? code.substring(0,code.length()-1) : code,13,cTx,false);
            lines.setTypeface(Typeface.MONOSPACE);
            lines.setTextIsSelectable(true);
            lines.setLineSpacing(dp(4),1f);
            lines.setPadding(dp(14),dp(1),dp(14),dp(15));
            pan.addView(lines,new HorizontalScrollView.LayoutParams(WRAP,WRAP));
            block.addView(pan,llp(MATCH,WRAP));
            row.addView(block,llpMargin(MATCH,WRAP,0,12,0,12));
            cursor=end+3;
        }
    }

    private void copyText(String text) {
        if (text.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(appName, text));
        if (Build.VERSION.SDK_INT < 33) toast("已复制");
    }
    private void quoteText(JSONObject item) {
        String text = value(item, "text", "");
        if (!text.isEmpty()) insertPrompt("> " + text.replace("\n", "\n> ") + "\n\n");
    }
    private void messageActions(JSONObject item) {
        String text = value(item, "text", "");
        LinearLayout card = sheetCard("消息操作");
        card.addView(makeSheetRow("copy", "复制文本", "", v -> { closeSheet(); copyText(text); }));
        if ("user".equals(item.optString("kind")) && !isReadOnly()) {
            card.addView(makeSheetRow("rename","编辑为新消息","",v->{
                if (input.length()>0) {toast("当前已有草稿，请先处理草稿");return;}
                insertPrompt(text);
            }));
        }
        if (!isReadOnly()) card.addView(makeSheetRow("quote", "引用到草稿", "", v -> quoteText(item)));
        card.addView(makeSheetRow("share", "分享文本", "仅分享这条消息的文字", v -> {
            closeSheet();
            Intent it = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            try { startActivity(Intent.createChooser(it, "分享文本")); } catch (Exception e) { toast("无法打开分享菜单"); }
        }));
        showSheetCard(card);
    }
    private void stopSpeech() {
        ++speechRequest;
        if (speech != null) { speech.stop(); speech.shutdown(); speech = null; }
        if (speechButton != null) {
            speechButton.setIcon("speaker", cTx, 0);
            speechButton.setContentDescription("朗读回答"); speechButton.setTooltipText("朗读回答");
        }
        speechButton = null; speaking = "";
    }
    private void readAloud(JSONObject item, Glyph button) {
        String id = item.optString("id");
        boolean cancel = speech != null && id.equals(speaking);
        stopSpeech();
        String text = markdown(value(item, "text", "")).toString();
        if (cancel || text.isEmpty()) return;
        speaking = id; speechButton = button;
        button.setIcon("stop", cTx2, 0); button.setContentDescription("停止朗读"); button.setTooltipText("停止朗读");
        final long request = ++speechRequest;
        speech = new android.speech.tts.TextToSpeech(this, status -> ui.post(() -> {
            if (destroyed || request != speechRequest || speech == null) return;
            if (status != android.speech.tts.TextToSpeech.SUCCESS || speech.setLanguage(Locale.SIMPLIFIED_CHINESE) < 0) {
                toast("设备缺少中文朗读服务"); stopSpeech(); return;
            }
            speech.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String tag) {}
                @Override public void onDone(String tag) { if ("last".equals(tag)) finish(false); }
                @Override public void onError(String tag) { finish(true); }
                private void finish(boolean error) {
                    ui.post(() -> { if (request == speechRequest) { stopSpeech(); if (error) toast("无法朗读，请检查系统语音服务"); } });
                }
            });
            int max = Math.min(3000, android.speech.tts.TextToSpeech.getMaxSpeechInputLength());
            for (int start=0; start<text.length();) {
                int end = Math.min(text.length(), start + max);
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end-1))) --end;
                String tag = end == text.length() ? "last" : Integer.toString(start);
                if (speech.speak(text.substring(start, end), android.speech.tts.TextToSpeech.QUEUE_ADD, null, tag) == android.speech.tts.TextToSpeech.ERROR) {
                    stopSpeech(); toast("朗读失败"); break;
                }
                start = end;
            }
        }));
    }

    private void toggleTrace(String key, TextView content) {
        if ("open".equals(content.getTag())) {
            content.setVisibility(View.GONE);
            content.setTag("closed"); content.setMaxLines(4); content.setEllipsize(android.text.TextUtils.TruncateAt.END);
            expandedTraces.remove(key);
        } else {
            content.setVisibility(View.VISIBLE);
            content.setTag("open"); content.setMaxLines(Integer.MAX_VALUE); content.setEllipsize(null);
            expandedTraces.add(key);
        }
    }

    private String traceLabel(String kind, boolean inProg, JSONObject it) {
        String name;
        switch (kind) {
            case "reasoning": name = "思考"; break;
            case "command": name = "执行命令"; break;
            case "tool": name = "调用工具" + (it.optString("tool", "").isEmpty() ? "" : "：" + it.optString("tool")); break;
            case "filechange": name = "文件修改"; break;
            case "websearch": name = "联网搜索"; break;
            case "subagent": name = "子代理"; break;
            case "plan": name = "计划"; break;
            case "compaction": name = "上下文压缩"; break;
            default: name = "过程"; break;
        }
        return name + (inProg ? " · 进行中…" : "  ›");
    }

    private String traceContent(JSONObject it) {
        String kind = it.optString("kind");
        if ("reasoning".equals(kind)) return it.optString("text", "");
        if ("command".equals(kind)) {
            String c = "$ " + it.optString("command", "");
            String o = it.optString("output", "");
            if (!o.isEmpty()) c += "\n" + o;
            return c;
        }
        if ("tool".equals(kind)) return (it.optString("server", "") + " " + it.optString("tool", "") + "\n状态：" + it.optString("status", "") + (it.optString("error", "").isEmpty() ? "" : "\n错误：" + it.optString("error", ""))).trim();
        if ("websearch".equals(kind)) return it.optString("query", "");
        if ("filechange".equals(kind)) return "文件变更状态：" + it.optString("status", "");
        if ("subagent".equals(kind)) {
            String p = it.optString("prompt", "");
            String status = it.optString("status", "");
            return ("子代理 " + it.optString("model", "") + " · " + status + (p.isEmpty() ? "" : "\n任务：" + p)).trim();
        }
        if ("plan".equals(kind)) return it.optString("text", "");
        return it.optString("text", "");
    }

    private void queueDelta(JSONObject item) {
        dirtyItems.put(itemKey(item),item);
        if (framePending) return;
        framePending = true;
        msgBox.postOnAnimation(() -> {
            framePending = false;
            if (!destroyed && curThread != null && !renderPending) {
                for (JSONObject itemRef : dirtyItems.values()) {
                    JSONObject latest = findItem(curThread,itemRef.optString("id"),value(itemRef,"turnId",""));
                    if (latest != null) fastUpdate(latest);
                }
                if (following) toBottom();
            }
            dirtyItems.clear();
        });
    }

    private final class LiveAnswer implements AnswerStream.Sink {
        private final AnswerStream stream = new AnswerStream();
        private final TextView view;
        private final SpannableStringBuilder delta = new SpannableStringBuilder();
        private boolean replace;

        LiveAnswer(TextView view) { this.view=view; }
        void update(String text) {
            delta.clear();
            delta.clearSpans();
            replace=false;
            stream.update(text,this);
            Editable buffer=view.getEditableText();
            if (replace || delta.length()>0) {
                int end=buffer.length()-1;
                buffer.replace(replace ? 0 : end,end,delta);
            }
        }
        @Override public void clear() { replace=true; }
        @Override public void append(String text,int start,int end,AnswerStream.Style style) {
            int offset=delta.length();
            delta.append(text,start,end);
            int flags=Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            if (style==AnswerStream.Style.BOLD)
                delta.setSpan(new StyleSpan(Typeface.BOLD),offset,delta.length(),flags);
            if (style==AnswerStream.Style.INLINE || style==AnswerStream.Style.CODE) {
                delta.setSpan(new TypefaceSpan("monospace"),offset,delta.length(),flags);
                delta.setSpan(new BackgroundColorSpan(dark ? 0xff161616 : 0xffefefef),offset,delta.length(),flags);
            }
        }
    }

    private void fastUpdate(JSONObject it) {
        String kind = it.optString("kind");
        if ("assistant".equals(kind)) {
            TextView v = assistantViews.get(itemKey(it));
            if (v != null) {
                String text = it.optString("text");
                if (watchingTask() && v.getTag() instanceof LiveAnswer && v.getEditableText()!=null) {
                    ((LiveAnswer)v.getTag()).update(text);
                } else if (text.contains("```")) scheduleRender();
                else v.setText(markdown(text));
            } else scheduleRender();
            return;
        }
        if ("reasoning".equals(kind) || "command".equals(kind) || "tool".equals(kind)) {
            TextView v = traceViews.get(itemKey(it));
            if (v != null && v.getVisibility()==View.VISIBLE) {
                v.setText(traceContent(it));
            }
            return;
        }
        scheduleRender();
    }

    private SpannableStringBuilder markdown(String src) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (src == null) return out;
        src = src.replace("\r\n", "\n");
        int pos = 0;
        while (pos < src.length()) {
            int f = src.indexOf("```", pos);
            if (f < 0) { appendInline(out, src.substring(pos)); break; }
            appendInline(out, src.substring(pos, f));
            int end = src.indexOf("```", f + 3);
            int nl = src.indexOf('\n', f + 3);
            int codeStart = (nl >= 0 && (end < 0 || nl < end)) ? nl + 1 : f + 3;
            if (end < 0) end = src.length();
            String code = src.substring(codeStart, end);
            if (out.length() > 0) out.append("\n");
            int s = out.length();
            out.append(code.trim());
            int e = out.length();
            if (e > s) {
                out.setSpan(new TypefaceSpan("monospace"), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(dark ? 0xFF161616 : 0xFFEFEFEF), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(cTx2), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (end + 3 <= src.length() && end < src.length()) out.append("\n");
            pos = Math.min(src.length(), end + 3);
        }
        return out;
    }

    private void appendInline(SpannableStringBuilder out, String text) {
        int i = 0;
        while (i < text.length()) {
            int b = text.indexOf("**", i);
            int c = text.indexOf('`', i);
            int next = -1; boolean bold = false;
            if (b >= 0 && (c < 0 || b < c)) { next = b; bold = true; }
            else if (c >= 0) { next = c; }
            if (next < 0) { out.append(text.substring(i)); return; }
            if (next > i) out.append(text.substring(i, next));
            if (bold) {
                int close = text.indexOf("**", next + 2);
                if (close < 0) { out.append(text.substring(next)); return; }
                int s = out.length();
                out.append(text.substring(next + 2, close));
                out.setSpan(new StyleSpan(Typeface.BOLD), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = close + 2;
            } else {
                int close = text.indexOf('`', next + 1);
                if (close < 0) { out.append(text.substring(next)); return; }
                int s = out.length();
                out.append(text.substring(next + 1, close));
                out.setSpan(new TypefaceSpan("monospace"), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(dark ? 0xFF161616 : 0xFFEFEFEF), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = close + 1;
            }
        }
    }

    // ==================== 文件卡片与图片 ====================
    private ArtifactIndex indexArtifacts(JSONArray items){
        ArtifactIndex index=new ArtifactIndex();
        if(curThread==null)return index;
        JSONObject byTurn=curThread.optJSONObject("filesByTurn");
        JSONArray live=curThread.optJSONArray("liveFiles");
        if((byTurn==null || byTurn.length()==0) && (live==null || live.length()==0))return index;
        if(items!=null)for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);if(item==null)continue;
            index.item(i,value(item,"turnId",""),value(item,"id",""),"assistant".equals(item.optString("kind")),"final_answer".equals(item.optString("phase")));
        }
        if(byTurn!=null){
            Iterator<String> keys=byTurn.keys();
            while(keys.hasNext()){
                String turn=keys.next();JSONArray files=byTurn.optJSONArray(turn);
                if(files==null)continue;
                for(int i=0;i<files.length();i++){
                    JSONObject f=files.optJSONObject(i);
                    if(f!=null)index.file(turn,value(f,"assistantMessageId",""),i,false);
                }
            }
        }
        String active=value(curThread,"turnId","");
        if(watchingTask() && live!=null && !active.isEmpty())for(int i=0;i<live.length();i++){
            JSONObject f=live.optJSONObject(i);if(f==null)continue;
            String turn=value(f,"turnId",active);
            if(active.equals(turn) || "live".equals(turn))index.file(active,value(f,"assistantMessageId",""),i,true);
        }
        return index;
    }
    private void renderArtifacts(ArtifactIndex index,int position){
        for(ArtifactIndex.Group group:index.at(position)){
            JSONArray source=group.live?curThread.optJSONArray("liveFiles"):curThread.optJSONObject("filesByTurn").optJSONArray(group.turn);
            if(group.live){
                JSONArray live=new JSONArray();
                for(int i:group.indices)live.put(source.optJSONObject(i));
                renderLiveFiles(live);
            } else renderFinalFiles(group,source,position==ArtifactIndex.UNASSIGNED);
        }
    }
    private void renderLiveFiles(JSONArray live) {
        if (live == null || live.length() == 0) return;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundBg(cCard, 18, cLine));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView title = textView("过程中生成 · " + live.length() + " 个文件", 12.5f, cTx2, true);
        card.addView(title, llp(MATCH, WRAP));
        int max = Math.min(live.length(), 5);
        for (int i = 0; i < max; i++) {
            JSONObject f = live.optJSONObject(i);
            if (f == null) continue;
            String name = f.optString("name", "文件");
            String sub = (f.optString("dir", "") + (f.has("size") ? " · " + fmtSize(f.optLong("size")) : "")).trim();
            card.addView(makeSimpleFileRow(name, sub), llpMargin(MATCH, WRAP, 0, 6, 0, 0));
        }
        msgBox.addView(card, llpMargin(MATCH, WRAP, 0, 5, 0, 10));
    }

    private View makeSimpleFileRow(String name, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView ext = textView(extOf(name), 9, cTx2, true);
        ext.setGravity(Gravity.CENTER);
        ext.setBackground(roundBg(dark ? 0xFF363636 : 0xFFE8E8E8, 9, 0));
        row.addView(ext, llp(dp(34), dp(34)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(9), 0, 0, 0);
        TextView n = textView(name, 12.5f, cTx, false);
        n.setSingleLine(true); n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView s = textView(sub, 10.5f, cTx3, false);
        s.setSingleLine(true); s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(n); col.addView(s);
        row.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        return row;
    }

    private String extOf(String name) {
        int i = name == null ? -1 : name.lastIndexOf('.');
        if (i < 0 || i == name.length() - 1) return "FILE";
        String e = name.substring(i + 1);
        if (e.length() > 4) e = e.substring(0, 4);
        return e.toUpperCase();
    }

    private boolean isImageName(String name) {
        String l = name == null ? "" : name.toLowerCase();
        return l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".gif") || l.endsWith(".webp") || l.endsWith(".bmp") || l.endsWith(".svg") || l.endsWith(".ico") || l.endsWith(".avif");
    }

    private void renderFinalFiles(ArtifactIndex.Group group,JSONArray list,boolean unassigned) {
        String tid=curThread.optString("id"), turnId=group.turn;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundBg(cCard, 18, cLine));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Glyph ic = new Glyph(this, "download", cGreen, 21);
        ic.setBackground(roundBg(dark ? 0x2210A37F : 0x1A10A37F, 10, 0));
        head.addView(ic, llp(dp(32), dp(32)));
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        hc.setPadding(dp(9), 0, 0, 0);
        hc.addView(textView((unassigned?"未关联的历史文件 · ":"本条回复的产物 · ") + group.indices.size() + " 个文件", 13.5f, cTx, true));
        hc.addView(textView(unassigned?"缺少对应回复，保留原文件入口":"点文件预览，点右侧按钮下载", 11, cTx3, false));
        head.addView(hc, new LinearLayout.LayoutParams(0, WRAP, 1f));
        card.addView(head, llp(MATCH, WRAP));
        for (int i : group.indices) {
            JSONObject f = list.optJSONObject(i);
            if (f == null) continue;
            String name = f.optString("name", f.optString("rel", "文件"));
            String dir = f.optString("dir", "");
            long size = f.optLong("size", 0);
            final int idx = i; final String fname = name; final String fturn = turnId;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, 0);
            if (isImageName(name)) {
                ImageView thumb = new ImageView(this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(roundBg(cCard2, 10, cLine));
                final String purl = resourcePath("/api/preview?threadId=" + enc(tid) + "&turnId=" + enc(fturn) + "&idx=" + idx);
                loadImage(purl, thumb, 300);
                thumb.setOnClickListener(v -> showImageDialog(purl, fname));
                row.addView(thumb, llp(dp(44), dp(44)));
            } else {
                TextView ext = textView(extOf(name), 9, cTx2, true);
                ext.setGravity(Gravity.CENTER);
                ext.setBackground(roundBg(dark ? 0xFF363636 : 0xFFE8E8E8, 10, 0));
                row.addView(ext, llp(dp(44), dp(44)));
            }
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(10), 0, dp(6), 0);
            TextView nm = textView(name, 13, cTx, false);
            nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            String sub = (dir.isEmpty() ? "" : dir + " · ") + fmtSize(size) + " · " + ("new".equals(f.optString("change")) ? "新增" : "修改");
            TextView sb = textView(sub, 10.5f, cTx3, false);
            sb.setSingleLine(true); sb.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(nm); col.addView(sb);
            row.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
            String preview = resourcePath("/api/preview?threadId=" + enc(tid) + "&turnId=" + enc(fturn) + "&idx=" + idx);
            Runnable download = () -> downloadFinal(tid, fturn, idx, fname);
            row.setOnClickListener(v -> previewFile(preview, fname, isImageName(fname), isTextFile(fname), download));
            row.addView(action("download", "下载" + name, v -> download.run()));
            card.addView(row, llp(MATCH, WRAP));
        }
        msgBox.addView(card, llpMargin(MATCH, WRAP, 0, 0, 0, 16));
    }

    private String downloadUrl(String tid, String turnId, int idx) {
        return resourcePath("/api/download?threadId=" + enc(tid) + "&turnId=" + enc(turnId) + "&idx=" + idx);
    }

    private void downloadFinal(String tid, String turnId, int idx, String name) {
        downloadToDevice(downloadUrl(tid, turnId, idx), name);
    }
    private void downloadToDevice(String url, String name) {
        if(demoMode){toast("离线示例仅供预览");return;}
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadPath = url; pendingDownloadName = name;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);return;
        }
        if (connection == null || destroyed) return;
        String safe = DeviceDownloads.safe(name);
        toast("正在下载到手机 · " + safe);
        downloads.execute(() -> {
            for (int attempt = 0; attempt < 4 && !destroyed; attempt++) {
                try (RemoteResponse response = connection.open(url, null, 60000)) {
                    if (response.status != 200) { ui.post(() -> {if(!destroyed)toast("电脑无法提供文件，请刷新文件列表");}); return; }
                    String saved=DeviceDownloads.save(getApplicationContext(),response,safe);
                    ui.post(() -> {if(!destroyed)toast("已保存到下载/Codex Remote · "+saved);}); return;
                } catch (Exception e) {
                    if (destroyed || !connection.automatic() || attempt==3 || !(e instanceof java.io.IOException)) break;
                    try { Thread.sleep(ConnectionManager.backoff(attempt)); } catch(InterruptedException cancelled){return;}
                }
            }
            ui.post(() -> {if(!destroyed)toast("下载未完成，请检查连接和可用空间后重试");});
        });
    }
    private InputStream openPreviewStream(String url) throws java.io.IOException {
        if(demoMode)return new java.io.ByteArrayInputStream(OfflineChat.NOTES.getBytes(StandardCharsets.UTF_8));
        RemoteResponse data = connection.open(url, null, 30000);
        if (data.status!=200) {data.close();throw new java.io.IOException();}
        return new java.io.FilterInputStream(data.stream) {
            @Override public void close(){ data.close(); }
        };
    }
    private void loadImage(final String url, final ImageView iv, final int maxPx) {
        // Requests are shared within this Activity only. A newly paired computer gets a new cache.
        final String key = maxPx + ":" + url;
        Bitmap hit = thumbnails.get(key);
        if (hit != null) { iv.setTag(null); iv.setImageBitmap(hit); return; }
        List<java.lang.ref.WeakReference<ImageView>> waiting = waitingImages.get(key);
        boolean first = waiting == null;
        if (first) { waiting = new ArrayList<>(); waitingImages.put(key, waiting); }
        waiting.add(new java.lang.ref.WeakReference<>(iv));
        iv.setTag(waiting);
        if (!first) return;
        images.execute(() -> {
            Bitmap decoded = null;
            try (java.io.BufferedInputStream stream = new java.io.BufferedInputStream(openPreviewStream(url), 16384)) {
                // Header and pixels use a single response. Limit the bytes retained for reset().
                stream.mark(1024 * 1024);
                BitmapFactory.Options size = new BitmapFactory.Options();
                size.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(stream, null, size);
                if (size.outWidth < 1 || size.outHeight < 1) throw new java.io.IOException();
                stream.reset();
                BitmapFactory.Options options = new BitmapFactory.Options();
                int edge = Math.max(size.outWidth, size.outHeight);
                int sample = 1;
                while (edge / sample > maxPx) sample *= 2;
                options.inSampleSize = sample;
                decoded = BitmapFactory.decodeStream(stream, null, options);
            } catch (OutOfMemoryError e) { thumbnails.evictAll(); }
            catch (Exception ignored) { /* The placeholder remains actionable. */ }
            final Bitmap image = decoded;
            ui.post(() -> {
                List<java.lang.ref.WeakReference<ImageView>> targets = waitingImages.remove(key);
                if (destroyed || targets == null) return;
                if (image != null && maxPx <= 720) thumbnails.put(key, image);
                for (java.lang.ref.WeakReference<ImageView> ref : targets) {
                    ImageView target = ref.get();
                    if (target == null || target.getTag() != targets) continue;
                    target.setTag(null);
                    if (image == null) {
                        target.setImageResource(android.R.drawable.ic_menu_report_image);
                        target.setContentDescription("图片加载失败");
                        if (maxPx > 720 && target.isAttachedToWindow()) toast("无法预览此图片，刷新文件列表或下载后查看");
                    } else target.setImageBitmap(image);
                }
            });
        });
    }

    private void showImageDialog(final String url, String name) {
        Dialog d = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xEE000000);
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setContentDescription(name);
        loadImage(url, iv, 1600);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(MATCH, MATCH);
        ilp.setMargins(dp(8), dp(54), dp(8), dp(20));
        box.addView(iv, ilp);
        TextView title = textView(name, 13, 0xFFEEEEEE, false);
        title.setSingleLine(true); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(MATCH, dp(52));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(dp(16), 0, dp(56), 0);
        box.addView(title, tlp);
        Glyph x = new Glyph(this, "close", Color.WHITE, 23);
        x.setContentDescription("关闭图片");
        x.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        x.setBackground(circleBg(0xFF252525, 0));
        FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(dp(48), dp(48));
        xlp.gravity = Gravity.TOP | Gravity.END;
        xlp.setMargins(0, dp(4), dp(8), 0);
        x.setOnClickListener(v -> d.dismiss());
        box.addView(x, xlp);
        d.setContentView(box, new ViewGroup.LayoutParams(MATCH, MATCH));
        d.show();
    }

    // ==================== 底部弹层 ====================
    private LinearLayout sheetCard(String title) {
        LinearLayout body = stack(true);
        body.setTag(title);
        body.setPadding(dp(18), 0, dp(18), dp(22));
        return body;
    }
    private FrameLayout.LayoutParams overlayBounds(int maxWidth) {
        int width = getResources().getDisplayMetrics().widthPixels;
        boolean centered = width >= dp(650);
        FrameLayout.LayoutParams lp = flp(Math.min(dp(maxWidth),width-dp(20)),WRAP,
                centered ? Gravity.CENTER : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(0,dp(10),0,dp(10));
        return lp;
    }
    private void showSheetCard(LinearLayout body) {
        showSheetCard(body,null);
    }
    private void showSheetCard(LinearLayout body, Dialog existing) {
        boolean reuse = existing != null && existing == sheetDlg && existing.isShowing();
        if (!reuse) closeSheet();
        final Dialog dialog = reuse ? existing : new Dialog(this, dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        if (!reuse) dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = floatingSurface(26);
        if (panel instanceof GlassSurface) ((GlassSurface)panel).over(root);
        panel.setPadding(0, dp(9), 0, 0);
        View grab = new View(this);
        grab.setBackground(roundBg(dark ? 0xFF656565 : 0xFFD1D1D1, 3, 0));
        LinearLayout.LayoutParams grabLayout = llp(dp(36), dp(4));
        grabLayout.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(grab, grabLayout);
        LinearLayout head = stack(false);
        head.setPadding(dp(20), dp(4), dp(8), dp(5));
        TextView label = single(String.valueOf(body.getTag()), 19, cTx, true);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        head.addView(label, grow());
        Glyph close = action("close", "关闭", v -> closeSheet());
        close.setIcon("close",cTx2,cCard2);
        head.addView(close,llp(dp(40),dp(40)));
        head.setOnTouchListener(new View.OnTouchListener() {
            float down;
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: down = event.getRawY(); panel.animate().cancel(); break;
                    case MotionEvent.ACTION_MOVE: panel.setTranslationY(Math.max(0, event.getRawY() - down)); break;
                    case MotionEvent.ACTION_UP:
                        if (panel.getTranslationY() > dp(68)) { closeSheet(); return true; }
                        v.performClick();
                        panel.animate().translationY(0).setDuration(130).start(); break;
                    case MotionEvent.ACTION_CANCEL: panel.animate().translationY(0).setDuration(130).start(); break;
                }
                return true;
            }
        });
        panel.addView(head, llp(MATCH, WRAP));
        int screen = getResources().getDisplayMetrics().heightPixels;
        MaxScrollView sv = new MaxScrollView(this, Math.max(dp(128), (int)(screen * .87f) - dp(80)));
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(body, new ScrollView.LayoutParams(MATCH, WRAP));
        panel.addView(sv, llp(MATCH, WRAP));
        // A full-sized, transparent window keeps ownership of the bar colors even over a short sheet.
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(dark ? 0x90000000 : 0x3f000000);
        backdrop.setOnClickListener(v -> dialog.dismiss());
        panel.setClickable(true);
        panel.setFocusableInTouchMode(true);
        backdrop.addView(panel, overlayBounds(520));
        dialog.setContentView(backdrop);
        panel.requestFocus();
        Window w = dialog.getWindow();
        prepareOverlay(w);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> {
            if (sheetDlg == dialog) { sheetDlg = null; browseMore = false; }
            if (!destroyed && sheetDlg == null) applySystemBars();
        });
        sheetDlg = dialog;
        if (!reuse) {
            dialog.show();
            arrive(panel);
        }
        w.setLayout(MATCH, MATCH);
        SystemBars.apply(w, dark, dark ? 0xFF0F0F0F : 0xFFC0C0C0, dark ? 0xFF0F0F0F : 0xFFC0C0C0);
    }
    private void closeSheet() {
        if (modelPopover != null) modelPopover.dismiss();
        if (sheetDlg != null) { sheetDlg.dismiss(); sheetDlg = null; }
        browseMore = false;
    }
    private static class MaxScrollView extends ScrollView {
        final int maxH;
        MaxScrollView(Context c, int maxH) { super(c); this.maxH = maxH; }
        @Override protected void onMeasure(int wSpec, int hSpec) {
            int limit = MeasureSpec.getMode(hSpec) == MeasureSpec.UNSPECIFIED ? maxH : Math.min(maxH, MeasureSpec.getSize(hSpec));
            super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
        }
    }

    private void addSectionLabel(LinearLayout parent, String text) {
        TextView tv = textView(text, 13, cTx3, true);
        tv.setPadding(dp(2), dp(15), dp(2), dp(8));
        parent.addView(tv, llp(MATCH, WRAP));
    }

    private void addHint(LinearLayout parent, String text) {
        TextView tv = textView(text, 12.5f, cTx3, false);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(dp(2), dp(7), dp(2), dp(12));
        parent.addView(tv, llp(MATCH, WRAP));
    }

    private TextView makePrimary(String label) {
        TextView b = textView(label, 15.5f, cBg, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(touch(cTx, 27));
        b.setMinimumHeight(dp(52));
        b.setPadding(0, dp(12), 0, dp(12));
        return b;
    }

    private EditText makeInput(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(cTx3);
        e.setText(value);
        e.setTextColor(cTx);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        e.setSingleLine(true);
        e.setBackground(roundBg(cCard2, 16, 0));
        e.setMinHeight(dp(48));
        e.setPadding(dp(12), dp(11), dp(12), dp(11));
        return e;
    }

    // ==================== 思考强度 / 模型选择 ====================
    private String[] effortsFor(String mid) {
        for (int i = 0; i < modelsArr.length(); i++) {
            JSONObject m = modelsArr.optJSONObject(i);
            if (m != null && mid.equals(m.optString("id"))) {
                JSONArray a = m.optJSONArray("efforts");
                if (a == null || a.length()==0) a = m.optJSONArray("supported_reasoning_levels");
                if (a == null || a.length()==0) a = m.optJSONArray("supportedReasoningEfforts");
                if (a != null && a.length() > 0) {
                    java.util.LinkedHashSet<String> levels = new java.util.LinkedHashSet<>();
                    for (int j = 0; j < a.length(); j++) {
                        JSONObject level = a.optJSONObject(j);
                        String name = level == null ? (a.isNull(j) ? "" : a.optString(j)) :
                                value(level,"reasoningEffort",value(level,"reasoning_effort",value(level,"effort","")));
                        if (!name.trim().isEmpty()) levels.add(name.trim());
                    }
                    if (levels.remove("persistent")) levels.add("persistent");
                    if (!levels.isEmpty()) return levels.toArray(new String[0]);
                }
            }
        }
        return EFFORT_KEYS;
    }

    private void openModelSheet(boolean quickEffortOnly) {
        if (syncingModel) { toast("正在同步模型设置");return; }
        if (isReadOnly()) { toast(isArchived() ? "归档对话仅可查看" : "电脑端正在处理，暂时只能查看"); return; }
        String initial = model.isEmpty() ? value(modelsArr.optJSONObject(0), "id", "") : model;
        if (initial.isEmpty()) { toast("正在等待电脑提供可用模型"); return; }
        closeSheet();
        modelPopover = new ModelPopover(initial,quickEffortOnly);
        root.addView(modelPopover,flp(MATCH,MATCH,Gravity.TOP));
    }

    /** One in-window popover keeps the composer, keyboard and background in place. */
    private final class ModelPopover extends FrameLayout {
        private final String target = currentThreadId;
        private final int version = selectionVersion;
        private final android.graphics.Rect anchor = new android.graphics.Rect();
        private final LinearLayout panel = floatingSurface(21);
        private final LinearLayout controls = stack(true);
        private final TextView title = single("",16,cTx,true);
        private final TextView subtitle = single("",13.5f,cTx3,false);
        private final Glyph arrow = new Glyph(MainActivity.this,"right",cTx3,13);
        private final Glyph reset = new Glyph(MainActivity.this,"reset",cTx3,18);
        private final EffortSlider slider = new EffortSlider(MainActivity.this,dark,this::preview,this::commit,this::hold);
        private final Runnable restoreSubtitle = () -> showSubtitle(null);
        private final int mainAccess = mainCol.getImportantForAccessibility(), sideAccess = drawer.getImportantForAccessibility();
        private String choice, observedModel = model, observedEffort = effort;
        private String[] levels;
        private int defaultIndex;
        private boolean listing, entered;

        ModelPopover(String initial,boolean quick) {
            super(MainActivity.this);
            choice = initial;
            setOnClickListener(v -> collapse());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setMotionEventSplittingEnabled(false);
            mainCol.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            drawer.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            panel.setClickable(true);
            panel.setElevation(dp(8));
            if (panel instanceof GlassSurface) ((GlassSurface)panel).over(mainCol);
            if (Build.VERSION.SDK_INT >= 28) panel.setAccessibilityPaneTitle("模型与思考强度");
            addView(panel,flp(WRAP,WRAP,Gravity.TOP));
            controls.setPadding(dp(10),dp(8),dp(10),dp(5));
            FrameLayout head = new FrameLayout(getContext());
            LinearLayout labels = stack(true);
            labels.setGravity(Gravity.CENTER);
            labels.setPadding(dp(30),0,dp(30),0);
            labels.setBackground(touch(0,15));
            labels.setOnClickListener(v -> { if(!syncingModel) showModels(); });
            labels.setFocusable(true);
            title.setGravity(Gravity.CENTER);
            title.setIncludeFontPadding(false);
            labels.addView(title,llp(MATCH,Math.max(dp(23),sp(22))));
            LinearLayout line = stack(false);
            line.setGravity(Gravity.CENTER);
            subtitle.setGravity(Gravity.CENTER);
            subtitle.setIncludeFontPadding(false);
            line.addView(subtitle,new LinearLayout.LayoutParams(WRAP,WRAP,1));
            line.addView(arrow,llpMargin(dp(14),dp(16),2,0,0,0));
            labels.addView(line,llp(WRAP,Math.max(dp(22),sp(20))));
            head.addView(labels,flp(MATCH,WRAP,Gravity.CENTER));
            reset.setContentDescription("恢复默认思考强度");
            reset.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            reset.setFocusable(true);
            reset.setOnClickListener(v -> resetEffort());
            reset.setBackground(touch(0,18));
            head.addView(reset,flp(dp(38),dp(44),Gravity.END|Gravity.TOP));
            controls.addView(head,llp(MATCH,WRAP));
            slider.setEffects(!reduceMotion,glassMode==0);
            controls.addView(slider,llpMargin(MATCH,dp(48),0,4,0,0));
            bind();
            if (quick || modelsArr.length()==0) showControls(); else showModels();
        }

        @Override protected void onMeasure(int w,int h) {
            int width = MeasureSpec.getSize(w), height = MeasureSpec.getSize(h);
            setMeasuredDimension(width,height);
            int available = Math.min(width,chatWidth)-dp(80);
            if (available < dp(240)) available = Math.min(width,chatWidth)-dp(20);
            int panelWidth = Math.min(Math.max(dp(292),sp(235)),available);
            panel.measure(MeasureSpec.makeMeasureSpec(Math.max(1,panelWidth),MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.max(1,height-dp(18)),MeasureSpec.AT_MOST));
        }

        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            modelPill.getDrawingRect(anchor);
            root.offsetDescendantRectToMyCoords(modelPill,anchor);
            int w=panel.getMeasuredWidth(), h=panel.getMeasuredHeight(), margin=dp(9);
            int x=Math.max(mainCol.getLeft()+margin,Math.min(anchor.right-w,getWidth()-w-margin));
            int y=Math.max(margin,Math.min(anchor.top-margin-h,getHeight()-h-margin));
            panel.layout(x,y,x+w,y+h);
            if (!entered) {
                entered = true;
                panel.setPivotX(Math.min(w,Math.max(0,anchor.centerX()-x)));
                panel.setPivotY(h);
                if (!reduceMotion) {
                    panel.setAlpha(.35f);
                    panel.setScaleX(.68f);
                    panel.setScaleY(.46f);
                    panel.setTranslationY(dp(12));
                    if (panel instanceof GlassSurface) {
                        ((GlassSurface)panel).setOpening(0);
                        panel.animate().setUpdateListener(a ->
                                ((GlassSurface)panel).setOpening(Math.min(1,a.getAnimatedFraction())));
                    }
                    panel.animate().alpha(1).scaleX(1).scaleY(1).translationY(0)
                            .setDuration(295).setInterpolator(SPRING).start();
                }
            }
        }

        private void replacePage(View page) {
            panel.removeAllViews();
            panel.addView(page,llp(MATCH,WRAP));
            if (entered && !reduceMotion) {
                page.animate().cancel();
                page.setTranslationX(dp(listing ? 12 : -12));
                page.setAlpha(.5f);
                page.animate().alpha(1).translationX(0).setDuration(185).setInterpolator(EASE).start();
            }
        }
        private void showControls() {
            listing = false;
            replacePage(controls);
        }
        private void showModels() {
            if (modelsArr.length()==0) { toast("正在等待可用模型"); return; }
            listing = true;
            MaxScrollView modelList = new MaxScrollView(getContext(),dp(310));
            LinearLayout list = stack(true);
            list.setPadding(dp(7),dp(6),dp(7),dp(6));
            modelList.addView(list,new ScrollView.LayoutParams(MATCH,WRAP));
            LinearLayout header = stack(false);
            header.addView(new Glyph(getContext(),"back",cTx2,17),llp(dp(34),dp(24)));
            header.addView(single("选择模型",14,cTx2,true),grow());
            header.setBackground(touch(0,14));
            header.setOnClickListener(v -> showControls());
            header.setContentDescription("返回思考强度");
            list.addView(header,llp(MATCH,dp(42)));
            for (int i = 0; i < modelsArr.length(); i++) {
                JSONObject m = modelsArr.optJSONObject(i);
                String id = value(m, "id", "");
                if (id.isEmpty()) continue;
                boolean selected = id.equals(choice);
                LinearLayout row = stack(false);
                row.setMinimumHeight(dp(46));
                row.setBackground(touch(selected ? (dark ? 0x1fffffff : 0x0e000000) : 0, 14));
                row.setSelected(selected);
                row.setPadding(dp(4),dp(6),dp(10),dp(6));
                row.setTooltipText(id);
                Glyph tick = new Glyph(getContext(),"check",cTx,18);
                tick.setVisibility(selected?View.VISIBLE:View.INVISIBLE);
                row.addView(tick,llp(dp(30),dp(28)));
                row.addView(textView(modelShort(id),14.5f,cTx,false),grow());
                row.setOnClickListener(v -> {
                    if (syncingModel) return;
                    choice = id;
                    bind();
                    showControls();
                    int position = java.util.Arrays.asList(levels).indexOf(effort);
                    if (position >= 0) commit(position);
                    else announceForAccessibility("该模型不支持原档位，请选择思考强度");
                });
                list.addView(row,llp(MATCH,WRAP));
                if (selected) modelList.post(()->modelList.scrollTo(0,Math.max(0,row.getBottom()-modelList.getHeight())));
            }
            replacePage(modelList);
        }

        private void bind() {
            levels = effortsFor(choice);
            String preferred = "";
            for (int i=0;i<modelsArr.length();i++) {
                JSONObject item=modelsArr.optJSONObject(i);
                if (choice.equals(value(item,"id",""))) {
                    preferred=value(item,"defaultEffort",value(item,"defaultReasoningEffort",""));
                    break;
                }
            }
            defaultIndex = Math.max(0,java.util.Arrays.asList(levels).indexOf(preferred));
            int index = java.util.Arrays.asList(levels).indexOf(effort);
            slider.bind(levels,index);
            preview(index);
        }
        private void resetEffort() {
            if (syncingModel || "persistent".equals(levels[defaultIndex])) return;
            slider.bind(levels,defaultIndex);
            preview(defaultIndex);
            commit(defaultIndex);
        }
        private void preview(int index) {
            String key = index < 0 ? "" : levels[index];
            title.setText(index < 0 ? "请选择思考强度" : effortLabel(key));
            title.setTextColor(effortColor(key));
            reset.setVisibility(index == defaultIndex || "persistent".equals(levels[defaultIndex]) ?
                    View.INVISIBLE : View.VISIBLE);
            showSubtitle("ultra".equals(key) && !"ultra".equals(effort) ? "使用额度消耗更快" : null);
        }
        private void hold(int state) {
            showSubtitle(state==1 ? "继续按住即可启用" : state==2 ? "松开即可启用" :
                    state==3 ? "按住 ∞ 启用 Persistent" : null);
            if (state==1 || state==2) removeCallbacks(restoreSubtitle);
        }
        private void showSubtitle(String hint) {
            removeCallbacks(restoreSubtitle);
            subtitle.setText(hint == null ? modelShort(choice) : hint);
            subtitle.setTextColor(hint == null ? cTx3 : effortColor("persistent"));
            arrow.setVisibility(hint == null ? View.VISIBLE : View.GONE);
            if (hint != null) postDelayed(restoreSubtitle,2500);
        }
        void back() { if (listing) showControls(); else collapse(); }
        void collapse() {
            if (reduceMotion || modelPopover != this) { dismiss(); return; }
            panel.animate().cancel();
            panel.setPivotY(panel.getHeight());
            panel.animate().setUpdateListener(a -> {
                if (panel instanceof GlassSurface) ((GlassSurface)panel).setOpening(1-a.getAnimatedFraction());
            }).scaleX(.76f).scaleY(.55f).alpha(0).translationY(dp(11))
                    .setDuration(145).setInterpolator(EASE).withEndAction(this::dismiss).start();
        }
        void dismiss() {
            if (modelPopover != this) return;
            modelPopover = null;
            panel.animate().cancel();
            mainCol.setImportantForAccessibility(mainAccess);
            drawer.setImportantForAccessibility(sideAccess);
            removeCallbacks(restoreSubtitle);
            root.removeView(this);
        }
        void onSettingsChanged() {
            if (version != selectionVersion || !target.equals(currentThreadId) || isReadOnly()) {
                dismiss();
                return;
            }
            if (syncingModel || observedModel.equals(model) && observedEffort.equals(effort)) return;
            observedModel = model;
            observedEffort = effort;
            choice = model;
            bind();
            if (listing) showModels();
        }
        private void commit(int index) {
            if (modelPopover != this || syncingModel || index < 0) return;
            String key = levels[index];
            if (model.equals(choice) && effort.equals(key)) return;
            if (version != selectionVersion || !target.equals(currentThreadId) || isReadOnly() || selecting) {
                dismiss(); toast("对话已变化，请重新选择"); return;
            }
            if (!online || !ready) { dismiss(); toast("等待电脑连接后再同步"); return; }
            if (!java.util.Arrays.asList(effortsFor(choice)).contains(key)) { bind(); return; }
            slider.setEnabled(false);
            saveModelSettings(this,choice,key);
        }
    }

    private void saveModelSettings(ModelPopover popup,String chosenModel,String chosenEffort) {
        final int version = selectionVersion, revision = modelRevision;
        final String target = currentThreadId;
        JSONObject body = selectionBody();
        try { body.put("model", chosenModel); body.put("effort", chosenEffort); } catch (Exception ignored) {}
        syncingModel=true;
        updateSendButton();
        apiPost("/api/settings", body, new JsonCb() {
            @Override public void onOk(JSONObject j) {
                syncingModel=false;
                updateSendButton();
                if (version != selectionVersion || !currentThreadId.equals(target) || !target.equals(value(j, "threadId", target))) {
                    popup.dismiss(); return;
                }
                if (revision == modelRevision) {
                    model = value(j, "model", chosenModel);
                    effort = value(j, "effort", chosenEffort);
                    try { stateObj.put("model", model); stateObj.put("effort", effort); } catch (Exception ignored) {}
                }
                if (modelPopover == popup) {
                    popup.slider.setEnabled(true);
                    if (model.equals(chosenModel) && effort.equals(chosenEffort)) {
                        popup.observedModel = model;
                        popup.observedEffort = effort;
                    } else {
                        popup.choice = model;
                        popup.bind();
                    }
                }
                updateHeader();
            }
            @Override public void onErr(String msg) {
                syncingModel=false; updateSendButton();
                if (modelPopover == popup) { popup.choice = model; popup.bind(); }
                toast("同步失败：" + msg);
            }
        });
    }

    // ==================== 设置 / 更多 / 加号 ====================
    private void openSettingsSheet() { openSettingsSheet(null); }
    private void refreshAppearance() {
        Dialog active = sheetDlg;
        rebuildThemedUi();
        openSettingsSheet(active);
    }
    private void openSettingsSheet(Dialog active) {
        final LinearLayout card = sheetCard("设置");
        addSectionLabel(card, "外观");
        String[] themes={"system","light","dark"};
        int theme=Math.max(0,java.util.Arrays.asList(themes).indexOf(themeMode));
        card.addView(tabs(new String[]{"跟随系统","浅色","深色"},theme,i -> {
            themeMode=themes[i];
            prefs.edit().putString("theme",themeMode).apply();
            refreshAppearance();
        }),llp(MATCH,WRAP));
        addSectionLabel(card,"界面材质");
        card.addView(tabs(new String[]{"液态玻璃","加深玻璃","实色"},glassMode,i->{
            if (glassMode==i) return;
            prefs.edit().putInt("surface",i).apply();
            refreshAppearance();
        }),llp(MATCH,WRAP));
        card.addView(toggleRow("减少动态效果","",reduceMotion,v->{
            prefs.edit().putBoolean("reduceMotion",!reduceMotion).apply();
            refreshAppearance();
        }));
        card.addView(makeSheetRow("shield","等待确认",String.valueOf(pendingApprovals.size()),v->{closeSheet();refreshApprovals();reviewApprovals();}));
        card.addView(makeSheetRow("panel",demoMode?"离线模拟选项":"离线模拟","",v->{
            if (demoMode) demoOptions(); else {closeSheet(); startActivity(new Intent(this,MainActivity.class).putExtra("practice",true));}
        }));

        addSectionLabel(card, "个性化");
        card.addView(makeSheetRow("rename", "称呼与应用名称", userName + " · " + appName, v -> editPreferences(false)));
        card.addView(makeSheetRow("folder", "工作区", cwd.isEmpty() ? "选择电脑上的目录" : cwd, v -> editPreferences(true)));
        addSectionLabel(card, "常用功能");
        card.addView(makeSheetRow("spark", "模型与思考强度", modelShort() + " · " + effortLabel(effort), v -> { closeSheet(); openModelSheet(false); }));
        card.addView(makeSheetRow("library", "资料库", "查看历史产物和工作区文件", v -> { closeSheet(); openLibraryPage(); }));
        if (!demoMode) {
        addSectionLabel(card, "连接");
        card.addView(makeSheetRow("globe", "连接设置", (online && ready ? "已连接 · " : "等待连接 · ") + (connection==null?"局域网直连":connection.label()),v->openConnectionSheet()));
        if (!online && !connectionIssue.isEmpty()) addHint(card, connectionIssue);
        card.addView(makeSheetRow("link", "粘贴连接码或链接", "也可以从图片识别二维码", v -> openPairing(null)));
        card.addView(makeSheetRow("scan", "重新扫码连接", "扫描电脑上配对页的二维码", v -> { closeSheet(); startScan(); }));
        }
        card.addView(makeSheetRow("file","软件许可","Codex 远程、ZXing 和 WebRTC",v->openLicenses()));
        TextView ver = textView(appName + " " + versionName() + " · 原生 Android", 11, cTx3, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, dp(14), 0, 0);
        card.addView(ver, llp(MATCH, WRAP));
        showSheetCard(card,active);
    }

    private void openLicenses(){
        LinearLayout card=sheetCard("软件许可");
        String[][] entries={{"Codex 远程","MIT + NO CLAUDE · 1.0","LICENSE"},{"历史版本 v1.8.0","MIT","v1.8.0-MIT.txt"},{"ZXing Core 3.5.3","Apache 2.0","Apache-2.0.txt"},
                {"WebRTC Android SDK","MIT · 打包工具","webrtc-sdk-MIT.txt"},
                {"WebRTC 及第三方组件","BSD 及各组件许可","WebRTC-notices.txt"}};
        for(String[] item:entries)card.addView(makeSheetRow("file",item[0],item[1],v->{
            Dialog source=sheetDlg;
            io.execute(()->{
                try(InputStream in=getAssets().open("licenses/"+item[2])){
                    String content=readAll(in);
                    ui.post(()->{if(!destroyed && source==sheetDlg)showLicense(item[0],content,0);});
                }catch(Exception e){ui.post(()->{if(!destroyed)toast("未能读取许可文件");});}
            });
        }));
        showSheetCard(card);
    }
    private void showLicense(String title,String content,int page){
        final int size=8000,count=Math.max(1,(content.length()+size-1)/size);
        LinearLayout card=sheetCard(title);
        card.addView(makeSheetRow("back","返回软件许可",count>1?"第 "+(page+1)+" / "+count+" 页":"",v->openLicenses()));
        if(page>0)card.addView(makeSheetRow("back","上一页","",v->showLicense(title,content,page-1)));
        TextView copy=textView(content.substring(page*size,Math.min(content.length(),(page+1)*size)),13,cTx,false);
        copy.setTextIsSelectable(true);copy.setLineSpacing(dp(2),1f);copy.setPadding(dp(8),dp(12),dp(8),dp(12));
        card.addView(copy,llp(MATCH,WRAP));
        if(page+1<count)card.addView(makeSheetRow("right","下一页","",v->showLicense(title,content,page+1)));
        showSheetCard(card);
    }
    private int connectionMode(){
        if(connection!=null)return connection.mode();
        return Math.max(0,java.util.Arrays.asList(ConnectionManager.MODES).indexOf(prefs.getString("mode","auto")));
    }
    private String relayOrigin(){return connection!=null && connection.device.legacy==null ? connection.device.relay : "";}
    private boolean legacyRelay(){return connection!=null && connection.device.legacyRelay;}
    private boolean allowedRelay(){return !relayOrigin().isEmpty() && prefs.getBoolean("relayAllowed",false);}
    private void updateRoute(int mode,boolean allow){
        prefs.edit().putBoolean("relayAllowed",allow).putString("mode",ConnectionManager.MODES[mode]).apply();
        if(connection!=null)connection.reset(true);
        openConnectionSheet();
    }
    private LinearLayout toggleRow(String label,String detail,boolean checked,View.OnClickListener run){
        LinearLayout row=stack(false);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(5),dp(9),dp(4),dp(9));
        row.setMinimumHeight(dp(56));row.setBackground(touch(0,16));row.setOnClickListener(run);
        LinearLayout col=stack(true);col.setPadding(0,0,dp(12),0);
        col.addView(textView(label,15.5f,cTx,false));
        if(!detail.isEmpty())col.addView(textView(detail,12.5f,cTx3,false),llpMargin(MATCH,WRAP,0,3,0,0));
        row.addView(col,grow());
        android.widget.Switch button=new android.widget.Switch(this);button.setChecked(checked);button.setShowText(false);
        button.setClickable(false);button.setFocusable(false);button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.setTrackTintList(ColorStateList.valueOf(checked?cGreen:cLine2));
        button.setThumbTintList(ColorStateList.valueOf(checked?cGreen:dark?0xffbbbbbb:0xffeeeeee));
        row.setContentDescription(label+"，"+(checked?"已开启":"已关闭"));row.addView(button,llp(WRAP,WRAP));
        return row;
    }
    private void openConnectionSheet(){
        if(destroyed)return;
        LinearLayout card=sheetCard("连接设置");
        LinearLayout info=stack(true);info.setPadding(dp(15),dp(14),dp(15),dp(14));info.setBackground(roundBg(cCard2,18,0));
        TextView title=textView("",16,cTx,true),stats=textView("",13,cTx2,false),extra=textView("",12.5f,cTx3,false);
        info.addView(title,llp(MATCH,WRAP));info.addView(stats,llpMargin(MATCH,WRAP,0,5,0,0));
        boolean more=prefs.getBoolean("advancedNetwork",false);
        if(more)info.addView(extra,llpMargin(MATCH,WRAP,0,7,0,0));
        card.addView(info,llp(MATCH,WRAP));
        TextView warning=textView("",13,cTx2,false);warning.setPadding(dp(4),dp(7),dp(4),dp(7));
        card.addView(warning,llp(MATCH,WRAP));
        if(connection!=null && connection.device.legacy!=null)addHint(card,"旧版局域网配对只支持同一网络。请在电脑打开 Codex 远程，再复制一次性连接码。");
        card.addView(makeSheetRow("filter","连接策略",ConnectionManager.NAMES[connectionMode()],v->openRouteModes()));
        card.addView(makeSheetRow("refresh","重新连接","读取当前进度，不重新提交任务",v->{if(connection!=null)connection.reset(true);else toast("离线演示");}));
        addSectionLabel(card,"连接选项");
        boolean reconnect=prefs.getBoolean("autoReconnect",true),relay=allowedRelay();
        card.addView(toggleRow("自动重连","断开后逐步延长重试间隔，最长 15 秒",reconnect,v->{
            prefs.edit().putBoolean("autoReconnect",!reconnect).apply();
            if(reconnect){
                ui.removeCallbacks(reconnectStream);ui.removeCallbacks(retryConnect);
                if(!online && connection!=null)connection.pause();
                updateBusy();
            }
            else if(!online&&connection!=null)connection.reset(true);
            openConnectionSheet();
        }));
        card.addView(toggleRow("允许中继",relay?(legacyRelay()?"未端到端加密 · ":"端到端加密 · ")+relayOrigin():"默认关闭。直连失败时可选用自己的服务器",relay,v->{
            if(relay)updateRoute(connectionMode()==3?0:connectionMode(),false);
            else confirmRelay(connectionMode());
        }));
        boolean stun=connection==null?prefs.getBoolean("stunAllowed",false):connection.stun();
        card.addView(toggleRow("准备跨网直连","允许 STUN 查询网络地址。自动模式下会在局域网内预先尝试直连",stun,v->{
            prefs.edit().putBoolean("stunAllowed",!stun).apply();
            if(connection!=null)connection.resetPeer();openConnectionSheet();
        }));
        card.addView(makeSheetRow("clock","P2P 超时",prefs.getInt("p2pTimeout",8)+" 秒",v->openRtcTimeout()));
        card.addView(toggleRow("高级连接信息","查看消息流、上次响应与设备编号",more,v->{prefs.edit().putBoolean("advancedNetwork",!more).apply();openConnectionSheet();}));
        addSectionLabel(card,"重新配对");
        card.addView(makeSheetRow("scan","扫码连接电脑","扫描局域网码或跨网直连码",v->{closeSheet();startScan();}));
        card.addView(makeSheetRow("link","粘贴连接码或链接","也可选择二维码图片",v->openPairing(null)));
        addHint(card,relay ? "选择「仅中继」可以验证服务器连接。返回「自动」后优先直连。关闭「允许中继」可停止手机使用中继。" : "网络变化后若无法直连，需重新交换连接码。设备编号可在电脑配对页核对和撤销。");
        Runnable refresh=new Runnable(){
            @Override public void run(){
                if(destroyed)return;
                ConnectionManager cm=connection;
                String kind=cm==null?"等待连接":cm.label();
                warning.setText(connectionIssue);
                warning.setVisibility(!online&&!connectionIssue.isEmpty()?View.VISIBLE:View.GONE);
                title.setText((online ? (ready?"已连接":"等待电脑就绪") : "未连接")+" · "+kind);
                title.setTextColor(online&&ready?cGreen:cTx);
                String delay=!online||cm==null||cm.latency<0?"等待测量":cm.latency+" ms";
                stats.setText((cm==null?"正在检测网络":cm.network())+"  ·  "+delay+"\n"+(cm==null?"":cm.address()));
                if(more){
                    long responseAt=Math.max(lastResponseAt,cm==null?0:cm.lastPing);
                    long age=Math.max(0,nowMs()-responseAt);
                    String ping=responseAt==0?"尚未收到":age<1000?"不到 1 秒前":(age/1000)+" 秒前";
                    String flow=!online?"已断开":!liveSync?"兼容模式":nowMs()-lastWire<silenceLimit()?"实时推送":checkingTail?"正在补收":"等待推送";
                    extra.setText("消息流  "+flow+"     上次响应  "+ping+"\n重连  "+(cm==null?0:cm.retries)+" 次\n候选类型  "+(cm==null?"未连接":cm.candidates())+"\n设备编号  "+(cm==null?"暂不可用":cm.device.legacy!=null?"旧链接":cm.device.id()));
                }
                if(info.isAttachedToWindow())info.postDelayed(this,500);
            }
        };
        refresh.run();showSheetCard(card);info.postDelayed(refresh,500);
    }
    private void openRouteModes(){
        LinearLayout card=sheetCard("连接策略");
        String[] notes={allowedRelay()?"先尝试局域网，再尝试 P2P，最后使用中继":"优先局域网，其次 WebRTC 直连。中继已关闭", "只在手机能直接访问电脑时使用", "只用 WebRTC 传输业务数据，可在局域网内协商或交换双向码", legacyRelay()?"旧中继 · 未端到端加密":"仅通过端到端加密中继连接"};
        for(int i=0;i<ConnectionManager.NAMES.length;i++){
            int entry=i;
            card.addView(makeSheetRow(connectionMode()==i?"check":"globe",ConnectionManager.NAMES[i],notes[i],v->{
                if(entry==3&&!allowedRelay())confirmRelay(entry);else updateRoute(entry,allowedRelay());
            }));
        }
        addHint(card,"移动数据、其他 Wi-Fi 和公司网络都可以尝试直连。部分运营商或防火墙会限制 UDP，连接可能失败。");
        showSheetCard(card);
    }
    private void confirmRelay(int mode){
        LinearLayout card=sheetCard("允许通过中继连接？");
        if(relayOrigin().isEmpty()){
            addHint(card,"当前配对未包含中继地址。在电脑的「连接设置」导入中继配置，勾选「加密中继」后重新生成配对码。");
            card.addView(makeSheetRow("link","粘贴连接码或链接","从自己的电脑复制新码",v->openPairing(null)));
        }else{
            TextView url=textView(relayOrigin(),15,cTx,true);url.setPadding(dp(4),dp(8),dp(4),dp(8));card.addView(url);
            addHint(card,legacyRelay()?"旧协议未端到端加密。服务器可读取或记录会话、命令结果、代码和文件。建议升级电脑和中继后重新配对。":"端到端加密 v1。只有手机和电脑能解密中继传输的业务内容。服务器仍能看到网络地址、时间和流量大小。验证失败时不会切换到旧协议。");
            addHint(card,"这与模型 API 中转服务相互独立。开启后可随时关闭。");
            TextView confirm=makePrimary(legacyRelay()?"请重新配对以使用加密中继":"允许使用此中继");confirm.setEnabled(!legacyRelay());confirm.setOnClickListener(v->updateRoute(mode,true));card.addView(confirm,llp(MATCH,WRAP));
        }
        card.addView(makeSheetRow("back","返回连接设置","保持当前选择",v->openConnectionSheet()));showSheetCard(card);
    }
    private void openRtcTimeout(){
        LinearLayout card=sheetCard("P2P 超时");int current=prefs.getInt("p2pTimeout",8);
        for(int sec:new int[]{5,8,12,20,30})card.addView(makeSheetRow(sec==current?"check":"clock",sec+" 秒",sec==8?"默认":"",v->{prefs.edit().putInt("p2pTimeout",sec).apply();openConnectionSheet();}));
        addHint(card,"仅影响自动协商。手动回传时，连接码的有效期最长为 10 分钟。");showSheetCard(card);
    }
    private void editPreferences(boolean workspace) {
        LinearLayout card = sheetCard(workspace ? "更改工作区" : "称呼与应用名称");
        String before = cwd;
        EditText first = makeInput(workspace ? "例如 D:/项目" : "输入你的称呼", workspace ? cwd : userName);
        EditText second = workspace ? null : makeInput("Codex 远程", appName);
        addSectionLabel(card, workspace ? "电脑上的文件夹路径" : "你的称呼");
        card.addView(first, llp(MATCH, WRAP));
        if (second != null) {
            addSectionLabel(card, "应用显示名称");
            card.addView(second, llp(MATCH, WRAP));
        }
        addHint(card, workspace ? "新对话会在这个文件夹中工作，已有对话保留原来的项目。" : "名称会同步到电脑和其他已连接的设备。留空可恢复默认名称。");
        TextView save = makePrimary("保存");
        card.addView(save, llp(MATCH, WRAP));
        showSheetCard(card);
        final Dialog target = sheetDlg;
        save.setOnClickListener(v -> {
            String entry = first.getText().toString().trim();
            if (workspace && entry.isEmpty()) { first.setError("请输入完整路径"); return; }
            if (workspace && !before.equals(cwd)) { toast("工作区已变化，请重新打开设置"); closeSheet(); return; }
            JSONObject body = new JSONObject();
            try {
                if (workspace) body.put("cwd", entry);
                else { body.put("userName", entry); body.put("appName", second.getText().toString().trim()); }
            } catch (Exception ignored) { return; }
            if (!online) { toast("电脑已断开，连接后再保存"); return; }
            v.setEnabled(false);
            save.setText("正在保存…");
            apiPost("/api/settings", body, new JsonCb() {
                @Override public void onOk(JSONObject result) {
                    if (workspace) setWorkspace(value(result, "cwd", entry));
                    else {
                        userName = value(result, "userName", userName);
                        appName = value(result, "appName", appName);
                        try { stateObj.put("userName", userName); stateObj.put("appName", appName); } catch (Exception ignored) {}
                    }
                    applyIdentity(); updateHeader();
                    if (target == sheetDlg) { closeSheet(); openSettingsSheet(); }
                    toast("已保存");
                }
                @Override public void onErr(String msg) {
                    save.setText("保存"); save.setEnabled(true); toast("保存失败，" + msg);
                }
            });
        });
    }
    private void setWorkspace(String path) {
        cwd = path;
        try { stateObj.put("cwd", cwd); } catch (Exception ignored) {}
        updateHeader();
    }

    private LinearLayout makeSheetRow(String icon, String title, String sub, View.OnClickListener click) {
        LinearLayout row = stack(false);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(6), dp(10), dp(6), dp(10));
        row.setBackground(touch(0, 16));
        row.setOnClickListener(click);
        row.addView(new Glyph(this, icon, cTx, 23), llp(dp(30), dp(32)));
        LinearLayout col = stack(true);
        col.setPadding(dp(12), 0, dp(8), 0);
        col.addView(single(title, 15.5f, cTx, false));
        if (sub != null && !sub.isEmpty()) {
            TextView info = textView(sub, 12.5f, cTx3, false);
            info.setMaxLines(2); info.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(info, llpMargin(MATCH, WRAP, 0, 3, 0, 0));
        }
        row.addView(col, grow());
        row.addView(new Glyph(this, "right", cTx3, 16), llp(dp(18), dp(20)));
        return row;
    }
    private void openMoreSheet() {
        LinearLayout card = sheetCard("对话选项");
        if (!currentThreadId.isEmpty()) {
            String id = currentThreadId;
            if (!isReadOnly()) card.addView(makeSheetRow("rename", "重命名", "", v -> renameDialog(id, value(curThread, "title", "新对话"))));
            boolean archive = !isArchived();
            if (archive && (isBusy() || isReadOnly() || sending)) addHint(card, "任务运行期间无法归档");
            else card.addView(makeSheetRow(archive ? "archive" : "restore", archive ? "归档当前对话" : "取消归档", "同步到电脑", v -> {
                closeSheet(); if (id.equals(currentThreadId)) archiveThread(id, archive);
            }));
        }
        card.addView(makeSheetRow("compose", "新建对话", "", v -> { closeSheet(); newThread(); }));
        if (!demoMode) {
        card.addView(makeSheetRow("link", "粘贴连接码或链接", "连接其他电脑或恢复跨网直连", v -> openPairing(null)));
        card.addView(makeSheetRow("globe", "连接设置", "查看网络、连接方式与中继选项", v->openConnectionSheet()));
        card.addView(makeSheetRow("refresh", "刷新连接", "重新读取电脑状态", v -> { closeSheet(); if(connection!=null)connection.reset(true);else loadState(); }));
        } else card.addView(makeSheetRow("panel","离线模拟","",v->demoOptions()));
        card.addView(makeSheetRow("settings", "设置", "外观、名称、工作区与连接", v -> openSettingsSheet()));
        showSheetCard(card);
    }
    private void openPlusSheet() {
        if (isReadOnly()) return;
        LinearLayout card = sheetCard("添加文件与工具");
        if(demoMode) {
            card.addView(makeSheetRow("file","添加示例附件","本周工作记录.md",v->{
                if(!draft().files.contains("本周工作记录.md"))draft().files.add("本周工作记录.md");
                closeSheet();renderAttachments();
            }));
            card.addView(makeSheetRow("shield","模拟任务与审批","",v->demoOptions()));
        } else {
        LinearLayout tiles = stack(false);
        String[][] items = {{"camera", "拍照"}, {"photo", "照片"}, {"file", "文件"}};
        for (String[] item : items) {
            LinearLayout tile = stack(true);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(touch(cCard2, 20));
            tile.addView(new Glyph(this, item[0], cTx, 26), llp(dp(34), dp(30)));
            tile.addView(single(item[1], 14, cTx, false), llpMargin(WRAP, WRAP, 0, 6, 0, 0));
            tile.setOnClickListener(v -> {
                closeSheet();
                if ("camera".equals(item[0])) capturePhoto();
                else pickFile("photo".equals(item[0]));
            });
            LinearLayout.LayoutParams lp = llpMargin(0, dp(92), 4, 0, 4, 6); lp.weight = 1;
            tiles.addView(tile, lp);
        }
        card.addView(tiles, llp(MATCH, WRAP));
        addHint(card, "选中后上传到电脑，每个文件最多 11 MB。移除附件只会从草稿中取消引用。");
        card.addView(makeSheetRow("globe", draft().mode.isEmpty() ? "联网搜索" : "取消联网搜索", "请求 Codex 查找并引用资料，取决于电脑的联网权限", v -> {
            draft().mode = draft().mode.isEmpty() ? "联网搜索" : "";
            closeSheet(); renderAttachments(); focusInput();
        }));
        }
        card.addView(makeSheetRow("spark", "思考强度", modelShort() + " · " + effortLabel(effort), v -> openModelSheet(true)));
        card.addView(makeSheetRow("idea", "灵感与快捷指令", "", v -> openIdeas()));
        card.addView(makeSheetRow("library", "资料库", "", v -> { closeSheet(); openLibraryPage(); }));
        card.addView(makeSheetRow("folder", "项目", baseName(cwd), v -> { closeSheet(); openProjectsPage(); }));
        showSheetCard(card);
    }

    // ==================== 语音与文件上传 ====================
    private void startVoice() {
        if(demoMode){toast("离线模拟不启动系统语音服务");return;}
        if (isReadOnly()) return;
        pickerTarget = draftOwner;
        try {
            Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            it.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            it.putExtra(RecognizerIntent.EXTRA_PROMPT, "说完后可以编辑，不会自动发送");
            startActivityForResult(it, REQ_VOICE);
        } catch (Exception e) { toast("当前设备没有系统语音识别服务，可用键盘上的语音输入"); focusInput(); }
    }
    private void pickFile(boolean photos) {
        if (isReadOnly()) return;
        pickerTarget = draftOwner;
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType(photos ? "image/*" : "*/*");
        it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(it, REQ_FILE); } catch (Exception e) { toast("未找到系统文件选择器"); }
    }
    private void capturePhoto() {
        if (isReadOnly()) return;
        pickerTarget = draftOwner;
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQ_CAMERA_PERMISSION);
            return;
        }
        try {
            capture = CaptureProvider.create(this);
            Intent camera = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            camera.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, capture);
            camera.setClipData(ClipData.newRawUri("photo", capture));
            camera.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(camera, REQ_CAMERA);
        } catch (Exception e) { discardCapture(); toast("无法打开相机，可以从照片中选择"); }
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code==REQ_STORAGE && pendingDownloadPath!=null) {
            String path=pendingDownloadPath, name=pendingDownloadName; pendingDownloadPath=null;pendingDownloadName=null;
            if (results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED)downloadToDevice(path,name);
            else toast("未授权存储，已取消本次下载");
        }
        if (code == REQ_CAMERA_PERMISSION && pickerTarget.equals(draftOwner)) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) capturePhoto();
            else toast("未授权相机，可以从照片中选择");
        }
    }
    private void discardCapture() {
        if (capture != null) deletePhoto(capture);
        capture = null;
    }
    private void deletePhoto(Uri photo) {
        if (!(getPackageName() + ".captures").equals(photo.getAuthority())) return;
        try { revokeUriPermission(photo, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
        catch (Exception ignored) {}
        try { getContentResolver().delete(photo, null, null); } catch (Exception ignored) {}
    }
    private void uploadPickedFile(final Uri uri) {
        final Draft owner = draft();
        final String folder = cwd;
        final boolean photo = uri.equals(capture);
        if (!"content".equals(uri.getScheme()) || isReadOnly() || !online || selecting) {
            if (photo) discardCapture();
            toast("无法添加文件，请检查文件和连接"); return;
        }
        if (photo) {
            capture = null;
            try { revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
            catch (Exception ignored) {}
        }
        if (owner.pending == 0) owner.warning = "";
        owner.pending++;
        renderAttachments();
        uploads.execute(() -> {
            try {
                String name = "file";
                try (android.database.Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
                } catch (Exception ignored) { /* A stream may still be available without a display name. */ }
                if (name.length() > 180) name = name.substring(name.length() - 180);
                byte[] body;
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    body = FileContent.upload(is, JSONObject.quote(name));
                }
                if (destroyed) return;
                if (!folder.equals(cwd)) throw new FileContent.InvalidFile("工作区已变化，未上传文件");
                request("POST", "/api/upload", body, new JsonCb() {
                    @Override public void onOk(JSONObject j) {
                        String path = value(j, "path", value(j, "rel", ""));
                        if (path.isEmpty() || !folder.equals(cwd)) { uploadError(owner, "文件路径已变化，请重新选择"); return; }
                        owner.files.add(path);
                        finishUpload(owner);
                    }
                    @Override public void onErr(String msg) { uploadError(owner, "上传失败，请重新选择"); }
                });
            } catch (Exception e) {
                String reason = e instanceof FileContent.InvalidFile ? e.getMessage() : "无法读取文件，请重新选择";
                ui.post(() -> { if (!destroyed) uploadError(owner, reason); });
            } finally {
                if (photo) deletePhoto(uri);
            }
        });
    }
    private void uploadError(Draft owner, String reason) {
        owner.warning = reason;
        if (owner == draft()) toast(reason);
        finishUpload(owner);
    }
    private void finishUpload(Draft owner) {
        owner.pending = Math.max(0, owner.pending - 1);
        if (owner == draft()) renderAttachments();
    }

    // ==================== 全屏页面：资料库 / 项目 ====================
    private LinearLayout pageFilters;
    private ScrollView pageScroll;
    private void showPage(String title, String loadingText) {
        closeDrawer(); hideKeyboard(); closeSheet();
        pageOpen = true;
        pageVersion++;
        mainCol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        pageBox.removeAllViews();
        pageBox.setVisibility(View.VISIBLE);
        arrive(pageBox);
        pageBox.setFocusableInTouchMode(true);
        pageBox.requestFocus();
        LinearLayout header = stack(false);
        header.setPadding(dp(6), dp(6), dp(6), dp(4));
        header.addView(action("back", "返回", v -> closePage()));
        tvPageTitle = single(title, 18, cTx, true);
        tvPageTitle.setGravity(Gravity.CENTER);
        header.addView(tvPageTitle, grow());
        header.addView(new Space(this), llp(dp(48), 1));
        pageBox.addView(header, llp(MATCH, WRAP));
        pageFilters = stack(true);
        pageFilters.setPadding(dp(14), 0, dp(14), 0);
        pageBox.addView(pageFilters, llp(MATCH, WRAP));
        pageScroll = new ScrollView(this);
        pageScroll.setFillViewport(true);
        LinearLayout body = stack(true);
        body.setPadding(dp(16), dp(10), dp(16), dp(26));
        if (loadingText != null) {
            ProgressBar spinner = new ProgressBar(this);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(cTx));
            LinearLayout load = stack(true);
            load.setGravity(Gravity.CENTER);
            load.setPadding(0, dp(60), 0, dp(40));
            load.addView(spinner, llp(dp(28), dp(28)));
            load.addView(textView(loadingText, 14, cTx3, false), llpMargin(WRAP, WRAP, 0, 14, 0, 0));
            body.addView(load, llp(MATCH, WRAP));
        }
        pageScroll.addView(body, new ScrollView.LayoutParams(MATCH, WRAP));
        pageBox.addView(pageScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        pageBox.setTag(body);
    }
    private LinearLayout currentPageBody() { return pageOpen && pageBox != null && pageBox.getTag() instanceof LinearLayout ? (LinearLayout)pageBox.getTag() : null; }
    private void closePage() {
        hideKeyboard();
        pageOpen = false; pageVersion++;
        if (pageBox != null) { pageBox.setVisibility(View.GONE); pageBox.removeAllViews(); pageBox.setTag(null); }
        mainCol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        root.requestFocus();
    }
    private LinearLayout makeListCard() {
        LinearLayout card = stack(true);
        card.setBackground(touch(dark ? cCard : cCard2, 18));
        card.setPadding(dp(15), dp(14), dp(15), dp(14));
        return card;
    }
    private void addPageSection(LinearLayout parent, String text) {
        TextView tv = textView(text, 13, cTx3, true);
        tv.setPadding(dp(3), dp(12), dp(3), dp(10));
        parent.addView(tv, llp(MATCH, WRAP));
    }
    private void addSmall(LinearLayout parent, String text) {
        if (text == null || text.isEmpty() || "null".equals(text)) return;
        TextView tv = textView(text, 13, cTx3, false);
        tv.setPadding(0, dp(4), 0, 0);
        parent.addView(tv, llp(MATCH, WRAP));
    }
    private void openLibraryPage() { openLibraryPage(0); }
    private void openLibraryPage(int category) { new Catalog(true, category).open(false); }

    /** A callback is bound to one page instance, including retries and filter changes. */
    private final class Catalog implements JsonCb {
        final boolean files;
        final String[] categories;
        int category, tag;
        LinearLayout list;
        EditText query;
        JSONObject data;
        Catalog(boolean files, int category) {
            this.files = files; this.category = category;
            categories = new String[]{"全部","图片","文档","产物"};
        }
        void open(boolean reload) {
            showPage("资料库","正在整理文件…");
            tag = pageVersion; list = currentPageBody();
            LinearLayout head = (LinearLayout) pageBox.getChildAt(0);
            head.removeViewAt(head.getChildCount()-1);
            head.addView(action("refresh", "刷新列表", v -> new Catalog(files, category).open(true)));
            query = searchBox(pageFilters, "搜索文件名或路径", this::render);
            pageFilters.addView(tabs(categories,category,index -> {
                category = index; render();
            }),llpMargin(MATCH,WRAP,2,2,2,6));
            apiGet("/api/library" + (reload ? "?refresh=1" : ""), this);
        }
        @Override public void onOk(JSONObject j) {
            if (pageVersion != tag) return;
            data = j; render();
        }
        @Override public void onErr(String msg) {
            if (pageVersion != tag) return;
            list.removeAllViews();
            addEmptyHint(list, "refresh", "暂时无法加载", msg);
            TextView retry = makePrimary("重试");
            retry.setOnClickListener(v -> new Catalog(files, category).open(true));
            list.addView(retry, llp(MATCH, WRAP));
        }
        void render() {
            if (tag != pageVersion || data == null) return;
            list.removeAllViews();
            pageScroll.scrollTo(0, 0);
            String keyword = query.getText().toString().trim().toLowerCase(Locale.ROOT);
            String key = "items";
            JSONArray items = data.optJSONArray(key);
            List<JSONObject> result = new ArrayList<>();
            for (int i=0; items != null && i<items.length(); ++i) {
                JSONObject item = items.optJSONObject(i); if (item == null) continue;
                if (files) {
                    String name = value(item, "name", "");
                    if (category == 1 && !item.optBoolean("isImage", isImageName(name))) continue;
                    if (category == 2 && !item.optBoolean("isText") && !isTextFile(name) && !name.toLowerCase(Locale.ROOT).matches(".*\\.(pdf|docx?|xlsx?|pptx?|odt|rtf)")) continue;
                    if (category == 3 && !"artifact".equals(item.optString("source"))) continue;
                }
                String match = value(item, "name", "") + " " + value(item,"rel","");
                if (match.toLowerCase(Locale.ROOT).contains(keyword)) result.add(item);
            }

            if (result.isEmpty()) {
                addEmptyHint(list, "library", keyword.isEmpty() ? "暂无" + categories[category] + (files && category == 0 ? "文件" : "") : "未找到相关结果", keyword.isEmpty() ? "" : "换个关键词或分类试试");
                return;
            }
            addPageSection(list, (files && category == 0 ? "最近文件" : categories[category]) + " · " + result.size());
            for (JSONObject item : result) {
                addFileEntry(list,item);
            }
        }
    }
    private boolean isTextFile(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(txt|md|markdown|json|csv|tsv|log|xml|html?|css|js|jsx|ts|tsx|py|java|kt|sql|yaml|yml|toml|ini|sh|ps1|go|rs|c|cpp|h)");
    }
    private void addFileEntry(LinearLayout list, JSONObject file) {
        String name = value(file, "name", "文件");
        String key = value(file, "key", value(file, "id", ""));
        String relative = value(file, "rel", "");
        boolean image = file.optBoolean("isImage", isImageName(name));
        boolean document = file.optBoolean("isText") || isTextFile(name);
        String url = resourcePath("/api/library/file?key=" + enc(key) + "&dl=0&v=" + file.optLong("mtimeMs"));
        LinearLayout row = stack(false);
        row.setMinimumHeight(dp(72));
        row.setPadding(dp(4), dp(8), 0, dp(8));
        row.setBackground(touch(0, 16));
        if (image && !key.isEmpty()) {
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(roundBg(cCard2, 12, 0));
            thumb.setClipToOutline(true);
            row.addView(thumb, llp(dp(46), dp(46)));
            loadImage(url, thumb, 180);
        } else {
            Glyph g = new Glyph(this, "file", cTx2, 23);
            g.setBackground(roundBg(cCard2, 12, 0));
            row.addView(g, llp(dp(46), dp(46)));
        }
        LinearLayout col = stack(true);
        col.setPadding(dp(12), 0, dp(6), 0);
        TextView title = single(name, 15, cTx, true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(title);
        String source = "artifact".equals(file.optString("source")) ? "产物" : "工作区";
        col.addView(single(source + " · " + fmtSize(file.optLong("size")) + " · " + (relative.isEmpty() ? extOf(name) : relative), 12, cTx3, false), llpMargin(MATCH, WRAP, 0, 4, 0, 0));
        row.addView(col, grow());
        if (!key.isEmpty()) {
            Runnable download = () -> downloadToDevice(resourcePath("/api/library/file?key=" + enc(key) + "&dl=1"), name);
            row.addView(action("download", "下载" + name, v -> download.run()));
            row.setOnClickListener(v -> previewFile(url, name, image, document, download));
        }
        list.addView(row, llp(MATCH, WRAP));
    }
    private void previewFile(String url, String name, boolean image, boolean text, Runnable download) {
        if (image && isImageName(name) && !name.toLowerCase(Locale.ROOT).endsWith(".svg") && !name.toLowerCase(Locale.ROOT).endsWith(".ico")) { showImageDialog(url, name); return; }
        LinearLayout card = sheetCard(name);
        TextView button = makePrimary("下载到设备");
        button.setOnClickListener(v -> download.run());
        card.addView(button, llpMargin(MATCH, WRAP, 0, 3, 0, 14));
        TextView body = textView(text ? "正在读取文本…" : "此文件暂不支持预览，可下载后使用其他应用打开。", 14, cTx2, false);
        body.setTextIsSelectable(true);
        body.setLineSpacing(dp(3), 1f);
        card.addView(body, llp(MATCH, WRAP));
        showSheetCard(card);
        if (!text) return;
        final Dialog textPreview = sheetDlg;
        io.execute(() -> {
            String result;
            try (InputStream stream = openPreviewStream(url)) { result = FileContent.preview(stream); }
            catch (Exception e) { result = "预览失败，请检查电脑连接或刷新列表。"; }
            final String shown = result;
            ui.post(() -> {
                if (!destroyed && textPreview == sheetDlg) {
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (lower.endsWith(".md") || lower.endsWith(".markdown")) body.setText(markdown(shown));
                    else { if (!lower.endsWith(".txt")) body.setTypeface(Typeface.MONOSPACE); body.setText(shown); }
                }
            });
        });
    }

    private void openProjectsPage() {
        showPage("项目", null);
        LinearLayout body = currentPageBody();
        if (body == null) return;
        body.removeAllViews();
        addPageSection(body, "当前工作区");
        LinearLayout cur = makeListCard();
        cur.addView(textView(baseName(cwd).isEmpty() ? "未选择项目" : baseName(cwd), 14, cTx, true), llp(MATCH, WRAP));
        addSmall(cur, cwd);
        TextView edit = textView("更改工作区", 14, cPurple, true);
        edit.setMinHeight(dp(48));
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setPadding(0, dp(8), 0, 0);
        edit.setOnClickListener(v -> { closePage(); editPreferences(true); });
        cur.addView(edit);
        body.addView(cur, llpMargin(MATCH, WRAP, 0, 0, 0, 14));
        addPageSection(body, "最近会话的项目");
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        for (int i = 0; i < threadsArr.length(); i++) {
            JSONObject th = threadsArr.optJSONObject(i);
            if (th == null) continue;
            String p = value(th, "cwd", "");
            if (p.isEmpty() || seen.contains(p)) continue;
            seen.add(p);
            final String path = p;
            LinearLayout card = makeListCard();
            card.addView(textView(baseName(p), 13.5f, cTx, true), llp(MATCH, WRAP));
            addSmall(card, p);
            card.setOnClickListener(v -> {
                JSONObject b = new JSONObject();
                try { b.put("cwd", path); } catch (Exception ignored) {}
                apiPost("/api/settings", b, new JsonCb() {
                    @Override public void onOk(JSONObject j) { cwd = j.optString("cwd", path); closePage(); updateHeader(); toast("已切换工作区：" + baseName(cwd)); }
                    @Override public void onErr(String msg) { toast(msg); }
                });
            });
            body.addView(card, llpMargin(MATCH, WRAP, 0, 0, 0, 8));
        }
        if (seen.isEmpty()) addSmall(body, "还没有其他带工作区的会话。");
    }

    // 防止编译器把常量当 0 用
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
}
