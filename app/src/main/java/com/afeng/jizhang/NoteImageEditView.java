package com.afeng.jizhang;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayDeque;

/**
 * 笔记图片编辑画布（独立组件，只给笔记模块的“编辑图片”页面用）
 * 支持：涂鸦（手指画）、加文字、打码（马赛克）、裁剪（拖四角/拖框）、撤销。
 * 所有坐标都换算到位图的真实像素坐标，保证输出图片和屏幕上看到的一致。
 */
public class NoteImageEditView extends View {

    public static final int MODE_DRAW = 0;
    public static final int MODE_TEXT = 1;
    public static final int MODE_MOSAIC = 2;
    public static final int MODE_CROP = 3;

    public interface OnTextTap {
        void onTap(float bx, float by);
    }

    private static final int MAX_UNDO = 3;

    private Bitmap bmp;
    private int mode = MODE_DRAW;
    private int color = 0xFFD64545;
    private int stroke = 12; // 涂鸦线宽（位图像素）
    private int textSize = 48; // 文字大小（位图像素）

    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlayPaint = new Paint();
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private float scale = 1f, offX = 0, offY = 0;
    private float density = 1f;

    // 涂鸦状态
    private boolean drawing = false;
    private float lastBX, lastBY;
    // 打码状态
    private boolean mosaicing = false;
    private float mStartX, mStartY, mCurX, mCurY;
    // 裁剪状态
    private final RectF crop = new RectF();
    private boolean cropReady = false;
    private int dragCorner = -1; // 0左上 1右上 2右下 3左下 4整体移动
    private float dragLastX, dragLastY;
    // 文字点按
    private float downBX, downBY;
    private boolean moved = false;
    private OnTextTap textTap;

    private final ArrayDeque<Bitmap> undoStack = new ArrayDeque<>();

    public NoteImageEditView(Context c) {
        super(c);
        init();
    }

    public NoteImageEditView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    public NoteImageEditView(Context c, AttributeSet a, int d) {
        super(c, a, d);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        overlayPaint.setColor(0x99000000);
        overlayPaint.setStyle(Paint.Style.FILL);
        borderPaint.setColor(0xFF178A5B);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(3 * density);
        textPaint.setFakeBoldText(true);
        textPaint.setShadowLayer(3f, 2f, 2f, 0x99000000);
    }

    public void setOnTextTap(OnTextTap l) {
        textTap = l;
    }

    public void setBitmap(Bitmap b) {
        undoStack.clear();
        bmp = b;
        cropReady = false;
        requestLayout();
        invalidate();
    }

    public Bitmap getBitmap() {
        return bmp;
    }

    public void setMode(int m) {
        mode = m;
        if (m == MODE_CROP) initCrop();
        invalidate();
    }

    public int getMode() {
        return mode;
    }

    public void setColor(int c) {
        color = c;
    }

    public void setStroke(int level) {
        if (level == 0) {
            stroke = 8;
            textSize = 36;
        } else if (level == 1) {
            stroke = 14;
            textSize = 52;
        } else {
            stroke = 24;
            textSize = 76;
        }
    }

    private void computeFit() {
        if (bmp == null) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float bw = bmp.getWidth(), bh = bmp.getHeight();
        scale = Math.min(w / bw, h / bh);
        float dw = bw * scale, dh = bh * scale;
        offX = (w - dw) / 2f;
        offY = (h - dh) / 2f;
        dst.set(offX, offY, offX + dw, offY + dh);
    }

    private float toBmpX(float vx) {
        if (bmp == null || scale <= 0) return 0;
        return Math.max(0, Math.min((vx - offX) / scale, bmp.getWidth()));
    }

    private float toBmpY(float vy) {
        if (bmp == null || scale <= 0) return 0;
        return Math.max(0, Math.min((vy - offY) / scale, bmp.getHeight()));
    }

    private float toViewX(float bx) {
        return offX + bx * scale;
    }

    private float toViewY(float by) {
        return offY + by * scale;
    }

    private void initCrop() {
        if (bmp == null) return;
        float w = bmp.getWidth(), h = bmp.getHeight();
        crop.set(w * 0.08f, h * 0.08f, w * 0.92f, h * 0.92f);
        cropReady = true;
    }

    // ---------- 绘制 ----------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bmp == null) return;
        computeFit();
        canvas.drawBitmap(bmp, null, dst, bmpPaint);

