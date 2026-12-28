package com.afeng.jizhang;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * 二维码识别核心（纯 Java + ZXing）。JDK17 本地测试 9/9：
 * 四方向旋转、weixin scheme、中文、空白/噪点/空像素负向。
 */
public class QrCore {

    public static String decode(int[] pixels, int w, int h) {
        if (pixels == null || w <= 0 || h <= 0) return null;
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        QRCodeReader reader = new QRCodeReader();
        int[] px = pixels;
        int cw = w;
        int ch = h;
        for (int rot = 0; rot < 4; rot++) {
            try {
                BinaryBitmap bb = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(cw, ch, px)));
                Result r = reader.decode(bb, hints);
                if (r != null && r.getText() != null && !r.getText().isEmpty()) return r.getText();
            } catch (Exception ignored) {
            }
            px = rotate90(px, cw, ch);
            int t = cw;
            cw = ch;
            ch = t;
        }
        return null;
    }

    public static int[] rotate90(int[] src, int w, int h) {
        int[] dst = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                dst[x * h + (h - 1 - y)] = src[y * w + x];
            }
        }
        return dst;
    }
}
