package com.afeng.jizhang;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.ParagraphStyle;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * 笔记正文编辑框（独立组件，只给笔记模块用）：
 * - 点待办行开头的 ☐/☑ 可切换勾选状态
 * - 点录音/文件/位置/链接 可触发对应操作
 * - 点图片可弹菜单（编辑/前移/后移/删除）
 * - 长按图片或文件附件/录音可弹长按菜单
 * - 分割线用 DividerSpan 画满整行
 */
public class NoteRichEdit extends AppCompatEditText {

    public static final char BOX_OFF = '\u2610'; // ☐
    public static final char BOX_ON = '\u2611';  // ☑

    /** 笔记里的附件/链接标记：kind = audio / file / loc / link，value = 文件名或网址或坐标 */
    public static class ItemSpan {
        public final String kind;
        public final String value;

        public ItemSpan(String kind, String value) {
            this.kind = kind;
            this.value = value;
        }
    }

    /** 分割线样式：在段落所在行画一条横线。 */
    public static class DividerSpan implements LineBackgroundSpan, ParagraphStyle {
        private final float density;

        public DividerSpan(float density) {
            this.density = density;
        }

        @Override
        public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom,
                                   CharSequence text, int start, int end, int lnum) {
            int oldColor = p.getColor();
            Paint.Style oldStyle = p.getStyle();
            float oldStroke = p.getStrokeWidth();
            p.setColor(0xFFD9DEE1);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, 1.2f * density));
            float y = (top + bottom) / 2f;
            float x1 = left + 2f * density;
            float x2 = right - 2f * density;
            if (x2 > x1) c.drawLine(x1, y, x2, y, p);
            p.setColor(oldColor);
            p.setStyle(oldStyle);
            p.setStrokeWidth(oldStroke);
        }
    }

    public interface Callback {
        void onTodoTap(int lineStart, int lineEndWithNl);

        void onImageTap(ImageSpan span, int spanStart);

        void onItemTap(ItemSpan span);

        void onAttachmentLongPress(ImageSpan span, int spanStart);

        void onItemLongPress(ItemSpan span);
    }

    private Callback callback;
    private final Handler lpHandler = new Handler(Looper.getMainLooper());
    private final int touchSlop;
    private Runnable longPressRunnable;
    private boolean longFired;
    private boolean pressingAttachment;
    private ImageSpan pressImg;
    private int pressImgStart;
    private ItemSpan pressItem;
    private float downX, downY;

    public NoteRichEdit(Context c) {
        super(c);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public NoteRichEdit(Context c, AttributeSet a) {
        super(c, a);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public NoteRichEdit(Context c, AttributeSet a, int d) {
        super(c, a, d);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public void setCallback(Callback cb) {
        this.callback = cb;
    }

    private void cancelAttachmentLongPress() {
        if (longPressRunnable != null) {
            lpHandler.removeCallbacks(longPressRunnable);
            longPressRunnable = null;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && callback != null && isEnabled()) {
            longFired = false;
            pressingAttachment = false;
            pressImg = null;
            pressItem = null;
            int off = getOffsetForPosition(event.getX(), event.getY());
            CharSequence cs = getText();
            if (cs instanceof Spanned && off >= 0 && off <= cs.length()) {
                Spanned sp = (Spanned) cs;
                ItemSpan[] its = sp.getSpans(off, Math.min(cs.length(), off + 1), ItemSpan.class);
                if (its != null) {
                    for (ItemSpan it : its) {
                        int s = sp.getSpanStart(it), e = sp.getSpanEnd(it);
                        if (off >= s && off < e) {
                            pressItem = it;
                            break;
                        }
                    }
                }
                if (pressItem == null) {
                    ImageSpan[] imgs = sp.getSpans(off, Math.min(cs.length(), off + 1), ImageSpan.class);
                    if (imgs != null) {
                        for (ImageSpan im : imgs) {
                            int s = sp.getSpanStart(im), e = sp.getSpanEnd(im);
                            if (off >= s && off < e) {
                                pressImg = im;
                                pressImgStart = s;
                                break;
                            }
                        }
                    }
                }
            }
            if (pressImg != null || pressItem != null) {
                pressingAttachment = true;
                downX = event.getX();
                downY = event.getY();
                final ImageSpan fImg = pressImg;
                final int fStart = pressImgStart;
                final ItemSpan fItem = pressItem;
                longPressRunnable = () -> {
                    longFired = true;
                    if (callback != null) {
                        if (fImg != null) callback.onAttachmentLongPress(fImg, fStart);
                        else if (fItem != null) callback.onItemLongPress(fItem);
                    }
                };
                lpHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout());
                return true;
            }
        }

        if (pressingAttachment) {
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = event.getX() - downX, dy = event.getY() - downY;
                if (dx * dx + dy * dy > touchSlop * touchSlop) {
                    cancelAttachmentLongPress();
                    longFired = true;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                cancelAttachmentLongPress();
                if (!longFired && callback != null) {
                    if (pressImg != null) callback.onImageTap(pressImg, pressImgStart);
                    else if (pressItem != null) callback.onItemTap(pressItem);
                }
                pressingAttachment = false;
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                cancelAttachmentLongPress();
                pressingAttachment = false;
                return true;
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP && callback != null && isEnabled()) {
            int off = getOffsetForPosition(event.getX(), event.getY());
            CharSequence cs = getText();
            Layout layout = getLayout();
            if (cs != null && layout != null && off >= 0 && off <= cs.length()) {
                int line = layout.getLineForOffset(off);
                int ls = layout.getLineStart(line);
                int le = layout.getLineEnd(line);
                // 先判待办符号
                if (ls + 1 < cs.length() && (cs.charAt(ls) == BOX_OFF || cs.charAt(ls) == BOX_ON)
                        && off <= ls + 2) {
                    callback.onTodoTap(ls, le);
                    return true;
                }
            }
        }
        return super.onTouchEvent(event);
    }
}