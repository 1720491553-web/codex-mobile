package com.xiaoyu.codexmobile;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {

    private static final int REQ_CAMERA = 2001;

    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private Camera camera;
    private ViewfinderView overlay;
    private MultiFormatReader reader;
    private int previewW = 0, previewH = 0;
    private boolean decoding = false;
    private boolean finished = false;
    private boolean surfaceReady = false;
    private long lastDecodeTime = 0;
    private long lastInvalidTime = -3000;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        List<BarcodeFormat> formats = new ArrayList<>();
        formats.add(BarcodeFormat.QR_CODE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, formats);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        reader = new MultiFormatReader();
        reader.setHints(hints);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new ViewfinderView(this);
        root.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView cancel = new TextView(this);
        cancel.setText("‹ 取消");
        cancel.setTextColor(Color.WHITE);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cancel.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.parseColor("#99000000"));
        cbg.setCornerRadius(dp(20));
        cancel.setBackground(cbg);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.TOP | Gravity.START;
        clp.leftMargin = dp(16);
        clp.topMargin = dp(34);
        root.addView(cancel, clp);

        TextView title = new TextView(this);
        title.setText("扫描电脑上的二维码");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.getPaint().setFakeBoldText(true);
        title.setShadowLayer(6, 0, 2, Color.BLACK);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        tlp.topMargin = dp(44);
        root.addView(title, tlp);

        setContentView(root);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (surfaceReady) startCamera();
            } else {
                Toast.makeText(this, "需要相机权限才能扫码", Toast.LENGTH_LONG).show();
                finish();
            }
        }
    }

    private void startCamera() {
        if (camera != null || !hasCameraPermission() || !surfaceReady) return;
        try {
            camera = Camera.open();
            if (camera == null) {
                Toast.makeText(this, "没有可用的后置相机", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            Camera.Parameters params = camera.getParameters();
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0, info);
            camera.setDisplayOrientation(info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT ? 270 : 90);

            Camera.Size best = null;
            List<Camera.Size> sizes = params.getSupportedPreviewSizes();
            double bestScore = Double.MAX_VALUE;
            for (Camera.Size s : sizes) {
                double ratio = Math.max(s.width, s.height) / (double) Math.min(s.width, s.height);
                double score = Math.abs(ratio - 16.0 / 9.0) * 1000 + Math.abs(Math.max(s.width, s.height) - 1280);
                if (score < bestScore) {
                    bestScore = score;
                    best = s;
                }
            }
            if (best != null) {
                previewW = best.width;
                previewH = best.height;
                params.setPreviewSize(previewW, previewH);
            }
            List<String> focusModes = params.getSupportedFocusModes();
            if (focusModes != null) {
                if (focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                } else if (focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
                }
            }
            camera.setParameters(params);
            Camera.Size actualSize = camera.getParameters().getPreviewSize();
            previewW = actualSize.width;
            previewH = actualSize.height;
            camera.setPreviewDisplay(surfaceHolder);
            int bufSize = previewW * previewH * 3 / 2;
            camera.addCallbackBuffer(new byte[bufSize]);
            camera.setPreviewCallbackWithBuffer(this);
            camera.startPreview();
        } catch (Exception e) {
            Toast.makeText(this, "相机启动失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            releaseCamera();
            finish();
        }
    }

    private void releaseCamera() {
        if (camera != null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
            } catch (Exception ignored) {}
            try {
                camera.release();
            } catch (Exception ignored) {}
            camera = null;
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        startCamera();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (camera != null) {
            try {
                camera.startPreview();
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        releaseCamera();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (surfaceReady && hasCameraPermission() && camera == null) {
            startCamera();
        }
    }

    @Override
    protected void onPause() {
        releaseCamera();
        super.onPause();
    }

    @Override
    public void onPreviewFrame(final byte[] data, final Camera cam) {
        if (finished) return;
        long now = SystemClock.elapsedRealtime();
        if (decoding || now - lastDecodeTime < 140) {
            try {
                cam.addCallbackBuffer(data);
            } catch (Exception ignored) {}
            return;
        }
        lastDecodeTime = now;
        decoding = true;
        String found = null;
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(data, previewW, previewH, 0, 0, previewW, previewH, false);
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
            Result r = reader.decodeWithState(bitmap);
            if (r != null) found = r.getText();
        } catch (Exception ignored) {
        } finally {
            decoding = false;
            reader.reset();
            // A non-pairing QR must not consume the camera's only preview buffer.
            try { if (!finished && cam == camera) cam.addCallbackBuffer(data); }
            catch (Exception ignored) {}
        }
        if (found != null) {
            final String text = found.trim();
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    handleResult(text);
                }
            });
        }
    }

    private void handleResult(String text) {
        if (finished) return;
        String url = text;
        if (text.startsWith("{")) {
            try {
                url = new JSONObject(text).optString("url", text);
            } catch (Exception ignored) {}
        }
        PairingLink link = PairingLink.parse(url);
        if (link != null) {
            finished = true;
            releaseCamera();
            Intent out = new Intent();
            out.putExtra(PairingActivity.URL_EXTRA, link.savedUrl());
            setResult(RESULT_OK, out);
            finish();
        } else if (SystemClock.elapsedRealtime() - lastInvalidTime >= 3000) {
            lastInvalidTime = SystemClock.elapsedRealtime();
            Toast.makeText(this, "未识别到配对链接，可返回后粘贴链接", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    // ---------------- 扫码取景框 ----------------
    private class ViewfinderView extends View {
        private final Paint dimPaint = new Paint();
        private final Paint clearPaint = new Paint();
        private final Paint cornerPaint = new Paint();
        private final Paint textPaint = new Paint();
        private final RectF frame = new RectF();

        ViewfinderView(Context ctx) {
            super(ctx);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            dimPaint.setColor(Color.parseColor("#B3000000"));
            clearPaint.setColor(Color.TRANSPARENT);
            clearPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            cornerPaint.setColor(Color.parseColor("#5eead4"));
            cornerPaint.setStyle(Paint.Style.STROKE);
            cornerPaint.setStrokeWidth(dp(4));
            cornerPaint.setStrokeCap(Paint.Cap.ROUND);
            cornerPaint.setAntiAlias(true);
            textPaint.setColor(Color.parseColor("#D9FFFFFF"));
            textPaint.setTextSize(dp(14));
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setAntiAlias(true);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            int side = Math.min(w * 70 / 100, dp(300));
            float left = (w - side) / 2f;
            float top = h * 0.5f - side / 2f - dp(20);
            frame.set(left, top, left + side, top + side);

            canvas.drawColor(Color.parseColor("#B3000000"));
            float r = dp(18);
            canvas.drawRoundRect(frame, r, r, clearPaint);

            // 四角
            float len = dp(26);
            float off = dp(4);
            Path p = new Path();
            p.moveTo(frame.left + off, frame.top + off + len); p.lineTo(frame.left + off, frame.top + off); p.lineTo(frame.left + off + len, frame.top + off);
            p.moveTo(frame.right - off - len, frame.top + off); p.lineTo(frame.right - off, frame.top + off); p.lineTo(frame.right - off, frame.top + off + len);
            p.moveTo(frame.right - off, frame.bottom - off - len); p.lineTo(frame.right - off, frame.bottom - off); p.lineTo(frame.right - off - len, frame.bottom - off);
            p.moveTo(frame.left + off + len, frame.bottom - off); p.lineTo(frame.left + off, frame.bottom - off); p.lineTo(frame.left + off, frame.bottom - off - len);
            canvas.drawPath(p, cornerPaint);

            canvas.drawText("对准电脑上的二维码，自动识别", w / 2f, frame.bottom + dp(40), textPaint);
            canvas.drawText("电脑上打开配对页：桌面「Codex 远程」或 http://127.0.0.1:8787/pair", w / 2f, frame.bottom + dp(62), textPaint);
        }
    }
}
