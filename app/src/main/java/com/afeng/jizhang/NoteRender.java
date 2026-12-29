package com.afeng.jizhang;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 笔记内容解析工具（只给笔记模块用）：
 * - 把 v1/v2 内容解析成带样式的富文本（用于导出长图）
 * - 提取笔记里引用的图片/录音/文件文件名（删除笔记时一起清理）
 * 只读 notes.db 的内容字符串和私有目录 noteimgs/notefiles，不碰账本任何数据。
 */
public class NoteRender {

    private static final int GRAY = 0xFF9AA5A0;

    /** 把内容解析成可直接给 TextView 显示的富文本。 */
    public static CharSequence buildRichText(Context ctx, String content, int imgMaxW, int imgMaxH) {
        String t = content == null ? "" : content.trim();
        if (t.startsWith("{")) {
            try {
                JSONObject o = new JSONObject(t);
                String text = o.optString("text", "");
                SpannableString ss = new SpannableString(text);
                JSONArray spans = o.optJSONArray("spans");
                if (spans != null) {
                    for (int i = 0; i < spans.length(); i++) {
                        JSONObject s = spans.getJSONObject(i);
                        int a = clamp(s.optInt("s", 0), 0, text.length());
                        int b = clamp(s.optInt("e", 0), 0, text.length());
                        if (b <= a) continue;
                        applySpan(ss, s.optString("t"), a, b, s.optInt("c", 0));
                    }
                }
                JSONArray imgs = o.optJSONArray("imgs");
                if (imgs != null) {
                    for (int i = 0; i < imgs.length(); i++) {
                        JSONObject im = imgs.getJSONObject(i);
                        int p = im.optInt("p", -1);
                        if (p < 0 || p >= text.length()) continue;
                        ImageSpan span = makeImgSpan(ctx, im.optString("n"), imgMaxW, imgMaxH);
                        if (span != null) ss.setSpan(span, p, p + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                return ss;
            } catch (Exception e) {
                return t;
            }
        }
        if (t.startsWith("[")) {
            try {
                JSONArray arr = new JSONArray(t);
                StringBuilder sb = new StringBuilder();
                List<String> imgs = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if ("img".equals(o.optString("t"))) {
                        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                        sb.append('\uFFFC').append('\n');
                        imgs.add(o.optString("v"));
                    } else {
                        sb.append(o.optString("v", ""));
                        if (sb.length() == 0 || sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                    }
                }
                String text = sb.toString();
                SpannableString ss = new SpannableString(text);
                int idx = 0;
                for (int i = 0; i < text.length() && idx < imgs.size(); i++) {
                    if (text.charAt(i) == '\uFFFC') {
                        ImageSpan span = makeImgSpan(ctx, imgs.get(idx++), imgMaxW, imgMaxH);
                        if (span != null) ss.setSpan(span, i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                return ss;
            } catch (Exception e) {
                return t;
            }
        }
        return t;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(v, hi));
    }

    private static void applySpan(SpannableString ss, String t, int s, int e, int color) {
        if ("b".equals(t)) ss.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("i".equals(t)) ss.setSpan(new StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("u".equals(t)) ss.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("s".equals(t)) ss.setSpan(new StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("fg".equals(t)) ss.setSpan(new ForegroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("bg".equals(t)) ss.setSpan(new BackgroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("hr".equals(t)) ss.setSpan(new NoteRichEdit.DividerSpan(1.2f), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static ImageSpan makeImgSpan(Context ctx, String name, int maxW, int maxH) {
        if (name == null || name.isEmpty()) return null;
        File f = new File(new File(ctx.getFilesDir(), "noteimgs"), name);
        if (!f.exists()) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int s = 1;
            while (o.outWidth / (s * 2) >= 1600 || o.outHeight / (s * 2) >= 1600) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (bm == null) return null;
            int w = bm.getWidth(), h = bm.getHeight();
            if (maxW > 0 && w > maxW) {
                h = (int) ((long) h * maxW / w);
                w = maxW;
            }
            if (maxH > 0 && h > maxH) {
                w = (int) ((long) w * maxH / h);
                h = maxH;
            }
            BitmapDrawable d = new BitmapDrawable(ctx.getResources(), bm);
            d.setBounds(0, 0, Math.max(1, w), Math.max(1, h));
            return new ImageSpan(d, name, ImageSpan.ALIGN_BASELINE);
        } catch (Exception e) {
            return null;
        }
    }

    /** 提取笔记里引用的录音/文件（存放在私有目录 notefiles 下的文件名）。 */
    public static List<String> mediaNames(String content) {
        List<String> out = new ArrayList<>();
        if (content == null) return out;
        String t = content.trim();
        if (!t.startsWith("{")) return out;
        try {
            JSONArray spans = new JSONObject(t).optJSONArray("spans");
            if (spans != null) {
                for (int i = 0; i < spans.length(); i++) {
                    JSONObject o = spans.getJSONObject(i);
                    String ty = o.optString("t");
                    if ("audio".equals(ty) || "file".equals(ty)) {
                        String v = o.optString("v", "");
                        if (!v.isEmpty() && !out.contains(v)) out.add(v);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}