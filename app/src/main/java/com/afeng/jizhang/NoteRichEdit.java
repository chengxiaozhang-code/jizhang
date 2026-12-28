package com.afeng.jizhang;

import android.content.Context;
import android.graphics.Rect;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * 笔记正文编辑框（独立组件，只给笔记模块用）：
 * - 点待办行开头的 ☐/☑ 可切换勾选状态
 * - 点录音/文件/位置/链接 可触发对应操作
 * - 点图片可弹菜单（编辑/前移/后移/删除）
 * - 不启用 LinkMovementMethod，避免影响正常打字和选中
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

    public interface Callback {
        void onTodoTap(int lineStart, int lineEndWithNl);

        void onImageTap(ImageSpan span, int spanStart);

        void onItemTap(ItemSpan span);
    }

    private Callback callback;

    public NoteRichEdit(Context c) {
        super(c);
    }

    public NoteRichEdit(Context c, AttributeSet a) {
        super(c, a);
    }

    public NoteRichEdit(Context c, AttributeSet a, int d) {
        super(c, a, d);
    }

    public void setCallback(Callback cb) {
        this.callback = cb;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && callback != null && isEnabled()) {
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
                if (cs instanceof Spanned) {
                    Spanned sp = (Spanned) cs;
                    // 再判 录音/文件/位置/链接
                    ItemSpan[] its = sp.getSpans(off, Math.min(cs.length(), off + 1), ItemSpan.class);
                    if (its != null && its.length > 0) {
                        for (ItemSpan it : its) {
                            int s = sp.getSpanStart(it);
                            int e = sp.getSpanEnd(it);
                            if (off >= s && off < e) {
                                callback.onItemTap(it);
                                return true;
                            }
                        }
                    }
                    // 再判图片
                    ImageSpan[] imgs = sp.getSpans(off, Math.min(cs.length(), off + 1), ImageSpan.class);
                    if (imgs != null && imgs.length > 0) {
                        ImageSpan hit = null;
                        for (ImageSpan im : imgs) {
                            int s = sp.getSpanStart(im);
                            int e = sp.getSpanEnd(im);
                            if (off >= s && off < e) {
                                hit = im;
                                break;
                            }
                        }
                        if (hit != null) {
                            callback.onImageTap(hit, sp.getSpanStart(hit));
                            return true;
                        }
                    }
                }
            }
        }
        return super.onTouchEvent(event);
    }
}
