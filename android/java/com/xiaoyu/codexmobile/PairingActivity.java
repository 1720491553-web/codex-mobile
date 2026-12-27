package com.xiaoyu.codexmobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native, non-exported pairing screen. The existing connection remains live until validation succeeds. */
public final class PairingActivity extends Activity {
    static final String URL_EXTRA = "url", PASTE_EXTRA = "paste";
    private static final int IMAGE = 10, MATCH = -1, WRAP = -2;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile HttpURLConnection pending;
    private boolean busy, pasteOnFocus, dark;
    private int bg, text, muted, surface, stroke, error;
    private EditText field;
    private TextView status, connect, paste, photo;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        String theme = getSharedPreferences("codex_mobile", MODE_PRIVATE).getString("theme", "dark");
        dark = "system".equals(theme) ? (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES : !"light".equals(theme);
        bg = dark ? 0xFF212121 : 0xFFFFFFFF;
        text = dark ? 0xFFF3F3F3 : 0xFF151515;
        muted = dark ? 0xFFB6B6B6 : 0xFF595959;
        surface = dark ? 0xFF303030 : 0xFFF4F4F4;
        stroke = dark ? 0xFF505050 : 0xFFD5D5D5;
        error = dark ? 0xFFFF9B93 : 0xFFB42318;
        SystemBars.apply(getWindow(), dark, bg, bg);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.max(dp(22), (getResources().getDisplayMetrics().widthPixels - dp(490)) / 2);
        layout.setPadding(inset, dp(8), inset, dp(30));
        scroll.addView(layout, new ScrollView.LayoutParams(MATCH, WRAP));
        TextView back = label("‹  返回", 16, text, false);
        back.setMinWidth(dp(72));
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setOnClickListener(v -> finish());
        layout.addView(back, new LinearLayout.LayoutParams(WRAP, dp(48)));
        layout.addView(label("用链接连接电脑", 24, text, true), row(22));
        layout.addView(label("在电脑配对页点「复制链接」，再将完整链接粘贴到这里。", 15, muted, false), row(10));
        LinearLayout entry = new LinearLayout(this);
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setBackground(round(surface, 18, stroke));
        entry.setPadding(dp(14), dp(3), dp(4), dp(3));
        field = new EditText(this);
        field.setBackground(null);
        field.setHint("配对链接");
        field.setContentDescription("配对链接");
        field.setSingleLine(true);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        field.setTextColor(text);
        field.setHintTextColor(muted);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(4097)});
        field.setOnEditorActionListener((v, action, e) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            verify(); return true;
        });
        entry.addView(field, new LinearLayout.LayoutParams(0, dp(48), 1));
        paste = label("粘贴", 14, text, true);
        paste.setGravity(Gravity.CENTER);
        paste.setOnClickListener(v -> pasteLink());
        entry.addView(paste, new LinearLayout.LayoutParams(dp(62), dp(48)));
        layout.addView(entry, row(24));
        status = label("", 13, muted, false);
        status.setMinHeight(dp(42));
        layout.addView(status, row(8));
        connect = label("连接电脑", 16, bg, true);
        connect.setGravity(Gravity.CENTER);
        connect.setMinHeight(dp(52));
        connect.setBackground(round(text, 26, 0));
        connect.setOnClickListener(v -> verify());
        layout.addView(connect, row(8));
        photo = label("从图片识别二维码", 15, text, false);
        photo.setMinHeight(dp(50));
        photo.setGravity(Gravity.CENTER);
        photo.setBackground(round(bg, 25, stroke));
        photo.setOnClickListener(v -> pickScreenshot());
        layout.addView(photo, row(12));
        layout.addView(label("链接和二维码可以控制电脑。只使用自己电脑生成的配对信息，不要转发。", 13, muted, false), row(20));
        setContentView(scroll);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { updateTarget(); }
        });
        updateTarget();
        String scanned = getIntent().getStringExtra(URL_EXTRA);
        if (scanned != null) {
            fill(scanned);
            if (candidate() != null) verify();
        } else pasteOnFocus = saved == null && getIntent().getBooleanExtra(PASTE_EXTRA, false);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) SystemBars.apply(getWindow(), dark, bg, bg);
        if (focused && pasteOnFocus) {
            pasteOnFocus = false;
            pasteLink(); // Only after an explicit tap on the paste action.
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout.LayoutParams row(int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(margin); return p;
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        v.setLineSpacing(dp(3), 1);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private GradientDrawable round(int fill, int radius, int outline) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill); d.setCornerRadius(dp(radius));
        if (outline != 0) d.setStroke(dp(1), outline);
        return d;
    }
    private void note(String value, boolean warn) {
        status.setTextColor(warn ? error : muted);
        status.setText(value);
    }
    private PairingLink candidate() { return PairingLink.parse(field.getText().toString()); }
    private void updateTarget() {
        PairingLink link = candidate();
        connect.setEnabled(!busy && link != null);
        connect.setAlpha(connect.isEnabled() ? 1f : 0.48f);
        if (link != null) note("将连接到 " + link.origin, false);
        else if (field.length() == 0) note("也可以长按输入框粘贴，或使用 Ctrl+V。", false);
        else note("链接不完整。请用电脑配对页里的复制按钮，不要复制浏览器地址栏。", true);
    }
    private void fill(String raw) {
        field.setText(raw.trim());
        field.setSelection(field.length());
    }
    private void pasteLink() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence content = clip.getItemAt(0).getText();
                if (content != null && PairingLink.parse(content.toString()) != null) {
                    fill(content.toString()); return;
                }
            }
        } catch (RuntimeException ignored) { /* Some devices limit clipboard access. */ }
        note("没有读到配对链接。请重新复制，再长按输入框粘贴或按 Ctrl+V。", true);
        field.requestFocus();
    }
    private void working(boolean value) {
        busy = value;
        field.setEnabled(!value); paste.setEnabled(!value); photo.setEnabled(!value);
        connect.setText(value ? "请稍候…" : "连接电脑");
        updateTarget();
    }

    private void verify() {
        final PairingLink link = candidate();
        if (busy || link == null) return;
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0);
        working(true);
        note("正在验证 " + link.origin, false);
        io.execute(() -> {
            String problem = verifyLink(link);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (problem != null) { working(false); note(problem, true); return; }
                setResult(RESULT_OK, new Intent().putExtra(URL_EXTRA, link.savedUrl()));
                finish();
            });
        });
    }

    private String verifyLink(PairingLink link) {
        HttpURLConnection conn = null;
        try {
            conn = link.open("/api/state");
            pending = conn;
            if (Thread.currentThread().isInterrupted()) return "连接已取消";
            int response = conn.getResponseCode();
            if (response == 401 || response == 403) return "配对链接已失效，请从电脑配对页重新复制。";
            if (response >= 300 && response < 400) return "连接被重定向，请重新复制当前配对链接。";
            if (response != 200) return "电脑未响应配对请求（HTTP " + response + "），请检查桥接服务和远程地址。";
            String type = conn.getContentType();
            if (type == null || !type.toLowerCase(java.util.Locale.ROOT).startsWith("application/json"))
                return "这个地址没有返回配对信息，请重新复制链接。";
            try (JsonReader json = new JsonReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                boolean ok = false, state = false;
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("ok")) ok = json.nextBoolean();
                    else if (name.equals("state") && json.peek() == JsonToken.BEGIN_OBJECT) {
                        json.beginObject();
                        while (json.hasNext()) {
                            String key = json.nextName();
                            if (key.equals("threads") && json.peek() == JsonToken.BEGIN_ARRAY) state = true;
                            json.skipValue();
                        }
                        json.endObject();
                    } else json.skipValue();
                    // Avoid reading potentially large message histories a second time.
                    if (ok && state) return null;
                }
                return "未识别到 Codex 远程桥接服务，请检查链接。";
            }
        } catch (javax.net.ssl.SSLException e) {
            return "远程地址的安全连接失败，请核对电脑配对页上的最新地址。";
        } catch (Exception e) {
            return "连接不到电脑。请确认桥接在线，换一个局域网地址或复制远程链接重试。";
        } finally {
            pending = null;
            if (conn != null) conn.disconnect();
        }
    }

    private void pickScreenshot() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), IMAGE);
        } catch (RuntimeException e) { note("无法打开图片选择器，请改用配对链接。", true); }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != IMAGE || result != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        working(true); note("正在本机识别图片…", false);
        io.execute(() -> {
            PairingLink decoded = readScreenshot(uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                working(false);
                if (decoded == null) note("没找到有效的配对码，请选择包含完整二维码和白边的清晰截图。", true);
                else fill(decoded.savedUrl());
            });
        });
    }

    private PairingLink readScreenshot(Uri uri) {
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, opt);
            }
            if (opt.outWidth < 1 || opt.outHeight < 1) return null;
            opt.inSampleSize = 1;
            while (Math.max(opt.outWidth, opt.outHeight) / opt.inSampleSize > 2048) opt.inSampleSize *= 2;
            opt.inJustDecodeBounds = false;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                bitmap = BitmapFactory.decodeStream(in, null, opt);
            }
            if (bitmap == null) return null;
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            int[] pixels = new int[w * h];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            bitmap.recycle(); bitmap = null;
            String raw = PairingQr.decode(w, h, pixels);
            if (raw != null && raw.trim().startsWith("{")) raw = new JSONObject(raw).optString("url", "");
            return PairingLink.parse(raw);
        } catch (Exception | OutOfMemoryError e) { return null; }
        finally { if (bitmap != null) bitmap.recycle(); }
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        HttpURLConnection conn = pending;
        if (conn != null) conn.disconnect();
        super.onDestroy();
    }
}
