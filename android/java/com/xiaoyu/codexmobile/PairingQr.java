package com.xiaoyu.codexmobile;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** Decode a locally selected screenshot, including a QR surrounded by other UI. */
final class PairingQr {
    private PairingQr() {}

    static String decode(int width, int height, int[] pixels) {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(hints);
        String text = tryRead(reader, new RGBLuminanceSource(width, height, pixels));
        if (text != null) return text;
        // A screen capture is often much larger than a camera preview. Sampling at
        // different scales also changes the scan lines used to find the QR corners.
        for (int step = 2; step <= 5 && Math.min(width, height) / step >= 84; step++) {
            int w = width / step, h = height / step;
            int[] smaller = new int[w * h];
            for (int y = 0; y < h; y++) {
                int start = (y * step + step / 2) * width + step / 2;
                for (int x = 0; x < w; x++) smaller[y * w + x] = pixels[start + x * step];
            }
            text = tryRead(reader, new RGBLuminanceSource(w, h, smaller));
            if (text != null) return text;
        }
        return null;
    }

    private static String tryRead(MultiFormatReader reader, LuminanceSource source) {
        for (int i = 0; i < 4; i++) {
            LuminanceSource src = i < 2 ? source : source.invert();
            BinaryBitmap bitmap = new BinaryBitmap((i & 1) == 0
                    ? new HybridBinarizer(src) : new GlobalHistogramBinarizer(src));
            try { return reader.decodeWithState(bitmap).getText(); }
            catch (ReaderException ignored) { /* Try a different threshold. */ }
            finally { reader.reset(); }
        }
        return null;
    }
}
