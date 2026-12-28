package com.afeng.jizhang;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * 笔记列表页（独立模块，只读 notes.db 和私有目录 noteimgs / notefiles）
 * - 卡片按 置顶 > 更新时间 倒序；显示标题、摘要、首图缩略图、时间、标签
 * - 搜索、按标签筛选、长按多选批量删除
 * - 单篇 ⋮ 菜单：置顶/取消置顶、复制全文、导出为长图、保存到相册、系统分享、删除
 */
public class NotesActivity extends AppCompatActivity {

    private NoteDbHelper db;
    private LinearLayout llNotes;
    private LinearLayout llSelBar;
    private TextView tvSelCount;
    private EditText etSearch;
    private LinearLayout llTags;
    private View hsvTags;
    private final List<NoteDbHelper.Note> shown = new ArrayList<>();
    private final Set<Long> selected = new HashSet<>();
    private boolean selMode = false;
    private String keyword = "";
    private String filterTag = null;
    private NoteDbHelper.Note pendingGalleryNote;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notes);
        db = new NoteDbHelper(this);
        llNotes = findViewById(R.id.ll_notes);
        llSelBar = findViewById(R.id.ll_sel_bar);
        tvSelCount = findViewById(R.id.tv_sel_count);
        etSearch = findViewById(R.id.et_note_search);
        llTags = findViewById(R.id.ll_tags);
        hsvTags = findViewById(R.id.hsv_tags);
        findViewById(R.id.btn_new_note).setOnClickListener(v ->
                startActivity(new Intent(this, NoteEditActivity.class)));
        findViewById(R.id.btn_sel_cancel).setOnClickListener(v -> exitSelMode());
        findViewById(R.id.btn_sel_all).setOnClickListener(v -> {
            selected.clear();
            for (NoteDbHelper.Note n : shown) selected.add(n.id);
            updateSelBar();
            reload();
        });
        findViewById(R.id.btn_sel_delete).setOnClickListener(v -> batchDelete());
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                keyword = s.toString().trim();
                reload();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        db.close();
        super.onDestroy();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private File noteDir() {
        File dir = new File(getFilesDir(), "noteimgs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File noteFilesDir() {
        File dir = new File(getFilesDir(), "notefiles");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    // ---------- 解析笔记内容 ----------

    static String plainText(String content) {
        if (content == null) return "";
        String t = content.trim();
        try {
            if (t.startsWith("{")) {
                JSONObject o = new JSONObject(t);
                return o.optString("text", "").replace("\uFFFC", "[图片]");
            }
            if (t.startsWith("[")) {
                JSONArray arr = new JSONArray(t);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if ("img".equals(o.optString("t"))) sb.append("[图片]\n");
                    else sb.append(o.optString("v", "")).append('\n');
                }
                return sb.toString();
            }
        } catch (Exception ignored) {
        }
        return t;
    }

    static List<String> imageNames(String content) {
        List<String> out = new ArrayList<>();
        if (content == null) return out;
        String t = content.trim();
        try {
            if (t.startsWith("{")) {
                JSONArray imgs = new JSONObject(t).optJSONArray("imgs");
                if (imgs != null) {
                    for (int i = 0; i < imgs.length(); i++) {
                        String n = imgs.getJSONObject(i).optString("n", "");
                        if (!n.isEmpty()) out.add(n);
                    }
                }
            } else if (t.startsWith("[")) {
                JSONArray arr = new JSONArray(t);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if ("img".equals(o.optString("t"))) {
                        String n = o.optString("v", "");
                        if (!n.isEmpty()) out.add(n);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** 拆标签字符串（逗号分隔）为列表。 */
    static List<String> splitTags(String tags) {
        List<String> out = new ArrayList<>();
        if (tags == null) return out;
        for (String s : tags.split(",")) {
            s = s.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static String summarize(String plain) {
        StringBuilder sb = new StringBuilder();
        for (String line : plain.split("\n")) {
            String s = line;
            if (s.startsWith("• ") || s.startsWith("☐ ") || s.startsWith("☑ ")) s = s.substring(2);
            else {
                int i = 0;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
                if (i > 0 && s.startsWith(". ", i)) s = s.substring(i + 2);
            }
            s = s.trim();
            if (s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(s);
            if (sb.length() > 70) break;
        }
        String r = sb.toString();
        return r.length() > 60 ? r.substring(0, 60) + "…" : r;
    }

    private Bitmap thumb(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0) return null;
            int s = 1;
            while (o.outWidth / (s * 2) >= 160 || o.outHeight / (s * 2) >= 160) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- 标签筛选栏 ----------

    private void buildTagBar(List<NoteDbHelper.Note> all) {
        TreeSet<String> set = new TreeSet<>();
        for (NoteDbHelper.Note n : all) set.addAll(splitTags(n.tags));
        if (filterTag != null && !set.contains(filterTag)) filterTag = null;
        llTags.removeAllViews();
        if (set.isEmpty()) {
            hsvTags.setVisibility(View.GONE);
            return;
        }
        hsvTags.setVisibility(View.VISIBLE);
        addTagChip("全部", filterTag == null);
        for (final String tag : set) {
            addTagChip("#" + tag, tag.equals(filterTag));
            final String t = tag;
            TextView chip = (TextView) llTags.getChildAt(llTags.getChildCount() - 1);
            chip.setOnClickListener(v -> {
                filterTag = t.equals(filterTag) ? null : t;
                reload();
            });
        }
        TextView allChip = (TextView) llTags.getChildAt(0);
        allChip.setOnClickListener(v -> {
            filterTag = null;
            reload();
        });
    }

    private void addTagChip(String text, boolean on) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setPadding(dp(12), dp(6), dp(12), dp(6));
        tv.setBackgroundResource(on ? R.drawable.bg_accent : R.drawable.bg_badge);
        tv.setTextColor(getColor(on ? android.R.color.white : R.color.text_main));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(6));
        tv.setLayoutParams(lp);
        llTags.addView(tv);
    }

    // ---------- 列表 ----------

    private void reload() {
        List<NoteDbHelper.Note> all = db.queryAll();
        buildTagBar(all);
        shown.clear();
        String kw = keyword.toLowerCase(Locale.CHINA);
        for (NoteDbHelper.Note n : all) {
            if (filterTag != null && !splitTags(n.tags).contains(filterTag)) continue;
            if (!kw.isEmpty()) {
                String title = n.title == null ? "" : n.title;
                String plain = plainText(n.content);
                String tg = n.tags == null ? "" : n.tags;
                if (!title.toLowerCase(Locale.CHINA).contains(kw)
                        && !plain.toLowerCase(Locale.CHINA).contains(kw)
                        && !tg.toLowerCase(Locale.CHINA).contains(kw))
                    continue;
            }
            shown.add(n);
        }
        llNotes.removeAllViews();
        if (shown.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(all.isEmpty() ? "还没有笔记。点下面「写笔记」开始记。"
                    : (filterTag != null ? "没有「#" + filterTag + "」标签的笔记" : "没有找到匹配的笔记"));
            tv.setTextColor(getColor(R.color.text_sub));
            tv.setTextSize(14);
            tv.setPadding(0, 24, 0, 0);
            llNotes.addView(tv);
            return;
        }
        for (final NoteDbHelper.Note n : shown) {
            View v = getLayoutInflater().inflate(R.layout.item_note, llNotes, false);
            TextView t = v.findViewById(R.id.tv_note_title);
            TextView meta = v.findViewById(R.id.tv_note_meta);
            TextView snippet = v.findViewById(R.id.tv_note_snippet);
            ImageView thumb = v.findViewById(R.id.iv_note_thumb);
            CheckBox cb = v.findViewById(R.id.cb_note);
            TextView more = v.findViewById(R.id.tv_note_more);

            t.setText(n.title == null || n.title.isEmpty() ? "无标题" : n.title);
            String m = n.updated == null ? "" : n.updated;
            if (n.pinned == 1) m += "　📌已置顶";
            if (n.tags != null && !n.tags.trim().isEmpty()) m += "　#" + n.tags.trim().replace(",", " #");
            meta.setText(m);
            snippet.setText(summarize(plainText(n.content)));

            List<String> imgs = imageNames(n.content);
            if (!imgs.isEmpty()) {
                File f = new File(noteDir(), imgs.get(0));
                Bitmap bm = f.exists() ? thumb(f) : null;
                if (bm != null) {
                    thumb.setImageBitmap(bm);
                    thumb.setVisibility(View.VISIBLE);
                }
            }

            cb.setVisibility(selMode ? View.VISIBLE : View.GONE);
            cb.setChecked(selected.contains(n.id));
            more.setVisibility(selMode ? View.GONE : View.VISIBLE);

            v.setOnClickListener(x -> {
                if (selMode) {
                    if (selected.contains(n.id)) selected.remove(n.id);
                    else selected.add(n.id);
                    updateSelBar();
                    reload();
                } else {
                    Intent it = new Intent(this, NoteEditActivity.class);
                    it.putExtra("id", n.id);
                    startActivity(it);
                }
            });
            v.setOnLongClickListener(x -> {
                if (!selMode) {
                    selMode = true;
                    selected.clear();
                    selected.add(n.id);
                    updateSelBar();
                    reload();
                }
                return true;
            });
            more.setOnClickListener(x -> showMenu(n));
            llNotes.addView(v);
        }
    }

    private void updateSelBar() {
        llSelBar.setVisibility(selMode ? View.VISIBLE : View.GONE);
        tvSelCount.setText("已选 " + selected.size() + " 篇");
    }

    private void exitSelMode() {
        selMode = false;
        selected.clear();
        updateSelBar();
        reload();
    }

    private void batchDelete() {
        if (selected.isEmpty()) {
            toast("还没有选笔记");
            return;
        }
        final List<Long> ids = new ArrayList<>(selected);
        new AlertDialog.Builder(this)
                .setTitle("删除选中的 " + ids.size() + " 篇笔记？")
                .setMessage("笔记里的图片、录音、文件会一起删除，删了不能恢复。")
                .setPositiveButton("删除", (d, w) -> {
                    for (long id : ids) {
                        NoteDbHelper.Note n = db.get(id);
                        if (n != null) deleteFilesOf(n);
                        db.delete(id);
                    }
                    exitSelMode();
                    toast("已删除 " + ids.size() + " 篇");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void deleteFilesOf(NoteDbHelper.Note n) {
        for (String nm : imageNames(n.content)) {
            //noinspection ResultOfMethodCallIgnored
            new File(noteDir(), nm).delete();
        }
        for (String nm : NoteRender.mediaNames(n.content)) {
            //noinspection ResultOfMethodCallIgnored
            new File(noteFilesDir(), nm).delete();
        }
    }

    // ---------- 单篇 ⋮ 菜单 ----------

    private void showMenu(final NoteDbHelper.Note n) {
        boolean pinned = n.pinned == 1;
        String[] items = {pinned ? "取消置顶" : "置顶", "复制全文", "导出为长图", "保存到相册", "系统分享", "删除"};
        new AlertDialog.Builder(this)
                .setTitle(n.title == null ? "无标题" : n.title)
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        db.setPinned(n.id, pinned ? 0 : 1);
                        toast(pinned ? "已取消置顶" : "已置顶");
                        reload();
                    } else if (w == 1) {
                        copyAll(n);
                    } else if (w == 2) {
                        exportLongImage(n);
                    } else if (w == 3) {
                        saveToGallery(n);
                    } else if (w == 4) {
                        shareAll(n);
                    } else {
                        confirmDelete(n);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void copyAll(NoteDbHelper.Note n) {
        String text = plainText(n.content);
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("note", text));
        toast("已复制全文");
    }

    private void shareAll(NoteDbHelper.Note n) {
        Intent it = new Intent(Intent.ACTION_SEND);
        it.setType("text/plain");
        it.putExtra(Intent.EXTRA_SUBJECT, n.title);
        it.putExtra(Intent.EXTRA_TEXT, plainText(n.content));
        startActivity(Intent.createChooser(it, "分享笔记"));
    }

    private void confirmDelete(final NoteDbHelper.Note n) {
        new AlertDialog.Builder(this)
                .setTitle("删除这篇笔记？")
                .setMessage((n.title == null ? "无标题" : n.title) + "\n（里面的图片、录音、文件会一起删除）")
                .setPositiveButton("删除", (d, w) -> {
                    deleteFilesOf(n);
                    db.delete(n.id);
                    reload();
                    toast("已删除");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 导出长图 / 保存到相册 ----------

    /** 把整篇笔记（标题+时间+标签+正文含格式和图片）画成一张长图。 */
    private Bitmap renderLongImage(NoteDbHelper.Note n) {
        final int W = 1080;
        final int pad = 56;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(n.title == null || n.title.isEmpty() ? "无标题" : n.title);
        tvTitle.setTextSize(26);
        tvTitle.setTextColor(0xFF1B1F1D);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(tvTitle);

        TextView tvMeta = new TextView(this);
        String meta = n.updated == null ? "" : n.updated;
        if (n.tags != null && !n.tags.trim().isEmpty()) meta += "　#" + n.tags.trim().replace(",", " #");
        tvMeta.setText(meta);
        tvMeta.setTextSize(13);
        tvMeta.setTextColor(0xFF6B7570);
        tvMeta.setPadding(0, dp(8), 0, dp(16));
        root.addView(tvMeta);

        TextView tvBody = new TextView(this);
        tvBody.setTextSize(17);
        tvBody.setTextColor(0xFF1B1F1D);
        tvBody.setLineSpacing(0, 1.25f);
        tvBody.setText(NoteRender.buildRichText(this, n.content, W - 2 * pad, dp(420)));
        root.addView(tvBody);

        TextView tvFoot = new TextView(this);
        tvFoot.setText("—— 来自「记账本 · 笔记」");
        tvFoot.setTextSize(12);
        tvFoot.setTextColor(0xFF9AA5A0);
        tvFoot.setPadding(0, dp(22), 0, 0);
        root.addView(tvFoot);

        int wSpec = View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY);
        int hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        root.measure(wSpec, hSpec);
        int h = Math.max(root.getMeasuredHeight(), 1);
        if (h > 16000) h = 16000;
        Bitmap bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(0xFFFFFFFF);
        root.layout(0, 0, W, root.getMeasuredHeight());
        root.draw(c);
        return bmp;
    }

    private void exportLongImage(final NoteDbHelper.Note n) {
        try {
            Bitmap bmp = renderLongImage(n);
            File dir = new File(getCacheDir(), "export");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "note_" + System.currentTimeMillis() + ".png");
            FileOutputStream fo = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            bmp.recycle();
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("image/png");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, n.title);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(send, 0)) {
                grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(send, "导出笔记长图"));
        } catch (Exception e) {
            toast("导出长图失败：" + e.getMessage());
        }
    }

    private void saveToGallery(final NoteDbHelper.Note n) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingGalleryNote = n;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 77);
            return;
        }
        doSaveToGallery(n);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 77) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED && pendingGalleryNote != null) {
                doSaveToGallery(pendingGalleryNote);
            } else {
                toast("没给存储权限，无法保存到相册（可继续用「导出为长图」分享保存）");
            }
            pendingGalleryNote = null;
        }
    }

    private void doSaveToGallery(NoteDbHelper.Note n) {
        Bitmap bmp = null;
        try {
            bmp = renderLongImage(n);
            String name = "记账笔记_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".png";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/记账本笔记");
                v.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri out = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (out == null) throw new Exception("相册写入失败");
                OutputStream os = getContentResolver().openOutputStream(out);
                if (os == null) throw new Exception("相册写入失败");
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                os.close();
                v.clear();
                v.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(out, v, null, null);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "记账本笔记");
                if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                File f = new File(dir, name);
                FileOutputStream fo = new FileOutputStream(f);
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fo);
                fo.close();
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(f)));
            }
            toast("已保存到相册：Pictures/记账本笔记/" + name);
        } catch (Exception e) {
            toast("保存到相册失败：" + e.getMessage());
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
    }
}
