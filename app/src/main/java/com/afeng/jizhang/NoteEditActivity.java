package com.afeng.jizhang;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.widget.TextView;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 笔记编辑页（独立模块，只读写 notes.db 和私有目录 noteimgs）
 * - 正文第一行自动当标题，光标直接写
 * - 工具栏：粗体/斜体/下划线/删除线/文字颜色/背景高亮/无序列表/有序列表/待办勾选/分割线
 * - 可插入图片（相册多选或拍照），点图片可前移/后移/删除
 * - 自动保存：每 3 秒、暂停、返回、退出都会保存，不丢内容
 * 内容格式 v2：{"v":2,"text":"...","spans":[{t,s,e,c}],"imgs":[{n,p}]}
 */
public class NoteEditActivity extends AppCompatActivity implements NoteRichEdit.Callback {

    private static final int[] TEXT_COLORS = {0xFFD64545, 0xFFE67E22, 0xFF178A5B, 0xFF2F6FED, 0xFF8E44AD, 0xFF1B1F1D};
    private static final String[] TEXT_COLOR_NAMES = {"红", "橙", "绿", "蓝", "紫", "黑"};
    private static final int[] BG_COLORS = {0xFFFFF3A3, 0xFFC9F2DF, 0xFFCDE4FF, 0xFFFFD3E0};
    private static final String[] BG_COLOR_NAMES = {"黄", "绿", "蓝", "粉"};
    private static final int GRAY = 0xFF9AA5A0;
    private static final String DIVIDER = "——————————";

    private NoteDbHelper db;
    private long id = -1;
    private NoteRichEdit etBody;
    private TextView tvState;
    private boolean dirty = false;
    private boolean loading = false;
    private boolean closing = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> sessionNames = new HashSet<>();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
    private final SimpleDateFormat hms = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
    private String camName;

    private final Runnable autoSave = new Runnable() {
        @Override
        public void run() {
            if (!loading && dirty) saveInternal(true);
            handler.postDelayed(this, 3000);
        }
    };

    private final ActivityResultLauncher<String> pickImages =
            registerForActivityResult(new ActivityResultContracts.GetMultipleContents(), uris -> {
                if (uris == null) return;
                int added = 0;
                for (Uri u : uris) {
                    String name = copyImageToNoteDir(u);
                    if (name != null) {
                        insertImageAtCursor(name);
                        added++;
                    }
                }
                if (added > 0) toast("已插入 " + added + " 张图片");
            });

    private final ActivityResultLauncher<Uri> takePicture =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
                if (ok && camName != null) {
                    insertImageAtCursor(camName);
                    toast("已拍照并插入");
                } else if (camName != null) {
                    //noinspection ResultOfMethodCallIgnored
                    new File(noteDir(), camName).delete();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_note_edit);
        db = new NoteDbHelper(this);
        id = getIntent().getLongExtra("id", -1);
        etBody = findViewById(R.id.et_note_body);
        tvState = findViewById(R.id.tv_note_state);
        etBody.setCallback(this);
        etBody.setLineSpacing(0, 1.15f);

