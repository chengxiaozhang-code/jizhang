package com.afeng.jizhang;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 笔记列表页（独立模块，只读 notes.db 和私有目录 noteimgs）
 * - 卡片按 置顶 > 更新时间 倒序；显示标题、摘要、首图缩略图、时间
 * - 搜索、长按多选批量删除、单篇 ⋮ 菜单（置顶/复制全文/系统分享/删除）
 */
public class NotesActivity extends AppCompatActivity {

    private NoteDbHelper db;
    private LinearLayout llNotes;
    private LinearLayout llSelBar;
    private TextView tvSelCount;
    private EditText etSearch;
    private final List<NoteDbHelper.Note> shown = new ArrayList<>();
    private final Set<Long> selected = new HashSet<>();
    private boolean selMode = false;
    private String keyword = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notes);
        db = new NoteDbHelper(this);
        llNotes = findViewById(R.id.ll_notes);
        llSelBar = findViewById(R.id.ll_sel_bar);
        tvSelCount = findViewById(R.id.tv_sel_count);
        etSearch = findViewById(R.id.et_note_search);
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

    private File noteDir() {
        File dir = new File(getFilesDir(), "noteimgs");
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

    // ---------- 列表 ----------

    private void reload() {
        List<NoteDbHelper.Note> all = db.queryAll();
        shown.clear();
        String kw = keyword.toLowerCase(Locale.CHINA);
        for (NoteDbHelper.Note n : all) {
            if (!kw.isEmpty()) {
                String title = n.title == null ? "" : n.title;
                String plain = plainText(n.content);
                if (!title.toLowerCase(Locale.CHINA).contains(kw) && !plain.toLowerCase(Locale.CHINA).contains(kw))
                    continue;
            }
            shown.add(n);
        }
        llNotes.removeAllViews();
        if (shown.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(all.isEmpty() ? "还没有笔记。点下面「写笔记」开始记。" : "没有找到匹配的笔记");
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
                .setMessage("笔记里的图片会一起删除，删了不能恢复。")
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
    }

    // ---------- 单篇 ⋮ 菜单 ----------

    private void showMenu(final NoteDbHelper.Note n) {
        boolean pinned = n.pinned == 1;
        String[] items = {pinned ? "取消置顶" : "置顶", "复制全文", "系统分享", "删除"};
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
                .setMessage((n.title == null ? "无标题" : n.title) + "\n（里面的图片会一起删除）")
                .setPositiveButton("删除", (d, w) -> {
                    deleteFilesOf(n);
                    db.delete(n.id);
                    reload();
                    toast("已删除");
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
