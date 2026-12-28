package com.afeng.jizhang;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** 笔记编辑：文字块+图片块混排（微信笔记式）；长按图片→扫一扫/查看/删除。 */
public class NoteEditActivity extends AppCompatActivity {

    private NoteDbHelper db;
    private long id = -1;
    private LinearLayout llBlocks;
    private EditText etTitle;
    private ActivityResultLauncher<String> pick;
    private final Set<String> origNames = new HashSet<>();
    private boolean saved = false;
    private float d;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_note_edit);
        d = getResources().getDisplayMetrics().density;
        db = new NoteDbHelper(this);
        id = getIntent().getLongExtra("id", -1);
        etTitle = findViewById(R.id.et_note_title);
        llBlocks = findViewById(R.id.ll_blocks);
        findViewById(R.id.btn_add_text).setOnClickListener(v -> addTextBlock(""));
        findViewById(R.id.btn_add_img).setOnClickListener(v -> pick.launch("image/*"));
        findViewById(R.id.btn_save_note).setOnClickListener(v -> save());
        pick = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) addImageFromUri(uri);
        });
        if (id >= 0) {
            NoteDbHelper.Note n = db.get(id);
            if (n != null) {
                etTitle.setText(n.title);
                try {
                    JSONArray arr = new JSONArray(n.content);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        if ("img".equals(o.optString("t"))) {
                            String nm = o.optString("v");
                            origNames.add(nm);
                            addImageBlock(nm);
                        } else {
                            addTextBlock(o.optString("v"));
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }
        if (llBlocks.getChildCount() == 0) addTextBlock("");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private File noteDir() {
        File dir = new File(getFilesDir(), "noteimgs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void addTextBlock(String v) {
        EditText et = new EditText(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (6 * d);
        et.setLayoutParams(lp);
        et.setBackground(null);
        et.setHint("写点什么…");
        et.setTextSize(15);
        et.setTextColor(getColor(R.color.text_main));
        et.setHintTextColor(getColor(R.color.text_sub));
        et.setText(v);
        et.setTag("text");
        llBlocks.addView(et);
    }

    private Bitmap decodeSampled(File f, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
    }

    private void addImageBlock(final String name) {
        File f = new File(noteDir(), name);
        if (!f.exists()) return;
        ImageView iv = new ImageView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * d);
        iv.setLayoutParams(lp);
        iv.setAdjustViewBounds(true);
        iv.setMaxHeight((int) (320 * d));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundResource(R.drawable.bg_badge);
        int pad = (int) (4 * d);
        iv.setPadding(pad, pad, pad, pad);
        iv.setImageBitmap(decodeSampled(f, 1080));
        iv.setTag("img:" + name);
        iv.setOnLongClickListener(v -> {
            imageMenu(name, iv);
            return true;
        });
        llBlocks.addView(iv);
    }

    private void imageMenu(final String name, final ImageView iv) {
        new AlertDialog.Builder(this)
                .setTitle("图片")
                .setItems(new String[]{"扫一扫（识别二维码）", "查看大图", "删除这张"}, (dlg, which) -> {
                    if (which == 0) scan(name);
                    else if (which == 1) view(name);
                    else llBlocks.removeView(iv);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void scan(String name) {
        String text = QrUtil.decode(new File(noteDir(), name));
        if (text == null) {
            toast("没识别到二维码");
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("qr", text));
        toast("已识别并复制，选择应用打开");
        QrUtil.openChooser(this, text);
    }

    private void view(String name) {
        File f = new File(noteDir(), name);
        if (!f.exists()) {
            toast("图片文件不存在");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setDataAndType(uri, "image/*");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(it);
        } catch (Exception e) {
            toast("没有能打开图片的应用");
        }
    }

    private void addImageFromUri(Uri uri) {
        try {
            String mime = getContentResolver().getType(uri);
            String ext = "jpg";
            if (mime != null) {
                if (mime.contains("png")) ext = "png";
                else if (mime.contains("webp")) ext = "webp";
                else if (mime.contains("gif")) ext = "gif";
            }
            File f = new File(noteDir(),
                    System.currentTimeMillis() + "_" + (int) (Math.random() * 100000) + "." + ext);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                toast("读不到图片");
                return;
            }
            FileOutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            out.close();
            addImageBlock(f.getName());
            toast("已插入图片");
        } catch (Exception ex) {
            toast("加图片失败：" + ex.getMessage());
        }
    }

    private Set<String> currentNames() {
        Set<String> cur = new HashSet<>();
        for (int i = 0; i < llBlocks.getChildCount(); i++) {
            Object tag = llBlocks.getChildAt(i).getTag();
            if (tag instanceof String && ((String) tag).startsWith("img:"))
                cur.add(((String) tag).substring(4));
        }
        return cur;
    }

    private void save() {
        try {
            JSONArray arr = new JSONArray();
            String firstText = "";
            for (int i = 0; i < llBlocks.getChildCount(); i++) {
                View c = llBlocks.getChildAt(i);
                Object tag = c.getTag();
                if ("text".equals(tag)) {
                    String t = ((EditText) c).getText().toString();
                    if (!t.trim().isEmpty()) {
                        JSONObject o = new JSONObject();
                        o.put("t", "text");
                        o.put("v", t);
                        arr.put(o);
                        if (firstText.isEmpty()) firstText = t.trim();
                    }
                } else if (tag instanceof String && ((String) tag).startsWith("img:")) {
                    JSONObject o = new JSONObject();
                    o.put("t", "img");
                    o.put("v", ((String) tag).substring(4));
                    arr.put(o);
                }
            }
            if (arr.length() == 0) {
                toast("笔记是空的，写点内容或加张图");
                return;
            }
            String title = etTitle.getText().toString().trim();
            if (title.isEmpty()) {
                title = firstText.isEmpty() ? "无标题" : firstText.split("\n")[0];
                if (title.length() > 20) title = title.substring(0, 20);
            }
            String updated = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
            if (id < 0) id = db.insert(title, updated, arr.toString());
            else db.update(id, title, updated, arr.toString());
            Set<String> cur = currentNames();
            for (String o : origNames) {
                if (!cur.contains(o))
                    //noinspection ResultOfMethodCallIgnored
                    new File(noteDir(), o).delete();
            }
            saved = true;
            toast("笔记已保存");
            finish();
        } catch (Exception ex) {
            toast("保存失败：" + ex.getMessage());
        }
    }

    @Override
    protected void onDestroy() {
        if (!saved) {
            Set<String> cur = currentNames();
            for (String n : cur) {
                if (!origNames.contains(n))
                    //noinspection ResultOfMethodCallIgnored
                    new File(noteDir(), n).delete();
            }
        }
        db.close();
        super.onDestroy();
    }
}