        etBody.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (loading) return;
                dirty = true;
                tvState.setText("正在编辑…");
            }
        });

        findViewById(R.id.btn_note_back).setOnClickListener(v -> exit());
        findViewById(R.id.btn_note_done).setOnClickListener(v -> exit());
        findViewById(R.id.tb_b).setOnClickListener(v -> toggleStyle(Typeface.BOLD));
        findViewById(R.id.tb_i).setOnClickListener(v -> toggleStyle(Typeface.ITALIC));
        findViewById(R.id.tb_u).setOnClickListener(v -> toggleSimpleSpan(true));
        findViewById(R.id.tb_s).setOnClickListener(v -> toggleSimpleSpan(false));
        findViewById(R.id.tb_color).setOnClickListener(v -> pickTextColor());
        findViewById(R.id.tb_bg).setOnClickListener(v -> pickBgColor());
        findViewById(R.id.tb_ul).setOnClickListener(v -> toggleListPrefix("ul"));
        findViewById(R.id.tb_ol).setOnClickListener(v -> toggleListPrefix("ol"));
        findViewById(R.id.tb_todo).setOnClickListener(v -> toggleListPrefix("todo"));
        findViewById(R.id.tb_hr).setOnClickListener(v -> insertDivider());
        findViewById(R.id.tb_img).setOnClickListener(v -> pickImages.launch("image/*"));
        findViewById(R.id.tb_cam).setOnClickListener(v -> takeCamera());

        if (id >= 0) {
            NoteDbHelper.Note n = db.get(id);
            if (n != null) loadContent(n.content);
        } else {
            etBody.requestFocus();
        }
        dirty = false;
        tvState.setText("自动保存已开启");
        handler.postDelayed(autoSave, 3000);
    }

    // ---------- 基础 ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private File noteDir() {
        File dir = new File(getFilesDir(), "noteimgs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private Bitmap decodeSampled(File f, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int s = 1;
        while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
    }

    private ImageSpan makeImageSpan(String name) {
        File f = new File(noteDir(), name);
        if (!f.exists()) return null;
        Bitmap bm = decodeSampled(f, 1080);
        if (bm == null) return null;
        int maxW = getResources().getDisplayMetrics().widthPixels - dp(64);
        int w = bm.getWidth(), h = bm.getHeight();
        if (w > maxW && w > 0) {
            h = (int) ((long) h * maxW / w);
            w = maxW;
        }
        int maxH = dp(320);
        if (h > maxH && h > 0) {
            w = (int) ((long) w * maxH / h);
            h = maxH;
        }
        BitmapDrawable d = new BitmapDrawable(getResources(), bm);
        d.setBounds(0, 0, Math.max(1, w), Math.max(1, h));
        return new ImageSpan(d, name, ImageSpan.ALIGN_BASELINE);
    }

    // ---------- 加载 / 保存 ----------

    private void loadContent(String content) {
        loading = true;
        try {
            String t = content == null ? "" : content.trim();
            if (t.startsWith("{")) {
                loadV2(new JSONObject(t));
            } else if (t.startsWith("[")) {
                loadV1(new JSONArray(t));
            } else {
                etBody.setText(t);
            }
        } catch (Exception e) {
            loading = false;
            toast("旧笔记内容读取异常，已按纯文字打开");
            return;
        }
        loading = false;
        dirty = false;
        etBody.setSelection(etBody.getText().length());
    }

    private void loadV2(JSONObject o) throws Exception {
        String text = o.optString("text", "");
        SpannableString ss = new SpannableString(text);
        JSONArray spans = o.optJSONArray("spans");
        if (spans != null) {
            for (int i = 0; i < spans.length(); i++) {
                JSONObject s = spans.getJSONObject(i);
                int a = s.optInt("s", 0), b = s.optInt("e", 0);
                a = Math.max(0, Math.min(a, text.length()));
                b = Math.max(0, Math.min(b, text.length()));
                if (b <= a) continue;
                applySpanObj(ss, s.optString("t"), a, b, s.optInt("c", 0));
            }
        }
        JSONArray imgs = o.optJSONArray("imgs");
        if (imgs != null) {
            for (int i = 0; i < imgs.length(); i++) {
                JSONObject im = imgs.getJSONObject(i);
                int p = im.optInt("p", -1);
                if (p < 0 || p >= text.length()) continue;
                ImageSpan span = makeImageSpan(im.optString("n"));
                if (span != null) ss.setSpan(span, p, p + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        etBody.setText(ss);
    }

    private void loadV1(JSONArray arr) throws Exception {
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
                if (!sb.toString().endsWith("\n")) sb.append('\n');
            }
        }
        String text = sb.toString();
        SpannableString ss = new SpannableString(text);
        int idx = 0;
        for (int i = 0; i < text.length() && idx < imgs.size(); i++) {
            if (text.charAt(i) == '\uFFFC') {
                ImageSpan span = makeImageSpan(imgs.get(idx++));
                if (span != null) ss.setSpan(span, i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        etBody.setText(ss);
    }

    private void applySpanObj(Spannable sp, String t, int s, int e, int color) {
        if ("b".equals(t)) sp.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("i".equals(t)) sp.setSpan(new StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("u".equals(t)) sp.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("s".equals(t)) sp.setSpan(new StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("fg".equals(t)) sp.setSpan(new ForegroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("bg".equals(t)) sp.setSpan(new BackgroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private String buildContent() {
        Editable ed = etBody.getText();
        String plain = ed == null ? "" : ed.toString();
        JSONArray spans = new JSONArray();
        JSONArray imgs = new JSONArray();
        try {
            if (ed != null) {
                for (StyleSpan s : ed.getSpans(0, ed.length(), StyleSpan.class)) {
                    int a = ed.getSpanStart(s), b = ed.getSpanEnd(s);
                    if (b <= a) continue;
                    if ((s.getStyle() & Typeface.BOLD) != 0) spans.put(spanObj("b", a, b, 0));
                    if ((s.getStyle() & Typeface.ITALIC) != 0) spans.put(spanObj("i", a, b, 0));
                }
                for (UnderlineSpan s : ed.getSpans(0, ed.length(), UnderlineSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s)) spans.put(spanObj("u", ed.getSpanStart(s), ed.getSpanEnd(s), 0));
                }
                for (StrikethroughSpan s : ed.getSpans(0, ed.length(), StrikethroughSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s)) spans.put(spanObj("s", ed.getSpanStart(s), ed.getSpanEnd(s), 0));
                }
                for (ForegroundColorSpan s : ed.getSpans(0, ed.length(), ForegroundColorSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s))
                        spans.put(spanObj("fg", ed.getSpanStart(s), ed.getSpanEnd(s), s.getForegroundColor()));
                }
                for (BackgroundColorSpan s : ed.getSpans(0, ed.length(), BackgroundColorSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s))
                        spans.put(spanObj("bg", ed.getSpanStart(s), ed.getSpanEnd(s), s.getBackgroundColor()));
                }
                for (ImageSpan s : ed.getSpans(0, ed.length(), ImageSpan.class)) {
                    int a = ed.getSpanStart(s);
                    if (a >= 0 && a < ed.length() && ed.charAt(a) == '\uFFFC') {
                        JSONObject o = new JSONObject();
                        o.put("n", s.getSource() == null ? "" : s.getSource());
                        o.put("p", a);
                        imgs.put(o);
                    }
                }
            }
            JSONObject root = new JSONObject();
            root.put("v", 2);
            root.put("text", plain);
            root.put("spans", spans);
            root.put("imgs", imgs);
            return root.toString();
        } catch (Exception e) {
            return plain;
        }
    }

    private JSONObject spanObj(String t, int s, int e, int c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("t", t);
        o.put("s", s);
        o.put("e", e);
        if (c != 0) o.put("c", c);
        return o;
    }

    private static String deriveTitle(String plain) {
        if (plain == null) return "";
        for (String line : plain.split("\n")) {
            String t = line;
            if (t.startsWith("• ") || t.startsWith("☐ ") || t.startsWith("☑ ")) t = t.substring(2);
            else {
                int i = 0;
                while (i < t.length() && Character.isDigit(t.charAt(i))) i++;
                if (i > 0 && t.startsWith(". ", i)) t = t.substring(i + 2);
            }
            t = t.replace("\uFFFC", "").trim();
            if (!t.isEmpty()) return t.length() > 24 ? t.substring(0, 24) : t;
        }
        return "";
    }

    private boolean isEmptyDoc() {
        Editable ed = etBody.getText();
        if (ed == null) return true;
        String s = ed.toString().replace("\uFFFC", "").trim();
        return s.isEmpty() && ed.getSpans(0, ed.length(), ImageSpan.class).length == 0;
    }

    /** 清理本次新加但已被删掉的图片文件。 */
    private void cleanupUnused() {
        Editable ed = etBody.getText();
        Set<String> used = new HashSet<>();
        if (ed != null) {
            for (ImageSpan s : ed.getSpans(0, ed.length(), ImageSpan.class)) {
                if (s.getSource() != null) used.add(s.getSource());
            }
        }
        List<String> del = new ArrayList<>();
        for (String n : sessionNames) {
            if (!used.contains(n)) del.add(n);
        }
        for (String n : del) {
            //noinspection ResultOfMethodCallIgnored
            new File(noteDir(), n).delete();
            sessionNames.remove(n);
        }
    }

    /** 保存；auto=true 为定时自动保存（空内容不落库）。返回是否真的保存了。 */
    private boolean saveInternal(boolean auto) {
        if (loading) return false;
        try {
            if (isEmptyDoc()) {
                if (auto) return false;
                if (id < 0) {
                    toast("笔记是空的，写点内容或加张图");
                    return false;
                }
            }
            String content = buildContent();
            String plain = etBody.getText() == null ? "" : etBody.getText().toString();
            String title = deriveTitle(plain);
            if (title.isEmpty()) {
                int nImg = etBody.getText() == null ? 0 : etBody.getText().getSpans(0, etBody.getText().length(), ImageSpan.class).length;
                title = nImg > 0 ? "图片笔记" : "无标题";
            }
            String now = sdf.format(new Date());
            if (id < 0) id = db.insert(title, now, content);
            else db.update(id, title, now, content);
            cleanupUnused();
            dirty = false;
            tvState.setText("已保存 " + hms.format(new Date()));
            return true;
        } catch (Exception e) {
            tvState.setText("保存失败：" + e.getMessage());
            return false;
        }
    }

    private void exit() {
        if (!isEmptyDoc() || id >= 0) saveInternal(false);
        closing = true;
        finish();
    }

    @Override
    public void onBackPressed() {
        exit();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (dirty) saveInternal(true);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(autoSave);
        if (!closing && dirty) saveInternal(true);
        db.close();
        super.onDestroy();
    }

    // ---------- 工具栏：行内样式 ----------

    private boolean hasSelection() {
        int s = etBody.getSelectionStart(), e = etBody.getSelectionEnd();
        if (s < 0 || e < 0 || s == e) {
            toast("先选中要设置的文字，再点格式");
            return false;
        }
        return true;
    }

    private void toggleStyle(int type) {
        if (!hasSelection()) return;
        int s = etBody.getSelectionStart(), e = etBody.getSelectionEnd();
        if (s > e) { int t = s; s = e; e = t; }
        Editable ed = etBody.getText();
        boolean has = false;
        for (StyleSpan sp : ed.getSpans(s, e, StyleSpan.class)) {
            if ((sp.getStyle() & type) == type && ed.getSpanStart(sp) <= s && ed.getSpanEnd(sp) >= e) has = true;
        }
        if (has) {
            for (StyleSpan sp : ed.getSpans(s, e, StyleSpan.class)) {
                if ((sp.getStyle() & type) == type && ed.getSpanStart(sp) >= s && ed.getSpanEnd(sp) <= e) ed.removeSpan(sp);
            }
        } else {
            ed.setSpan(new StyleSpan(type), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        dirty = true;
    }

    /** underline=true 处理下划线；false 处理删除线。 */
    private void toggleSimpleSpan(boolean underline) {
        if (!hasSelection()) return;
        int s = etBody.getSelectionStart(), e = etBody.getSelectionEnd();
        if (s > e) { int t = s; s = e; e = t; }
        Editable ed = etBody.getText();
        if (underline) {
            UnderlineSpan[] all = ed.getSpans(s, e, UnderlineSpan.class);
            boolean has = false;
            for (UnderlineSpan sp : all) if (ed.getSpanStart(sp) <= s && ed.getSpanEnd(sp) >= e) has = true;
            if (has) {
                for (UnderlineSpan sp : all) if (ed.getSpanStart(sp) >= s && ed.getSpanEnd(sp) <= e) ed.removeSpan(sp);
            } else ed.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            StrikethroughSpan[] all = ed.getSpans(s, e, StrikethroughSpan.class);
            boolean has = false;
            for (StrikethroughSpan sp : all) if (ed.getSpanStart(sp) <= s && ed.getSpanEnd(sp) >= e) has = true;
            if (has) {
                for (StrikethroughSpan sp : all) if (ed.getSpanStart(sp) >= s && ed.getSpanEnd(sp) <= e) ed.removeSpan(sp);
            } else ed.setSpan(new StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        dirty = true;
    }

    private void pickTextColor() {
        if (!hasSelection()) return;
        new AlertDialog.Builder(this).setTitle("选择文字颜色")
                .setItems(TEXT_COLOR_NAMES, (d, w) -> applyColor(TEXT_COLORS[w]))
                .setNegativeButton("取消", null).show();
    }

    private void pickBgColor() {
        if (!hasSelection()) return;
        String[] names = new String[BG_COLOR_NAMES.length + 1];
        System.arraycopy(BG_COLOR_NAMES, 0, names, 0, BG_COLOR_NAMES.length);
        names[BG_COLOR_NAMES.length] = "清除高亮";
        new AlertDialog.Builder(this).setTitle("选择背景高亮颜色")
                .setItems(names, (d, w) -> applyBg(w < BG_COLORS.length ? BG_COLORS[w] : 0))
                .setNegativeButton("取消", null).show();
    }

    private void applyColor(int color) {
        int s = etBody.getSelectionStart(), e = etBody.getSelectionEnd();
        if (s > e) { int t = s; s = e; e = t; }
        Editable ed = etBody.getText();
        for (ForegroundColorSpan sp : ed.getSpans(s, e, ForegroundColorSpan.class)) {
            if (ed.getSpanStart(sp) >= s && ed.getSpanEnd(sp) <= e) ed.removeSpan(sp);
        }
        ed.setSpan(new ForegroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        dirty = true;
    }

    private void applyBg(int color) {
        int s = etBody.getSelectionStart(), e = etBody.getSelectionEnd();
        if (s > e) { int t = s; s = e; e = t; }
        Editable ed = etBody.getText();
        for (BackgroundColorSpan sp : ed.getSpans(s, e, BackgroundColorSpan.class)) {
            if (ed.getSpanStart(sp) >= s && ed.getSpanEnd(sp) <= e) ed.removeSpan(sp);
        }
        if (color != 0) ed.setSpan(new BackgroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        dirty = true;
    }

    // ---------- 工具栏：列表 / 待办 / 分割线 ----------

    /** 取当前选区覆盖的各行 [行首, 行内容末(不含换行)]。 */
    private List<int[]> selectedLines(Editable ed) {
        List<int[]> lines = new ArrayList<>();
        int a = etBody.getSelectionStart(), b = etBody.getSelectionEnd();
        if (a < 0) a = 0;
        if (b < 0) b = 0;
        if (a > b) { int t = a; a = b; b = t; }
        int len = ed.length();
        int start = a;
        while (start > 0 && ed.charAt(start - 1) != '\n') start--;
        int p = start;
        while (true) {
            int nl = p;
            while (nl < len && ed.charAt(nl) != '\n') nl++;
            lines.add(new int[]{p, nl});
            if (nl >= len || nl >= b) break;
            p = nl + 1;
        }
        return lines;
    }

    private boolean lineHasKind(Editable ed, int ls, int ce, String kind) {
        String s = ed.subSequence(ls, ce).toString();
        if ("ul".equals(kind)) return s.startsWith("• ");
        if ("todo".equals(kind)) return s.startsWith("☐ ") || s.startsWith("☑ ");
        if ("ol".equals(kind)) {
            int i = 0;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            return i > 0 && s.startsWith(". ", i);
        }
        return false;
    }

    private int prefixLen(Editable ed, int ls, int ce) {
        String s = ed.subSequence(ls, ce).toString();
        if (s.startsWith("• ") || s.startsWith("☐ ") || s.startsWith("☑ ")) return 2;
        int i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
        if (i > 0 && s.startsWith(". ", i)) return i + 2;
        return 0;
    }

    private void toggleListPrefix(String kind) {
        Editable ed = etBody.getText();
        if (ed == null) return;
        List<int[]> lines = selectedLines(ed);
        boolean all = !lines.isEmpty();
        for (int[] l : lines) {
            if (!lineHasKind(ed, l[0], l[1], kind)) { all = false; break; }
        }
        // 从下往上改，避免前面的修改影响下面的行偏移
        for (int i = lines.size() - 1; i >= 0; i--) {
            int ls = lines.get(i)[0], ce = lines.get(i)[1];
            int pl = prefixLen(ed, ls, ce);
            if (pl > 0) ed.delete(ls, ls + pl);
            if (!all) {
                String prefix;
                if ("ul".equals(kind)) prefix = "• ";
                else if ("todo".equals(kind)) prefix = "☐ ";
                else prefix = (i + 1) + ". ";
                ed.insert(ls, prefix);
            }
        }
        dirty = true;
        tvState.setText("正在编辑…");
    }

    private void insertDivider() {
        Editable ed = etBody.getText();
        int pos = Math.max(0, Math.min(etBody.getSelectionStart(), ed.length()));
        String s = "\n" + DIVIDER + "\n";
        ed.insert(pos, s);
        etBody.setSelection(pos + s.length());
        dirty = true;
    }

    // ---------- 待办勾选 ----------

    @Override
    public void onTodoTap(int lineStart, int lineEndWithNl) {
        Editable ed = etBody.getText();
        if (ed == null || lineStart >= ed.length()) return;
        char c = ed.charAt(lineStart);
        if (c != NoteRichEdit.BOX_OFF && c != NoteRichEdit.BOX_ON) return;
        int ce = lineEndWithNl;
        if (ce > lineStart && ed.charAt(ce - 1) == '\n') ce--;
        if (c == NoteRichEdit.BOX_OFF) {
            ed.replace(lineStart, lineStart + 1, String.valueOf(NoteRichEdit.BOX_ON));
            setCheckedStyle(ed, lineStart, ce, true);
        } else {
            ed.replace(lineStart, lineStart + 1, String.valueOf(NoteRichEdit.BOX_OFF));
            setCheckedStyle(ed, lineStart, ce, false);
        }
        dirty = true;
        tvState.setText("正在编辑…");
    }

    private void setCheckedStyle(Editable ed, int ls, int ce, boolean checked) {
        int from = Math.min(ls + 2, ce);
        if (from >= ce) return;
        for (ForegroundColorSpan sp : ed.getSpans(from, ce, ForegroundColorSpan.class)) {
            if (sp.getForegroundColor() == GRAY && ed.getSpanStart(sp) >= from && ed.getSpanEnd(sp) <= ce) ed.removeSpan(sp);
        }
        for (StrikethroughSpan sp : ed.getSpans(from, ce, StrikethroughSpan.class)) {
            if (ed.getSpanStart(sp) >= from && ed.getSpanEnd(sp) <= ce) ed.removeSpan(sp);
        }
        if (checked) {
            ed.setSpan(new ForegroundColorSpan(GRAY), from, ce, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ed.setSpan(new StrikethroughSpan(), from, ce, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    // ---------- 图片：插入 / 点按菜单（前移/后移/删除） ----------

    private String copyImageToNoteDir(Uri uri) {
        try {
            String mime = getContentResolver().getType(uri);
            String ext = "jpg";
            if (mime != null) {
                if (mime.contains("png")) ext = "png";
                else if (mime.contains("webp")) ext = "webp";
                else if (mime.contains("gif")) ext = "gif";
            }
            File f = new File(noteDir(), "n" + System.currentTimeMillis() + "_" + (int) (Math.random() * 100000) + "." + ext);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            FileOutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            out.close();
            return f.getName();
        } catch (Exception e) {
            toast("读图片失败：" + e.getMessage());
            return null;
        }
    }

    private void insertImageAtCursor(String name) {
        ImageSpan span = makeImageSpan(name);
        if (span == null) return;
        Editable ed = etBody.getText();
        int pos = etBody.getSelectionStart();
        if (pos < 0 || pos > ed.length()) pos = ed.length();
        // 单独占一行：保证图片不乱插在行中
        if (pos > 0 && ed.charAt(pos - 1) != '\n') {
            ed.insert(pos, "\n");
            pos++;
        }
        ed.insert(pos, "\uFFFC");
        ed.setSpan(span, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (pos + 1 >= ed.length() || ed.charAt(pos + 1) != '\n') {
            ed.insert(pos + 1, "\n");
        }
        sessionNames.add(name);
        etBody.setSelection(pos + 2 <= ed.length() ? pos + 2 : ed.length());
        dirty = true;
        tvState.setText("正在编辑…");
    }

    private void takeCamera() {
        try {
            camName = "c" + System.currentTimeMillis() + ".jpg";
            File f = new File(noteDir(), camName);
            Uri u = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            takePicture.launch(u);
        } catch (Exception e) {
            toast("打不开相机：" + e.getMessage());
        }
    }

    @Override
    public void onImageTap(ImageSpan span, int spanStart) {
        new AlertDialog.Builder(this)
                .setTitle("图片")
                .setItems(new String[]{"前移", "后移", "删除这张"}, (d, w) -> {
                    if (w == 0) moveImage(spanStart, -1);
                    else if (w == 1) moveImage(spanStart, 1);
                    else deleteImage(spanStart);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private ImageSpan imageSpanAt(Editable ed, int pos) {
        ImageSpan[] arr = ed.getSpans(pos, Math.min(ed.length(), pos + 1), ImageSpan.class);
        for (ImageSpan s : arr) if (ed.getSpanStart(s) == pos) return s;
        return null;
    }

    private void moveImage(int pos, int dir) {
        Editable ed = etBody.getText();
        ImageSpan cur = imageSpanAt(ed, pos);
        if (cur == null) return;
        List<Integer> ps = new ArrayList<>();
        for (ImageSpan s : ed.getSpans(0, ed.length(), ImageSpan.class)) ps.add(ed.getSpanStart(s));
        Collections.sort(ps);
        int idx = ps.indexOf(pos);
        int targetIdx = idx + dir;
        if (idx < 0 || targetIdx < 0 || targetIdx >= ps.size()) {
            toast(dir < 0 ? "已经在最前面了" : "已经在最后面了");
            return;
        }
        int p2 = ps.get(targetIdx);
        ImageSpan other = imageSpanAt(ed, p2);
        if (other == null) return;
        ed.removeSpan(cur);
        ed.removeSpan(other);
        ed.setSpan(cur, p2, p2 + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ed.setSpan(other, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        dirty = true;
        tvState.setText("正在编辑…");
    }

    private void deleteImage(int pos) {
        Editable ed = etBody.getText();
        ImageSpan cur = imageSpanAt(ed, pos);
        if (cur == null) return;
        ed.removeSpan(cur);
        if (pos < ed.length() && ed.charAt(pos) == '\uFFFC') ed.delete(pos, pos + 1);
        dirty = true;
        tvState.setText("正在编辑…");
    }
}
