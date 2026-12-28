package com.afeng.jizhang;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.File;

/** 图片二维码识别 + 扫码结果应用选择器（微信/浏览器等）。 */
public class QrUtil {

    public static String decode(File f) {
        if (f == null || !f.exists()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int s = 1;
        while (o.outWidth / (s * 2) >= 1000 || o.outHeight / (s * 2) >= 1000) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        if (bm == null) return null;
        int w = bm.getWidth();
        int h = bm.getHeight();
        int[] px = new int[w * h];
        bm.getPixels(px, 0, w, 0, 0, w, h);
        bm.recycle();
        return QrCore.decode(px, w, h);
    }

    public static void openChooser(Activity a, String text) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        Intent chooser = Intent.createChooser(send, "扫码结果：选微信或其他应用");
        Uri u = Uri.parse(text);
        if (u != null && u.getScheme() != null) {
            Intent view = new Intent(Intent.ACTION_VIEW, u);
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{view});
        }
        a.startActivity(chooser);
    }
}
