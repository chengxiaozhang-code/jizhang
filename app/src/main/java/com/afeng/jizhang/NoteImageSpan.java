package com.afeng.jizhang;

import android.graphics.drawable.Drawable;
import android.text.style.ImageSpan;

/** 笔记内图片的 ImageSpan，额外记录大图/小图显示模式（笔记模块专用）。 */
public class NoteImageSpan extends ImageSpan {
    public final boolean big;

    public NoteImageSpan(Drawable drawable, String source, boolean big) {
        super(drawable, source, ImageSpan.ALIGN_BASELINE);
        this.big = big;
    }
}