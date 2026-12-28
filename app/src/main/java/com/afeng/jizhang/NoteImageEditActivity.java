package com.afeng.jizhang;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 笔记图片编辑页（独立模块，只读写私有目录 noteimgs 里指定的那张图片）
 * 支持：涂鸦、加文字、打码（马赛克）、裁剪、撤销，完成后覆盖保存回原图文件。
 */
public class NoteImageEditActivity extends AppCompatActivity {

    private NoteImageEditView ev;
    private File target;
    private boolean changed = false;

    private TextView tvDraw, tvText, tvMosaic, tvCrop, tvApplyCrop;
    private TextView[] modeViews;
    private TextView[] colorViews;
    private TextView[] widthViews;
    private int curColor = 0xFFD64545;
    private int curWidthLevel = 1;

    private static final int[] COLORS = {0xFFD64545, 0xFFFFD400, 0xFF178A5B, 0xFF2F6FED, 0xFF1B1F1D, 0xFFFFFFFF};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_note_image_edit);
        String name = getIntent().getStringExtra("name");
        if (name == null || name.isEmpty()) {
            finish();
            return;
        }
        target = new File(new File(getFilesDir(), "noteimgs"), name);
        Bitmap bm = decode(target, 1600);
        if (bm == null) {
            toast("图片读不出来");
            finish();
            return;
        }
        ev = findViewById(R.id.ev_edit);
        ev.setBitmap(bm);
        ev.setOnTextTap((bx, by) -> askText(bx, by));

        tvDraw = findViewById(R.id.tb_img_draw);
        tvText = findViewById(R.id.tb_img_text);
        tvMosaic = findViewById(R.id.tb_img_mosaic);
        tvCrop = findViewById(R.id.tb_img_crop);
        tvApplyCrop = findViewById(R.id.tb_img_apply_crop);
        modeViews = new TextView[]{tvDraw, tvText, tvMosaic, tvCrop};

        tvDraw.setOnClickListener(v -> selectMode(NoteImageEditView.MODE_DRAW));
        tvText.setOnClickListener(v -> selectMode(NoteImageEditView.MODE_TEXT));
        tvMosaic.setOnClickListener(v -> selectMode(NoteImageEditView.MODE_MOSAIC));
        tvCrop.setOnClickListener(v -> selectMode(NoteImageEditView.MODE_CROP));
        tvApplyCrop.setOnClickListener(v -> {
            if (ev.applyCrop()) {
                changed = true;
                toast("已裁剪");
            }
        });
        findViewById(R.id.tb_img_undo).setOnClickListener(v -> {
            if (ev.undo()) {
                changed = true;
            } else {
                toast("没有可以撤销的操作");
            }
        });

        int[] colorIds = {R.id.c_img_red, R.id.c_img_yellow, R.id.c_img_green, R.id.c_img_blue, R.id.c_img_black, R.id.c_img_white};
        colorViews = new TextView[colorIds.length];
        for (int i = 0; i < colorIds.length; i++) {
            final int idx = i;
            colorViews[i] = findViewById(colorIds[i]);
            colorViews[i].setOnClickListener(v -> selectColor(idx));
        }

        int[] widthIds = {R.id.w_img_thin, R.id.w_img_mid, R.id.w_img_thick};
        widthViews = new TextView[widthIds.length];
        for (int i = 0; i < widthIds.length; i++) {
            final int idx = i;
            widthViews[i] = findViewById(widthIds[i]);
            widthViews[i].setOnClickListener(v -> selectWidth(idx));
        }

        findViewById(R.id.btn_img_back).setOnClickListener(v -> confirmExit());
        findViewById(R.id.btn_img_done).setOnClickListener(v -> saveAndFinish());

        selectMode(NoteImageEditView.MODE_DRAW);
        selectColor(0);
        selectWidth(1);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void setChip(TextView v, boolean on) {
        v.setBackgroundResource(on ? R.drawable.bg_accent : R.drawable.bg_badge);
        v.setTextColor(getColor(on ? android.R.color.white : R.color.text_main));
    }

    private void selectMode(int m) {
        ev.setMode(m);
        for (int i = 0; i < modeViews.length; i++) setChip(modeViews[i], i == m);
        tvApplyCrop.setVisibility(m == NoteImageEditView.MODE_CROP ? View.VISIBLE : View.GONE);
    }

    private void selectColor(int idx) {
        curColor = COLORS[idx];
        ev.setColor(curColor);
        for (int i = 0; i < colorViews.length; i++) {
            colorViews[i].setAlpha(i == idx ? 1f : 0.45f);
            colorViews[i].setBackgroundResource(i == idx ? R.drawable.bg_accent : R.drawable.bg_badge);
        }
    }

    private void selectWidth(int idx) {
        curWidthLevel = idx;
        ev.setStroke(idx);
        for (int i = 0; i < widthViews.length; i++) setChip(widthViews[i], i == idx);
    }

    private void askText(float bx, float by) {
        final EditText et = new EditText(this);
        et.setHint("输入要加的文字");
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("加文字")
                .setView(box)
                .setPositiveButton("写上", (d, w) -> {
                    String t = et.getText().toString().trim();
                    if (t.isEmpty()) return;
                    ev.drawText(bx, by, t);
                    changed = true;
                })
                .setNegativeButton("取消", null)
                .show();
        et.requestFocus();
    }

    private void confirmExit() {
        if (!changed) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("放弃这次修改？")
                .setMessage("还没点「完成」，现在退出不会保存修改。")
                .setPositiveButton("放弃退出", (d, w) -> finish())
                .setNegativeButton("继续编辑", null)
                .show();
    }

    private void saveAndFinish() {
        try {
            Bitmap out = ev.getBitmap();
            if (out == null) {
                toast("图片已丢失");
                return;
            }
            boolean png = target.getName().toLowerCase().endsWith(".png");
            File tmp = new File(target.getParentFile(), "tmp_" + System.currentTimeMillis() + (png ? ".png" : ".jpg"));
            FileOutputStream fo = new FileOutputStream(tmp);
            if (png) out.compress(Bitmap.CompressFormat.PNG, 100, fo);
            else out.compress(Bitmap.CompressFormat.JPEG, 92, fo);
            fo.close();
            if (!tmp.renameTo(target)) {
                // 个别机型 renameTo 不能覆盖，先删旧文件再改名
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                if (!tmp.renameTo(target)) {
                    toast("保存失败：写不进文件");
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return;
                }
            }
            setResult(RESULT_OK);
            finish();
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    private Bitmap decode(File f, int max) {
        try {
            if (!f.exists()) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int s = 1;
            while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (bm == null) return null;
            if (!bm.isMutable() || bm.getConfig() != Bitmap.Config.ARGB_8888) {
                Bitmap copy = bm.copy(Bitmap.Config.ARGB_8888, true);
                bm.recycle();
                bm = copy;
            }
            return bm;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void onBackPressed() {
        confirmExit();
    }

    @Override
    protected void onDestroy() {
        if (ev != null) ev.recycle();
        super.onDestroy();
    }
}
