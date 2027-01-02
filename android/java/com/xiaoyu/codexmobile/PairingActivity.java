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
import android.widget.CheckBox;
import android.widget.ImageView;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.SystemClock;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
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
    static final String URL_EXTRA = "url", PASTE_EXTRA = "paste", PROFILE_EXTRA = "profile", RELAY_EXTRA = "relay", NETWORK_EXTRA = "network";
    private CheckBox relayConsent;
    private ScrollView scroll;
    private LinearLayout layout, reply;
    private TextView replyNote;
    private volatile WebRtcTransport pendingPeer;
    private volatile boolean cancelled;
    private String replyText = "";
    private Bitmap replyBitmap;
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
        String theme = getSharedPreferences("codex_mobile", MODE_PRIVATE).getString("theme", "system");
        dark = "system".equals(theme) ? (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES : !"light".equals(theme);
        bg = dark ? 0xFF212121 : 0xFFFFFFFF;
        text = dark ? 0xFFF3F3F3 : 0xFF151515;
        muted = dark ? 0xFFB6B6B6 : 0xFF595959;
        surface = dark ? 0xFF303030 : 0xFFF4F4F4;
        stroke = dark ? 0xFF505050 : 0xFFD5D5D5;
        error = dark ? 0xFFFF9B93 : 0xFFB42318;
        SystemBars.apply(getWindow(), dark, bg, bg);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.max(dp(22), (getResources().getDisplayMetrics().widthPixels - dp(490)) / 2);
        layout.setPadding(inset, dp(8), inset, dp(30));
        scroll.addView(layout, new ScrollView.LayoutParams(MATCH, WRAP));
        Glyph back = new Glyph(this,"back",text,22);
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        back.setContentDescription("返回");
        back.setTooltipText("返回");
        back.setOnClickListener(v -> finish());
        layout.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        layout.addView(label("连接电脑", 24, text, true), row(22));
        layout.addView(label("在电脑的 Codex 远程中启动服务，点「复制连接码」。也可从图片识别二维码。", 15, muted, false), row(10));
        LinearLayout entry = new LinearLayout(this);
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setBackground(round(surface, 18, stroke));
        entry.setPadding(dp(14), dp(3), dp(4), dp(3));
        field = new EditText(this);
        field.setBackground(null);
        field.setHint("连接码或配对链接");
        field.setContentDescription("连接码或配对链接");
        field.setSaveEnabled(false);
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
        relayConsent = new CheckBox(this);
        relayConsent.setTextColor(text); relayConsent.setTextSize(14); relayConsent.setVisibility(View.GONE);
        relayConsent.setSaveEnabled(false);
        relayConsent.setOnCheckedChangeListener((v, checked) -> updateTarget());
        layout.addView(relayConsent, row(8));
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
        reply = new LinearLayout(this); reply.setOrientation(LinearLayout.VERTICAL); reply.setGravity(Gravity.CENTER_HORIZONTAL);
        reply.setVisibility(View.GONE); layout.addView(reply, row(12));
        layout.addView(label("只使用自己电脑生成的连接码。请勿转发配对信息或将它交给在线识码服务。", 13, muted, false), row(20));
        TextView help = label("电脑上如何获取连接码？", 14, text, true);
        help.setGravity(Gravity.CENTER); help.setMinHeight(dp(48));
        help.setOnClickListener(v -> showComputerHelp(this, dark));
        layout.addView(help, row(8));
        setContentView(scroll);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { relayConsent.setChecked(false); updateTarget(); }
        });
        updateTarget();
        String scanned = getIntent().getStringExtra(URL_EXTRA);
        if (scanned != null) {
            fill(scanned);
            // Let the owner review the address and any third-party options even after scanning.
        } else pasteOnFocus = saved == null && getIntent().getBooleanExtra(PASTE_EXTRA, false);
    }

    static void showComputerHelp(Activity owner, boolean dark) {
        String text = "1. 打开电脑上的 Codex 远程或 Codex 工作台，进入「远程连接」。\n\n"
                + "2. 点击「启动远程」，选择手机可访问的网卡。请仅在可信网络使用局域网直连。\n\n"
                + "3. 扫描二维码或粘贴连接码。跨网时可使用 WebRTC 回传码或已配置的加密中继。\n\n"
                + "连接码一次有效，最长 10 分钟。请勿发送给其他人。";
        int theme = dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert;
        new android.app.AlertDialog.Builder(owner, theme).setTitle("在电脑上获取连接码")
                .setMessage(text).setPositiveButton("知道了", null).show();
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
    private PairingCode invitation() {
        String raw = field.getText().toString().trim();
        if (!raw.startsWith("CR2.")) return null;
        try { return PairingCode.parse(raw); } catch (Exception e) { return null; }
    }
    private void updateTarget() {
        PairingLink link = candidate(); PairingCode ticket = invitation();
        boolean legacyRemote = link != null && link.origin.startsWith("https://");
        boolean allow = ticket != null && !ticket.relay.isEmpty() && ticket.sdp.isEmpty();
        relayConsent.setVisibility(allow ? View.VISIBLE : View.GONE);
        if (allow) relayConsent.setText("通过 " + ticket.relay + (ticket.legacyRelay ? " 配对。旧中继未端到端加密，服务器可读取会话、命令和文件。仅信任时允许。" : " 配对并允许端到端加密中继。服务器可见地址、时间和流量大小。"));
        boolean needs = legacyRemote || ticket != null && ticket.lan.isEmpty() && ticket.sdp.isEmpty();
        connect.setEnabled(!busy && (link != null || ticket != null) && !legacyRemote && (!needs || relayConsent.isChecked()));
        connect.setAlpha(connect.isEnabled() ? 1f : 0.48f);
        if (busy) return;
        connect.setText(ticket != null && !ticket.sdp.isEmpty() ? "生成手机回传码" : "连接电脑");
        if (ticket != null) {
            if (!ticket.sdp.isEmpty()) note("跨网直连 · 需把手机回传码交给电脑。" + (ticket.stun.isEmpty() ? "未使用 STUN。" : "将向 STUN 服务查询地址映射，服务可见网络地址。") + (ticket.relay.isEmpty()?"":" 中继默认关闭。"), false);
            else note(relayConsent.isChecked() ? (ticket.legacyRelay ? "旧中继 · 未端到端加密" : "端到端加密配对 · v1") : ticket.lan.isEmpty()?"此连接码只提供中继地址，请先核对。":"局域网 · " + ticket.lan, false);
        } else if (legacyRemote) note("这是旧版跨网链接。请打开 Codex 远程，重新生成一次性连接码。", true);
        else if (link != null) note("旧版配对 · " + link.origin + "。请核对地址，仅在可信网络使用。", false);
        else if (field.length() == 0) note("也可以长按输入框粘贴，或使用 Ctrl+V。", false);
        else if (field.getText().toString().trim().startsWith("CR2.")) {
            try { PairingCode.parse(field.getText().toString().trim()); } catch (java.io.IOException e) { note(e.getMessage(), true); }
        } else note("配对信息不完整，请从电脑配对页复制连接码。", true);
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
                if (content != null && PairingCode.normalize(content.toString()) != null) {
                    fill(content.toString()); return;
                }
            }
        } catch (RuntimeException ignored) { /* Some devices limit clipboard access. */ }
        note("没有读到有效连接码。请重新复制，再长按输入框粘贴或按 Ctrl+V。", true);
        field.requestFocus();
    }
    private void working(boolean value) {
        busy = value;
        relayConsent.setEnabled(!value); field.setEnabled(!value); paste.setEnabled(!value); photo.setEnabled(!value);
        connect.setText(value ? "请稍候…" : "连接电脑");
        updateTarget();
    }

    private void verify() {
        final PairingLink link = candidate(); final PairingCode code = invitation();
        if (busy || !connect.isEnabled() || link == null && code == null) return;
        if (code != null) { verifyCode(code); return; }
        if (link==null || !link.origin.startsWith("http://") || !PairingCode.localIp(java.net.URI.create(link.origin).getHost())) {
            note("旧版链接仅支持可信局域网地址，请重新配对。",true); return;
        }
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0);
        working(true);
        note("正在验证 " + link.origin, false);
        io.execute(() -> {
            NetworkMonitor.Snapshot snapshot;
            try(NetworkMonitor monitor=new NetworkMonitor(this,link.origin,()->{})){snapshot=monitor.read();}
            String problem = verifyLink(link,snapshot);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (problem != null) { working(false); note(problem, true); return; }
                setResult(RESULT_OK, new Intent().putExtra(URL_EXTRA, link.savedUrl()).putExtra(NETWORK_EXTRA,snapshot.networkId));
                finish();
            });
        });
    }

    private void verifyCode(PairingCode code) {
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0);
        final boolean relay = code.sdp.isEmpty() && !code.relay.isEmpty() && relayConsent.isChecked();
        working(true); note(code.sdp.isEmpty() ? "正在验证电脑身份…" : "正在准备 WebRTC 直连…", false);
        io.execute(() -> {
            WebRtcTransport rtc = null;
            try {
                DeviceProfile profile;
                if (code.sdp.isEmpty()) {
                    Network net = ((ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).getActiveNetwork();
                    if (cancelled) return;
                    if (net==null)throw new java.io.IOException("网络不可用");
                    profile = HttpTransport.pair(code, net, relay);
                } else {
                    rtc = new WebRtcTransport(); pendingPeer = rtc;
                    if (cancelled) { rtc.close(); return; }
                    String answer = rtc.prepare(this, code, null, SystemClock.elapsedRealtime() + 10000);
                    Bitmap bitmap = makeQr(answer);
                    runOnUiThread(() -> displayAnswer(answer, bitmap));
                    profile = rtc.awaitPair(Math.min(600000, code.expires - System.currentTimeMillis()));
                }
                final String encoded = profile.encode(); final WebRtcTransport ready = rtc;
                runOnUiThread(() -> {
                    if (cancelled || isDestroyed() || isFinishing()) { if (ready != null) ready.close(); return; }
                    if (ready != null) { pendingPeer=null; ConnectionManager.handoff(profile,ready); }
                    setResult(RESULT_OK,new Intent().putExtra(PROFILE_EXTRA,encoded).putExtra(RELAY_EXTRA,relay)); finish();
                });
            } catch (Exception | LinkageError e) {
                if (rtc != null) rtc.close(); pendingPeer=null;
                String hint = e instanceof LinkageError ? "手机缺少匹配的 WebRTC 组件，请安装通用 APK。" :
                    relay && !code.legacyRelay ? "端到端配对失败。请核对中继、电脑和手机版本，校时后生成新码。不会降级。" :
                    code.sdp.isEmpty() ? "电脑没有确认配对。请检查网络、服务和连接码有效期，再重新生成。" : ConnectionManager.HELP + " 请在电脑重新生成直连码。";
                runOnUiThread(() -> { if (!cancelled && !isFinishing() && !isDestroyed()) { hideAnswer(); working(false); note(hint,true); } });
            }
        });
    }
    private Bitmap makeQr(String value) {
        try {
            int width=Math.min(1200,Math.max(560,getResources().getDisplayMetrics().widthPixels));
            BitMatrix m=new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE,width,width);
            int[] pixels=new int[width*width];
            for(int y=0;y<width;y++)for(int x=0;x<width;x++)pixels[y*width+x]=m.get(x,y)?0xff000000:0xffffffff;
            return Bitmap.createBitmap(pixels,width,width,Bitmap.Config.RGB_565);
        } catch(Exception | OutOfMemoryError e){return null;}
    }
    private void displayAnswer(String code, Bitmap image) {
        if (isFinishing() || isDestroyed() || cancelled) { if (image!=null) image.recycle(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        replyText=code;replyBitmap=image;
        connect.setVisibility(View.GONE);photo.setVisibility(View.GONE);
        note("在电脑的「跨网直连」页扫码，或粘贴手机回传码并点击「确认回传」。",false);
        reply.setVisibility(View.VISIBLE);
        if (image!=null) {
            ImageView view=new ImageView(this); view.setImageBitmap(image); view.setContentDescription("仅供自己的电脑扫描的回传码");
            int size=Math.min(dp(390), getResources().getDisplayMetrics().widthPixels - dp(44));
            reply.addView(view,new LinearLayout.LayoutParams(size,size));
        }
        TextView copy=label("复制手机回传码",16,bg,true);copy.setGravity(Gravity.CENTER);copy.setMinHeight(dp(52));copy.setBackground(round(text,26,0));
        copy.setOnClickListener(v -> {
            try {
                ClipData data=ClipData.newPlainText("Codex Remote", replyText);
                android.os.PersistableBundle flags=new android.os.PersistableBundle(); flags.putBoolean("android.content.extra.IS_SENSITIVE",true);
                data.getDescription().setExtras(flags);
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(data);
                replyNote.setText("已复制。回到电脑粘贴后，等待连接完成。");
            } catch(RuntimeException e) {replyNote.setText("无法复制，请使用电脑扫码。");}
        });
        reply.addView(copy,row(12));
        replyNote=label(image==null?"回传码较长，请使用复制功能。":"等待电脑确认，返回可取消。",13,muted,false);
        reply.addView(replyNote,row(8));
        reply.post(()->scroll.smoothScrollTo(0,Math.max(0,reply.getTop()-dp(70))));
    }
    private void hideAnswer() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        replyText="";reply.removeAllViews();reply.setVisibility(View.GONE);
        if(replyBitmap!=null){replyBitmap.recycle();replyBitmap=null;}
        connect.setVisibility(View.VISIBLE);photo.setVisibility(View.VISIBLE);
    }
    private String verifyLink(PairingLink link,NetworkMonitor.Snapshot snapshot) {
        if(snapshot.network==null || !snapshot.lanPossible || !snapshot.localSubnet)
            return "旧版配对链接仅限同一可信网段，请连接电脑所在 Wi-Fi 或使用新版连接码。";
        HttpURLConnection conn = null;
        try {
            conn=(HttpURLConnection)snapshot.network.openConnection(new java.net.URL(link.origin+"/api/state"),java.net.Proxy.NO_PROXY);
            conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);conn.setConnectTimeout(3500);conn.setReadTimeout(10000);
            conn.setRequestProperty("X-Token",link.token);conn.setRequestProperty("Accept","application/json");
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
            return "连接不到电脑。请确认桥接在线，切换到同一局域网或使用新版连接码。";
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
            String decoded = readScreenshot(uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                working(false);
                if (decoded == null) note("没找到有效的配对码，请选择包含完整二维码和白边的清晰截图。", true);
                else fill(decoded);
            });
        });
    }

    private String readScreenshot(Uri uri) {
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
            return PairingCode.normalize(raw);
        } catch (Exception | OutOfMemoryError e) { return null; }
        finally { if (bitmap != null) bitmap.recycle(); }
    }

    @Override protected void onDestroy() {
        cancelled=true;
        WebRtcTransport rtc=pendingPeer; if(rtc!=null)rtc.close();
        if(reply!=null)hideAnswer();
        io.shutdownNow();
        HttpURLConnection conn = pending;
        if (conn != null) conn.disconnect();
        super.onDestroy();
    }
}