        if (mode == MODE_CROP && cropReady) {
            float l = toViewX(crop.left), t = toViewY(crop.top);
            float r = toViewX(crop.right), b = toViewY(crop.bottom);
            // 四周暗色遮罩
            canvas.drawRect(0, 0, getWidth(), t, overlayPaint);
            canvas.drawRect(0, b, getWidth(), getHeight(), overlayPaint);
            canvas.drawRect(0, t, l, b, overlayPaint);
            canvas.drawRect(r, t, getWidth(), b, overlayPaint);
            canvas.drawRect(l, t, r, b, borderPaint);
            float hr = 9 * density;
            canvas.drawCircle(l, t, hr, borderPaint);
            canvas.drawCircle(r, t, hr, borderPaint);
            canvas.drawCircle(r, b, hr, borderPaint);
            canvas.drawCircle(l, b, hr, borderPaint);
        }

        if (mode == MODE_MOSAIC && mosaicing) {
            float l = toViewX(Math.min(mStartX, mCurX)), t = toViewY(Math.min(mStartY, mCurY));
            float r = toViewX(Math.max(mStartX, mCurX)), b = toViewY(Math.max(mStartY, mCurY));
            canvas.drawRect(l, t, r, b, borderPaint);
        }
    }

    // ---------- 触摸 ----------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return false;
        computeFit();
        float vx = e.getX(), vy = e.getY();
        switch (mode) {
            case MODE_DRAW:
                return touchDraw(e, vx, vy);
            case MODE_TEXT:
                return touchText(e, vx, vy);
            case MODE_MOSAIC:
                return touchMosaic(e, vx, vy);
            case MODE_CROP:
                return touchCrop(e, vx, vy);
            default:
                return super.onTouchEvent(e);
        }
    }

    private boolean touchDraw(MotionEvent e, float vx, float vy) {
        float bx = toBmpX(vx), by = toBmpY(vy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                saveUndo();
                drawing = true;
                lastBX = bx;
                lastBY = by;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drawing) {
                    Canvas c = new Canvas(bmp);
                    strokePaint.setColor(color);
                    strokePaint.setStyle(Paint.Style.STROKE);
                    strokePaint.setStrokeWidth(stroke);
                    strokePaint.setStrokeCap(Paint.Cap.ROUND);
                    strokePaint.setStrokeJoin(Paint.Join.ROUND);
                    c.drawLine(lastBX, lastBY, bx, by, strokePaint);
                    lastBX = bx;
                    lastBY = by;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drawing = false;
                invalidate();
                return true;
        }
        return true;
    }

    private boolean touchText(MotionEvent e, float vx, float vy) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downBX = toBmpX(vx);
                downBY = toBmpY(vy);
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                moved = true;
                return true;
            case MotionEvent.ACTION_UP:
                if (!moved && textTap != null) textTap.onTap(downBX, downBY);
                return true;
        }
        return true;
    }

    private boolean touchMosaic(MotionEvent e, float vx, float vy) {
        float bx = toBmpX(vx), by = toBmpY(vy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mosaicing = true;
                mStartX = bx;
                mStartY = by;
                mCurX = bx;
                mCurY = by;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mosaicing) {
                    mCurX = bx;
                    mCurY = by;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mosaicing) {
                    mosaicing = false;
                    int l = (int) Math.min(mStartX, bx), t = (int) Math.min(mStartY, by);
                    int r = (int) Math.max(mStartX, bx), b = (int) Math.max(mStartY, by);
                    if (r - l >= 8 && b - t >= 8) {
                        saveUndo();
                        applyMosaic(new RectF(l, t, r, b));
                    } else {
                        ToastHelper.show(getContext(), "打码区域太小，拖大一点再松手");
                    }
                    invalidate();
                }
                return true;
        }
        return true;
    }

    private boolean touchCrop(MotionEvent e, float vx, float vy) {
        if (!cropReady) initCrop();
        float bx = toBmpX(vx), by = toBmpY(vy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float tol = 26 * density / Math.max(scale, 0.0001f);
                float[] cx = {crop.left, crop.right, crop.right, crop.left};
                float[] cy = {crop.top, crop.top, crop.bottom, crop.bottom};
                dragCorner = -1;
                for (int i = 0; i < 4; i++) {
                    if (Math.abs(bx - cx[i]) <= tol && Math.abs(by - cy[i]) <= tol) {
                        dragCorner = i;
                        break;
                    }
                }
                if (dragCorner < 0 && bx > crop.left && bx < crop.right && by > crop.top && by < crop.bottom) {
                    dragCorner = 4;
                }
                dragLastX = bx;
                dragLastY = by;
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragCorner < 0) return true;
                float bw = bmp.getWidth(), bh = bmp.getHeight();
                final float min = 40;
                if (dragCorner == 4) {
                    float dx = bx - dragLastX, dy = by - dragLastY;
                    if (crop.left + dx < 0) dx = -crop.left;
                    if (crop.right + dx > bw) dx = bw - crop.right;
                    if (crop.top + dy < 0) dy = -crop.top;
                    if (crop.bottom + dy > bh) dy = bh - crop.bottom;
                    crop.offset(dx, dy);
                } else {
                    if (dragCorner == 0) {
                        crop.left = Math.max(0, Math.min(bx, crop.right - min));
                        crop.top = Math.max(0, Math.min(by, crop.bottom - min));
                    } else if (dragCorner == 1) {
                        crop.right = Math.min(bw, Math.max(bx, crop.left + min));
                        crop.top = Math.max(0, Math.min(by, crop.bottom - min));
                    } else if (dragCorner == 2) {
                        crop.right = Math.min(bw, Math.max(bx, crop.left + min));
                        crop.bottom = Math.min(bh, Math.max(by, crop.top + min));
                    } else if (dragCorner == 3) {
                        crop.left = Math.max(0, Math.min(bx, crop.right - min));
                        crop.bottom = Math.min(bh, Math.max(by, crop.top + min));
                    }
                }
                dragLastX = bx;
                dragLastY = by;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragCorner = -1;
                return true;
        }
        return true;
    }

    // ---------- 具体编辑动作 ----------

    /** 在 (bx,by) 位置写上文字（文字基线点）。 */
    public void drawText(float bx, float by, String msg) {
        if (bmp == null || msg == null || msg.trim().isEmpty()) return;
        saveUndo();
        Canvas c = new Canvas(bmp);
        textPaint.setColor(color);
        textPaint.setTextSize(textSize);
        textPaint.setStyle(Paint.Style.FILL);
        float x = Math.max(4, Math.min(bx, bmp.getWidth() - 8));
        float y = Math.max(textSize * 0.8f, Math.min(by, bmp.getHeight() - 6));
        c.drawText(msg.trim(), x, y, textPaint);
        invalidate();
    }

    private void applyMosaic(RectF r) {
        int left = Math.max(0, (int) r.left), top = Math.max(0, (int) r.top);
        int w = Math.min(bmp.getWidth() - left, (int) r.width());
        int h = Math.min(bmp.getHeight() - top, (int) r.height());
        if (w <= 0 || h <= 0) return;
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, left, top, w, h);
        int block = Math.max(8, Math.min(w, h) / 14);
        for (int by = 0; by < h; by += block) {
            for (int bx = 0; bx < w; bx += block) {
                long a = 0, rr = 0, gg = 0, bb = 0;
                int cnt = 0;
                int yEnd = Math.min(h, by + block), xEnd = Math.min(w, bx + block);
                for (int y = by; y < yEnd; y++) {
                    for (int x = bx; x < xEnd; x++) {
                        int col = px[y * w + x];
                        a += (col >>> 24) & 0xff;
                        rr += (col >> 16) & 0xff;
                        gg += (col >> 8) & 0xff;
                        bb += col & 0xff;
                        cnt++;
                    }
                }
                int avg = ((int) (a / cnt) << 24) | ((int) (rr / cnt) << 16) | ((int) (gg / cnt) << 8) | (int) (bb / cnt);
                for (int y = by; y < yEnd; y++) {
                    for (int x = bx; x < xEnd; x++) px[y * w + x] = avg;
                }
            }
        }
        bmp.setPixels(px, 0, w, left, top, w, h);
    }

    /** 按当前裁剪框裁剪（只有裁剪模式下有效）。 */
    public boolean applyCrop() {
        if (bmp == null || !cropReady) return false;
        int l = Math.max(0, Math.round(crop.left));
        int t = Math.max(0, Math.round(crop.top));
        int w = Math.min(bmp.getWidth() - l, Math.round(crop.width()));
        int h = Math.min(bmp.getHeight() - t, Math.round(crop.height()));
        if (w < 32 || h < 32) {
            ToastHelper.show(getContext(), "裁剪框太小了");
            return false;
        }
        saveUndo();
        Bitmap cut = Bitmap.createBitmap(bmp, l, t, w, h);
        bmp = cut;
        cropReady = false;
        initCrop();
        invalidate();
        return true;
    }

    private void saveUndo() {
        if (bmp == null) return;
        undoStack.addFirst(bmp.copy(Bitmap.Config.ARGB_8888, true));
        while (undoStack.size() > MAX_UNDO) {
            Bitmap old = undoStack.pollLast();
            if (old != null && !old.isRecycled()) old.recycle();
        }
    }

    public boolean undo() {
        if (undoStack.isEmpty()) return false;
        Bitmap prev = undoStack.pollFirst();
        if (prev == null) return false;
        bmp = prev;
        cropReady = false;
        if (mode == MODE_CROP) initCrop();
        invalidate();
        return true;
    }

    public void recycle() {
        undoStack.clear();
        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        bmp = null;
    }

    /** 轻提示工具（避免依赖 Activity）。 */
    static class ToastHelper {
        static void show(Context c, String s) {
            android.widget.Toast.makeText(c, s, android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
