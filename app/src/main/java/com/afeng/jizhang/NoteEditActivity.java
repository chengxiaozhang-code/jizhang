package com.afeng.jizhang;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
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
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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
 * 笔记编辑页（独立模块，只读写 notes.db 和私有目录 noteimgs / notefiles）
 * - 正文第一行自动当标题，光标直接写
 * - 工具栏：粗体/斜体/下划线/删除线/文字颜色/背景高亮/无序列表/有序列表/待办勾选/分割线
 * - 可插入：图片（相册多选或拍照）、录音、文件附件、位置、链接
 * - 点图片可：编辑（涂鸦/文字/裁剪/打码）、前移、后移、删除
 * - 标签：点顶栏「标签」填写，多个用空格或逗号隔开
 * - 自动保存：每 3 秒、暂停、返回、退出都会保存，不丢内容
 * 内容格式 v2：{"v":2,"text":"...","spans":[{t,s,e,c,v}],"imgs":[{n,p}]}
 * spans 里的 t：b/i/u/s/fg/bg 为格式，audio/file/loc/link 为附件或链接（v 存文件名/坐标/网址）
 */
public class NoteEditActivity extends AppCompatActivity implements NoteRichEdit.Callback {

    private static final int[] TEXT_COLORS = {0xFFD64545, 0xFFE67E22, 0xFF178A5B, 0xFF2F6FED, 0xFF8E44AD, 0xFF1B1F1D};
    private static final String[] TEXT_COLOR_NAMES = {"红", "橙", "绿", "蓝", "紫", "黑"};
    private static final int[] BG_COLORS = {0xFFFFF3A3, 0xFFC9F2DF, 0xFFCDE4FF, 0xFFFFD3E0};
    private static final String[] BG_COLOR_NAMES = {"黄", "绿", "蓝", "粉"};
    private static final int GRAY = 0xFF9AA5A0;
    private static final int LINK_BLUE = 0xFF2F6FED;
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
    private String tags = "";
    private int pinned = 0;

    // 内部剪贴板（图片/文件附件），配合长按剪切、复制与更多菜单里的粘贴
    private String clipKind = null; // "image" / "file"
    private String clipValue = null;
    private String clipLabel = null;

    // v3.8 微信式三态界面：初始空白 / 点击正文出工具栏 / 点加号展开添加菜单
    private View noteFormatBar;
    private View noteAddPanel;
    private View btnUndo;
    private View btnRedo;
    private final ArrayList<String> history = new ArrayList<>();
    private int historyIndex = -1;
    private final Runnable historyPushTask = () -> pushHistoryNow();

    // 语音输入（调用系统语音识别界面，结果插入正文）
    private final ActivityResultLauncher<Intent> voiceInputLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), res -> {
                if (res.getResultCode() == RESULT_OK && res.getData() != null) {
                    ArrayList<String> list = res.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    if (list != null && !list.isEmpty()) {
                        String text = list.get(0);
                        if (text != null && !text.trim().isEmpty()) {
                            insertTextAtCursor(text.trim());
                            toast("已插入语音文字");
                        }
                    }
                }
            });

    // 权限
    private Runnable pendingPerm;
    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), res -> {
                boolean ok = false;
                for (Boolean b : res.values()) {
                    if (b != null && b) ok = true;
                }
                Runnable r = pendingPerm;
                pendingPerm = null;
                if (ok) {
                    if (r != null) r.run();
                } else {
                    toast("未授权，这次先跳过（不影响继续编辑，需要时可在系统设置里开启）");
                }
            });

    // 录音
    private MediaRecorder recorder;
    private File recFile;
    private long recStartMs;
    private AlertDialog recDialog;
    private TextView recStatus;
    private Button recBtn;
    private MediaPlayer player;
    private String playingName;

    private final Runnable recTick = new Runnable() {
        @Override
        public void run() {
            if (recorder == null) return;
            long sec = (System.currentTimeMillis() - recStartMs) / 1000;
            if (recStatus != null) recStatus.setText(String.format(Locale.CHINA, "正在录音 %02d:%02d", sec / 60, sec % 60));
            handler.postDelayed(this, 500);
        }
    };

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

    private final ActivityResultLauncher<String> pickFile =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) attachFile(uri);
            });

    private final ActivityResultLauncher<Intent> editImage =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), res -> {
                if (res.getResultCode() == RESULT_OK) {
                    saveInternal(true);
                    String content = buildContent();
                    loadContent(content);
                    tvState.setText("图片已修改并保存");
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setContentView(R.layout.activity_note_edit);
        db = new NoteDbHelper(this);
        id = getIntent().getLongExtra("id", -1);
        etBody = findViewById(R.id.et_note_body);
        tvState = findViewById(R.id.tv_note_state);
        noteFormatBar = findViewById(R.id.note_format_bar);
        noteAddPanel = findViewById(R.id.note_add_panel);
        btnUndo = findViewById(R.id.btn_note_undo);
        btnRedo = findViewById(R.id.btn_note_redo);
        etBody.setCallback(this);
        etBody.setLineSpacing(0, 1.15f);

        etBody.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (loading) return;
                dirty = true;
                tvState.setText("正在编辑…");
                scheduleHistoryPush();
            }
        });

        // 初始状态：只有顶栏和空白正文，不显示工具栏/添加菜单/键盘
        final View root = findViewById(R.id.note_root);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        etBody.clearFocus();
        showInitialState();

        // 点击正文：显示格式工具栏（同时系统会弹出键盘）；已展开添加菜单时先收起
        etBody.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                if (noteAddPanel != null && noteAddPanel.getVisibility() == View.VISIBLE) hideAddPanel();
                showFormatBar();
                if (!etBody.hasFocus()) {
                    etBody.requestFocus();
                    etBody.postDelayed(this::showKeyboard, 80);
                }
            }
            return false;
        });
        etBody.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) showFormatBar();
        });

        // 文字选中后菜单里补一个「全选」
        etBody.setCustomSelectionActionModeCallback(new ActionMode.Callback2() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                menu.add(0, 1001, 0, "全选");
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() == 1001) {
                    etBody.selectAll();
                    mode.finish();
                    return true;
                }
                return false;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }
        });

        findViewById(R.id.btn_note_back).setOnClickListener(v -> exit());
        btnUndo.setOnClickListener(v -> undo());
        btnRedo.setOnClickListener(v -> redo());
        findViewById(R.id.btn_note_more).setOnClickListener(v -> showMoreMenu());

        // 底部格式工具栏
        findViewById(R.id.tb_b).setOnClickListener(v -> {
            toggleStyle(Typeface.BOLD);
            pushHistoryNow();
        });
        findViewById(R.id.tb_format).setOnClickListener(v -> showFormatMenu());
        findViewById(R.id.tb_ol).setOnClickListener(v -> {
            toggleListPrefix("ol");
            pushHistoryNow();
        });
        findViewById(R.id.tb_ul).setOnClickListener(v -> {
            toggleListPrefix("ul");
            pushHistoryNow();
        });
        findViewById(R.id.tb_todo).setOnClickListener(v -> {
            toggleListPrefix("todo");
            pushHistoryNow();
        });
        findViewById(R.id.tb_hr).setOnClickListener(v -> {
            insertDivider();
            pushHistoryNow();
        });
        findViewById(R.id.tb_time).setOnClickListener(v -> insertTimeAtCursor());
        findViewById(R.id.tb_plus).setOnClickListener(v -> toggleAddPanel());

        // 添加菜单六个功能
        findViewById(R.id.ap_photo).setOnClickListener(v -> {
            hideAddPanel();
            pickImages.launch("image/*");
        });
        findViewById(R.id.ap_camera).setOnClickListener(v -> {
            hideAddPanel();
            takeCamera();
        });
        findViewById(R.id.ap_location).setOnClickListener(v -> {
            hideAddPanel();
            onLocClick();
        });
        findViewById(R.id.ap_voice).setOnClickListener(v -> {
            hideAddPanel();
            startVoiceInput();
        });
        findViewById(R.id.ap_file).setOnClickListener(v -> {
            hideAddPanel();
            pickFile.launch("*/*");
        });
        findViewById(R.id.ap_audio).setOnClickListener(v -> {
            hideAddPanel();
            onAudioClick();
        });

        if (id >= 0) {
            NoteDbHelper.Note n = db.get(id);
            if (n != null) {
                tags = n.tags == null ? "" : n.tags;
                pinned = n.pinned;
                loadContent(n.content);
            }
        } else {
            etBody.setSelection(0);
        }
        dirty = false;
        tvState.setText("自动保存已开启");
        showInitialState();
        root.requestFocus();
        etBody.clearFocus();
        hideKeyboard();
        history.clear();
        historyIndex = -1;
        pushHistoryNow();
        updateUndoRedo();
        handler.postDelayed(autoSave, 3000);
    }

    // ---------- v3.8 微信式三态界面与撤销/重做 ----------

    private void showInitialState() {
        if (noteFormatBar != null) noteFormatBar.setVisibility(View.GONE);
        if (noteAddPanel != null) noteAddPanel.setVisibility(View.GONE);
    }

    private void showFormatBar() {
        if (noteFormatBar != null && noteFormatBar.getVisibility() != View.VISIBLE) {
            noteFormatBar.setVisibility(View.VISIBLE);
        }
    }

    private void hideFormatBar() {
        if (noteFormatBar != null) noteFormatBar.setVisibility(View.GONE);
    }

    private void toggleAddPanel() {
        if (noteAddPanel == null) return;
        if (noteAddPanel.getVisibility() == View.VISIBLE) {
            hideAddPanel();
        } else {
            showFormatBar();
            noteAddPanel.setVisibility(View.VISIBLE);
            etBody.requestFocus();
            showKeyboard();
            // 展开后保证光标位置可见，不被工具栏/面板遮住
            etBody.postDelayed(this::ensureCursorVisible, 120);
        }
    }

    private void hideAddPanel() {
        if (noteAddPanel != null) noteAddPanel.setVisibility(View.GONE);
    }

    private void ensureCursorVisible() {
        try {
            Editable ed = etBody.getText();
            if (ed == null) return;
            int sel = Math.max(0, Math.min(etBody.getSelectionEnd(), ed.length()));
            if (etBody.getLayout() != null) {
                int line = etBody.getLayout().getLineForOffset(sel);
                int top = etBody.getLayout().getLineTop(line);
                int bottom = etBody.getLayout().getLineBottom(line);
                Rect r = new Rect(0, top, etBody.getWidth(), bottom);
                etBody.requestRectangleOnScreen(r, true);
            }
        } catch (Exception ignored) {
        }
    }

    private void showKeyboard() {
        try {
            etBody.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etBody, InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) {
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(etBody.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    private void insertTimeAtCursor() {
        Editable ed = etBody.getText();
        if (ed == null) return;
        int pos = Math.max(0, Math.min(etBody.getSelectionStart(), ed.length()));
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
        String prefix = (pos > 0 && ed.charAt(pos - 1) != '\n') ? "\n" : "";
        ed.insert(pos, prefix + time);
        etBody.setSelection(pos + prefix.length() + time.length());
        dirty = true;
        tvState.setText("正在编辑…");
        pushHistoryNow();
    }

    private void insertTextAtCursor(String text) {
        if (text == null || text.isEmpty()) return;
        Editable ed = etBody.getText();
        if (ed == null) return;
        int pos = Math.max(0, Math.min(etBody.getSelectionStart(), ed.length()));
        if (pos > ed.length()) pos = ed.length();
        ed.insert(pos, text);
        etBody.setSelection(Math.min(pos + text.length(), ed.length()));
        dirty = true;
        tvState.setText("正在编辑…");
        pushHistoryNow();
    }

    private void startVoiceInput() {
        try {
            Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            it.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            it.putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话，识别后插入正文");
            voiceInputLauncher.launch(it);
        } catch (Exception e) {
            toast("手机没有语音识别服务，可以改用「录音」");
        }
    }

    private void scheduleHistoryPush() {
        handler.removeCallbacks(historyPushTask);
        handler.postDelayed(historyPushTask, 600);
    }

    private void pushHistoryNow() {
        if (loading) return;
        try {
            String cur = buildContent();
            if (historyIndex >= 0 && historyIndex < history.size() && cur.equals(history.get(historyIndex))) {
                updateUndoRedo();
                return;
            }
            while (history.size() > historyIndex + 1) history.remove(history.size() - 1);
            history.add(cur);
            if (history.size() > 60) history.remove(0);
            historyIndex = history.size() - 1;
            updateUndoRedo();
        } catch (Exception ignored) {
        }
    }

    private void undo() {
        handler.removeCallbacks(historyPushTask);
        if (historyIndex <= 0) {
            toast("没有可撤销的操作了");
            return;
        }
        historyIndex--;
        applyHistory();
        toast("已撤销");
    }

    private void redo() {
        handler.removeCallbacks(historyPushTask);
        if (historyIndex >= history.size() - 1) {
            toast("没有可重做的操作了");
            return;
        }
        historyIndex++;
        applyHistory();
        toast("已重做");
    }

    private void applyHistory() {
        if (historyIndex < 0 || historyIndex >= history.size()) return;
        String snapshot = history.get(historyIndex);
        loading = true;
        try {
            String t = snapshot == null ? "" : snapshot.trim();
            if (t.startsWith("{")) loadV2(new JSONObject(t));
            else if (t.startsWith("[")) loadV1(new JSONArray(t));
            else etBody.setText(t);
        } catch (Exception ignored) {
        }
        loading = false;
        dirty = true;
        etBody.setSelection(etBody.getText() == null ? 0 : etBody.getText().length());
        tvState.setText("正在编辑…");
        updateUndoRedo();
    }

    private void updateUndoRedo() {
        boolean canUndo = historyIndex > 0;
        boolean canRedo = historyIndex >= 0 && historyIndex < history.size() - 1;
        if (btnUndo != null) {
            btnUndo.setEnabled(canUndo);
            btnUndo.setAlpha(canUndo ? 1f : 0.3f);
        }
        if (btnRedo != null) {
            btnRedo.setEnabled(canRedo);
            btnRedo.setAlpha(canRedo ? 1f : 0.3f);
        }
    }

    private void showFormatMenu() {
        String[] items = {"斜体", "下划线", "删除线", "文字颜色", "背景高亮", "插入链接"};
        new AlertDialog.Builder(this)
                .setTitle("文字格式")
                .setItems(items, (d, which) -> {
                    if (which == 0) toggleStyle(Typeface.ITALIC);
                    else if (which == 1) toggleSimpleSpan(true);
                    else if (which == 2) toggleSimpleSpan(false);
                    else if (which == 3) pickTextColor();
                    else if (which == 4) pickBgColor();
                    else showLinkDialog();
                    handler.postDelayed(this::pushHistoryNow, 300);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showMoreMenu() {
        String pinLabel = pinned == 1 ? "取消置顶" : "置顶";
        final List<String> items = new ArrayList<>();
        items.add("标签");
        items.add(pinLabel);
        if (clipKind != null) items.add("粘贴");
        items.add("复制全文");
        items.add("删除这篇笔记");
        new AlertDialog.Builder(this)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    String action = items.get(which);
                    if ("标签".equals(action)) {
                        editTags();
                    } else if ("置顶".equals(action) || "取消置顶".equals(action)) {
                        if (id < 0) {
                            if (isEmptyDoc()) {
                                toast("先写点内容再置顶");
                                return;
                            }
                            if (!saveInternal(false)) return;
                        }
                        pinned = pinned == 1 ? 0 : 1;
                        db.setPinned(id, pinned);
                        toast(pinned == 1 ? "已置顶" : "已取消置顶");
                    } else if ("粘贴".equals(action)) {
                        pasteClip();
                    } else if ("复制全文".equals(action)) {
                        CharSequence cs = etBody.getText();
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("note", cs == null ? "" : cs.toString()));
                        toast("已复制全文");
                    } else {
                        confirmDeleteNote();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDeleteNote() {
        new AlertDialog.Builder(this)
                .setTitle("删除这篇笔记？")
                .setMessage("删除后无法恢复。")
                .setPositiveButton("删除", (d, w) -> {
                    try {
                        Editable ed = etBody.getText();
                        if (ed != null) {
                            for (ImageSpan is : ed.getSpans(0, ed.length(), ImageSpan.class)) {
                                String name = is.getSource();
                                if (name != null && !name.isEmpty()) //noinspection ResultOfMethodCallIgnored
                                    new File(noteDir(), name).delete();
                            }
                            for (NoteRichEdit.ItemSpan it : ed.getSpans(0, ed.length(), NoteRichEdit.ItemSpan.class)) {
                                if ("audio".equals(it.kind) || "file".equals(it.kind)) {
                                    if (it.value != null && !it.value.isEmpty()) //noinspection ResultOfMethodCallIgnored
                                        new File(filesDirNote(), it.value).delete();
                                }
                            }
                        }
                        if (id >= 0) db.delete(id);
                    } catch (Exception ignored) {
                    }
                    closing = true;
                    toast("笔记已删除");
                    finish();
                })
                .setNegativeButton("取消", null)
                .show();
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

    private File filesDirNote() {
        File dir = new File(getFilesDir(), "notefiles");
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
        return makeImageSpan(name, true);
    }

    private NoteImageSpan makeImageSpan(String name, boolean big) {
        File f = new File(noteDir(), name);
        if (!f.exists()) return null;
        Bitmap bm = decodeSampled(f, 1080);
        if (bm == null) return null;
        int maxW, maxH;
        if (big) {
            maxW = getResources().getDisplayMetrics().widthPixels - dp(64);
            maxH = dp(320);
        } else {
            maxW = dp(116);
            maxH = dp(116);
        }
        int w = bm.getWidth(), h = bm.getHeight();
        if (w > maxW && w > 0) {
            h = (int) ((long) h * maxW / w);
            w = maxW;
        }
        if (h > maxH && h > 0) {
            w = (int) ((long) w * maxH / h);
            h = maxH;
        }
        BitmapDrawable d = new BitmapDrawable(getResources(), bm);
        d.setBounds(0, 0, Math.max(1, w), Math.max(1, h));
        return new NoteImageSpan(d, name, big);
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
            toast("笔记内容读取异常，已按纯文字打开");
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
                applySpanObj(ss, s.optString("t"), a, b, s.optInt("c", 0), s.optString("v", ""));
            }
        }
        JSONArray imgs = o.optJSONArray("imgs");
        if (imgs != null) {
            for (int i = 0; i < imgs.length(); i++) {
                JSONObject im = imgs.getJSONObject(i);
                int p = im.optInt("p", -1);
                if (p < 0 || p >= text.length()) continue;
                ImageSpan span = makeImageSpan(im.optString("n"), im.optBoolean("big", true));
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

    private void applySpanObj(Spannable sp, String t, int s, int e, int color, String v) {
        if ("b".equals(t)) sp.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("i".equals(t)) sp.setSpan(new StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("u".equals(t)) sp.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("s".equals(t)) sp.setSpan(new StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("fg".equals(t)) sp.setSpan(new ForegroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("bg".equals(t)) sp.setSpan(new BackgroundColorSpan(color), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("hr".equals(t)) sp.setSpan(new NoteRichEdit.DividerSpan(getResources().getDisplayMetrics().density), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if ("audio".equals(t) || "file".equals(t) || "loc".equals(t) || "link".equals(t)) {
            if (!v.isEmpty()) sp.setSpan(new NoteRichEdit.ItemSpan(t, v), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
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
                    if ((s.getStyle() & Typeface.BOLD) != 0) spans.put(spanObj("b", a, b, 0, null));
                    if ((s.getStyle() & Typeface.ITALIC) != 0) spans.put(spanObj("i", a, b, 0, null));
                }
                for (UnderlineSpan s : ed.getSpans(0, ed.length(), UnderlineSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s)) spans.put(spanObj("u", ed.getSpanStart(s), ed.getSpanEnd(s), 0, null));
                }
                for (StrikethroughSpan s : ed.getSpans(0, ed.length(), StrikethroughSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s)) spans.put(spanObj("s", ed.getSpanStart(s), ed.getSpanEnd(s), 0, null));
                }
                for (ForegroundColorSpan s : ed.getSpans(0, ed.length(), ForegroundColorSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s))
                        spans.put(spanObj("fg", ed.getSpanStart(s), ed.getSpanEnd(s), s.getForegroundColor(), null));
                }
                for (BackgroundColorSpan s : ed.getSpans(0, ed.length(), BackgroundColorSpan.class)) {
                    if (ed.getSpanEnd(s) > ed.getSpanStart(s))
                        spans.put(spanObj("bg", ed.getSpanStart(s), ed.getSpanEnd(s), s.getBackgroundColor(), null));
                }
                for (NoteRichEdit.ItemSpan s : ed.getSpans(0, ed.length(), NoteRichEdit.ItemSpan.class)) {
                    int a = ed.getSpanStart(s), b = ed.getSpanEnd(s);
                    if (b > a) spans.put(spanObj(s.kind, a, b, 0, s.value));
                }
                for (NoteRichEdit.DividerSpan s : ed.getSpans(0, ed.length(), NoteRichEdit.DividerSpan.class)) {
                    int a = ed.getSpanStart(s), b = ed.getSpanEnd(s);
                    if (b > a) spans.put(spanObj("hr", a, b, 0, null));
                }
                for (ImageSpan s : ed.getSpans(0, ed.length(), ImageSpan.class)) {
                    int a = ed.getSpanStart(s);
                    if (a >= 0 && a < ed.length() && ed.charAt(a) == '\uFFFC') {
                        JSONObject o = new JSONObject();
                        o.put("n", s.getSource() == null ? "" : s.getSource());
                        o.put("p", a);
                        o.put("big", !(s instanceof NoteImageSpan) || ((NoteImageSpan) s).big);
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

    private JSONObject spanObj(String t, int s, int e, int c, String v) throws Exception {
        JSONObject o = new JSONObject();
        o.put("t", t);
        o.put("s", s);
        o.put("e", e);
        if (c != 0) o.put("c", c);
        if (v != null) o.put("v", v);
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
            db.setTags(id, tags == null ? "" : tags);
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
        if (noteAddPanel != null && noteAddPanel.getVisibility() == View.VISIBLE) {
            hideAddPanel();
            return;
        }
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
        handler.removeCallbacks(recTick);
        if (recorder != null) {
            try {
                recorder.stop();
            } catch (Exception ignored) {
            }
            releaseRecorder();
            if (recFile != null) {
                //noinspection ResultOfMethodCallIgnored
                recFile.delete();
                recFile = null;
            }
        }
        stopPlayer();
        if (!closing && dirty) saveInternal(true);
        db.close();
        super.onDestroy();
    }

    // ---------- 权限（每种权限只自动弹一次；拒绝了也不影响编辑） ----------

    private void ensurePerms(String[] perms, String prefKey, Runnable action) {
        for (String p : perms) {
            if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) {
                action.run();
                return;
            }
        }
        SharedPreferences sp = getSharedPreferences("note_prefs", MODE_PRIVATE);
        if (!sp.getBoolean(prefKey, false)) {
            sp.edit().putBoolean(prefKey, true).apply();
            pendingPerm = action;
            permLauncher.launch(perms);
        } else {
            toast("之前没给这项权限，这次不弹窗；可在系统设置里开启。现在仍可继续编辑");
        }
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
        if (ed == null) return;
        int pos = Math.max(0, Math.min(etBody.getSelectionStart(), ed.length()));
        if (pos < 0) pos = ed.length();
        String prefix = (pos > 0 && ed.charAt(pos - 1) != '\n') ? "\n" : "";
        String marker = "\u200B";
        String s = prefix + marker + "\n";
        ed.insert(pos, s);
        int mStart = pos + prefix.length();
        ed.setSpan(new NoteRichEdit.DividerSpan(getResources().getDisplayMetrics().density),
                mStart, mStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        etBody.setSelection(Math.min(mStart + 2, ed.length()));
        dirty = true;
        tvState.setText("正在编辑…");
        pushHistoryNow();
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

    // ---------- 附件 / 链接：插入与点击 ----------

    /** 在光标处另起一行插入一个带标记的文字块（录音/文件/位置/链接）。 */
    private int[] insertItem(String kind, String value, String label) {
        Editable ed = etBody.getText();
        int pos = etBody.getSelectionStart();
        if (pos < 0 || pos > ed.length()) pos = ed.length();
        String prefix = (pos > 0 && ed.charAt(pos - 1) != '\n') ? "\n" : "";
        int start = pos + prefix.length();
        ed.insert(pos, prefix + label + "\n");
        int end = start + label.length();
        ed.setSpan(new NoteRichEdit.ItemSpan(kind, value), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if ("link".equals(kind)) {
            ed.setSpan(new ForegroundColorSpan(LINK_BLUE), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ed.setSpan(new UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int sel = Math.min(end + 1, ed.length());
        etBody.setSelection(sel);
        dirty = true;
        tvState.setText("正在编辑…");
        return new int[]{start, end};
    }

    @Override
    public void onItemTap(NoteRichEdit.ItemSpan span) {
        if (span == null) return;
        if ("audio".equals(span.kind)) togglePlay(span.value);
        else if ("file".equals(span.kind)) openFile(span.value);
        else if ("loc".equals(span.kind)) showLocationMenu(span.value);
        else if ("link".equals(span.kind)) openLink(span.value);
    }

    // ----- 录音 -----

    private void onAudioClick() {
        ensurePerms(new String[]{Manifest.permission.RECORD_AUDIO}, "asked_record", this::showRecordDialog);
    }

    private void showRecordDialog() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (10 * d), (int) (20 * d), 0);
        recStatus = new TextView(this);
        recStatus.setText("点下面按钮开始录音，再点一次停止并插入");
        recStatus.setTextColor(getColor(R.color.text_main));
        recStatus.setTextSize(15);
        box.addView(recStatus);
        recBtn = new Button(this);
        recBtn.setText("开始录音");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (12 * d);
        recBtn.setLayoutParams(lp);
        recBtn.setOnClickListener(v -> {
            if (recorder == null) startRecord();
            else stopRecordInternal(true);
        });
        box.addView(recBtn);
        recDialog = new AlertDialog.Builder(this)
                .setTitle("录音")
                .setView(box)
                .setNegativeButton("关闭", (dlg, w) -> {
                    if (recorder != null) stopRecordInternal(false);
                })
                .setOnCancelListener(dlg -> {
                    if (recorder != null) stopRecordInternal(false);
                })
                .create();
        recDialog.show();
    }

    private void startRecord() {
        try {
            recFile = new File(filesDirNote(), "a" + System.currentTimeMillis() + ".m4a");
            if (Build.VERSION.SDK_INT >= 31) recorder = new MediaRecorder(this);
            else recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(recFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recStartMs = System.currentTimeMillis();
            if (recBtn != null) recBtn.setText("停止并插入");
            handler.post(recTick);
        } catch (Exception e) {
            releaseRecorder();
            if (recFile != null) {
                //noinspection ResultOfMethodCallIgnored
                recFile.delete();
                recFile = null;
            }
            if (recStatus != null) recStatus.setText("录音启动失败，可直接关闭");
            toast("录音启动失败：" + e.getMessage());
        }
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try {
                recorder.reset();
            } catch (Exception ignored) {
            }
            try {
                recorder.release();
            } catch (Exception ignored) {
            }
            recorder = null;
        }
    }

    private void stopRecordInternal(boolean keep) {
        handler.removeCallbacks(recTick);
        if (recorder == null) return;
        long dur = System.currentTimeMillis() - recStartMs;
        File f = recFile;
        boolean ok = true;
        try {
            recorder.stop();
        } catch (Exception e) {
            ok = false;
        }
        releaseRecorder();
        recFile = null;
        if (recBtn != null) recBtn.setText("开始录音");
        if (!ok || f == null || !f.exists() || f.length() <= 0) {
            if (f != null) //noinspection ResultOfMethodCallIgnored
                f.delete();
            if (recStatus != null) recStatus.setText("录音没成功（时间太短？），可以再试");
            toast("录音失败，可以再试一次");
            return;
        }
        if (!keep) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (recStatus != null) recStatus.setText("已取消，没有插入");
            return;
        }
        int sec = (int) Math.max(1, dur / 1000);
        String label = "🎤 录音 " + String.format(Locale.CHINA, "%02d:%02d", sec / 60, sec % 60) + "（点击播放）";
        if (recDialog != null) recDialog.dismiss();
        insertItem("audio", f.getName(), label);
        toast("录音已插入");
    }

    private void togglePlay(String name) {
        if (playingName != null && playingName.equals(name) && player != null) {
            stopPlayer();
            toast("已停止播放");
            return;
        }
        stopPlayer();
        File f = new File(filesDirNote(), name);
        if (!f.exists()) {
            toast("录音文件不存在");
            return;
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(f.getAbsolutePath());
            mp.prepare();
            mp.start();
            player = mp;
            playingName = name;
            toast("正在播放录音（再点一下停止）");
            mp.setOnCompletionListener(p -> {
                stopPlayer();
                toast("录音播放完毕");
            });
        } catch (Exception e) {
            stopPlayer();
            toast("播放失败：" + e.getMessage());
        }
    }

    private void stopPlayer() {
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
            }
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        playingName = null;
    }

    // ----- 文件附件 -----

    private static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.CHINA, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.CHINA, "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    private void attachFile(Uri uri) {
        try {
            String disp = "文件";
            long size = -1;
            Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                if (c.moveToFirst()) {
                    int di = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (di >= 0) disp = c.getString(di);
                    int si = c.getColumnIndex(OpenableColumns.SIZE);
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
                }
                c.close();
            }
            if (disp == null || disp.isEmpty()) disp = "文件";
            String ext = "";
            String mime = getContentResolver().getType(uri);
            if (mime != null) {
                String e = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
                if (e != null) ext = "." + e;
            }
            String stored = "f" + System.currentTimeMillis() + ext;
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                toast("读不到这个文件");
                return;
            }
            File out = new File(filesDirNote(), stored);
            FileOutputStream fo = new FileOutputStream(out);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            in.close();
            fo.close();
            if (size < 0) size = out.length();
            String label = "📎 " + disp + "（" + fmtSize(size) + "，点击打开）";
            insertItem("file", stored, label);
            toast("已插入文件：" + disp);
        } catch (Exception e) {
            toast("添加文件失败：" + e.getMessage());
        }
    }

    private void openFile(String stored) {
        File f = new File(filesDirNote(), stored);
        if (!f.exists()) {
            toast("文件不存在");
            return;
        }
        try {
            Uri u = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            String mime = getContentResolver().getType(u);
            if (mime == null || mime.isEmpty()) {
                String n = f.getName();
                int i = n.lastIndexOf('.');
                String ext = i >= 0 ? n.substring(i + 1).toLowerCase(Locale.US) : "";
                mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            }
            if (mime == null) mime = "*/*";
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setDataAndType(u, mime);
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(it);
        } catch (Exception e) {
            toast("没有能打开这类文件的应用");
        }
    }

    // ----- 位置 -----

    private void onLocClick() {
        ensurePerms(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                "asked_loc", this::insertLocation);
    }

    private void insertLocation() {
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            Location best = null;
            if (lm != null) {
                for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                    try {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                    } catch (SecurityException ignored) {
                    } catch (Exception ignored) {
                    }
                }
            }
            if (best == null) {
                toast("暂时取不到位置（室内或没开定位可能取不到），稍后再试；仍可继续编辑");
                return;
            }
            String coord = String.format(Locale.US, "%.6f,%.6f", best.getLatitude(), best.getLongitude());
            insertItem("loc", coord, "📍 位置：" + coord + "（点击查看）");
            toast("已插入位置");
        } catch (Exception e) {
            toast("获取位置失败：" + e.getMessage());
        }
    }

    private void showLocationMenu(final String coord) {
        new AlertDialog.Builder(this)
                .setTitle("位置 " + coord)
                .setItems(new String[]{"打开地图查看", "复制坐标"}, (d, w) -> {
                    if (w == 0) {
                        try {
                            Uri u = Uri.parse("geo:" + coord + "?q=" + coord + "(" + Uri.encode("笔记位置") + ")");
                            startActivity(new Intent(Intent.ACTION_VIEW, u));
                        } catch (Exception e) {
                            toast("手机里没有地图应用，可以点「复制坐标」");
                        }
                    } else {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("loc", coord));
                        toast("已复制坐标");
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    // ----- 链接 -----

    private void showLinkDialog() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);
        final EditText etText = new EditText(this);
        etText.setHint("显示文字（可不填；选中文字时直接变成选中文字）");
        final EditText etUrl = new EditText(this);
        etUrl.setHint("网址，例如 https://www.dji.com");
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(etText);
        box.addView(etUrl);
        new AlertDialog.Builder(this)
                .setTitle("插入链接")
                .setView(box)
                .setPositiveButton("插入", (dlg, w) -> {
                    String url = etUrl.getText().toString().trim();
                    if (url.isEmpty()) {
                        toast("网址不能为空");
                        return;
                    }
                    if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
                    String label = etText.getText().toString().trim();
                    insertLink(label, url);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void insertLink(String label, String url) {
        Editable ed = etBody.getText();
        int s = etBody.getSelectionStart(), e = etBody.getSelectionEnd();
        if (s < 0) s = ed.length();
        if (e < 0) e = s;
        if (s > e) { int t = s; s = e; e = t; }
        if (e > s) {
            String sel = ed.subSequence(s, e).toString().trim();
            if (!sel.isEmpty()) label = sel;
            // 选中的文字直接作为链接文字，不再重复插入
            if (label.equals(sel) && !label.isEmpty()) {
                ed.setSpan(new NoteRichEdit.ItemSpan("link", url), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ed.setSpan(new ForegroundColorSpan(LINK_BLUE), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ed.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                etBody.setSelection(e);
                dirty = true;
                tvState.setText("正在编辑…");
                return;
            }
        }
        if (label == null || label.trim().isEmpty()) label = url;
        label = label.trim();
        insertItem("link", url, label);
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("没有可用的浏览器打开这个链接");
        }
    }

    // ---------- 标签 ----------

    private void editTags() {
        float d = getResources().getDisplayMetrics().density;
        EditText et = new EditText(this);
        et.setHint("多个标签用空格或逗号隔开，例如：客户 待回访");
        et.setText(tags == null ? "" : tags.replace(",", " "));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);
        box.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("笔记标签")
                .setView(box)
                .setPositiveButton("保存", (dlg, w) -> {
                    String raw = et.getText().toString().trim();
                    String[] parts = raw.split("[,，;；\\s]+");
                    StringBuilder sb = new StringBuilder();
                    for (String p : parts) {
                        p = p.trim();
                        if (p.isEmpty()) continue;
                        if (sb.length() > 0) sb.append(',');
                        sb.append(p);
                    }
                    tags = sb.toString();
                    dirty = true;
                    if (id >= 0) {
                        db.setTags(id, tags);
                        toast("标签已保存");
                    } else {
                        toast("标签已记下，保存笔记时一起保存");
                    }
                    tvState.setText("正在编辑…");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 图片：插入 / 点按菜单（编辑 / 前移 / 后移 / 删除） ----------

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
                .setItems(new String[]{"编辑图片（涂鸦/文字/裁剪/打码）", "前移", "后移", "删除这张"}, (d, w) -> {
                    if (w == 0) {
                        String name = span.getSource();
                        if (name == null || name.isEmpty() || !new File(noteDir(), name).exists()) {
                            toast("图片文件不存在");
                            return;
                        }
                        Intent it = new Intent(this, NoteImageEditActivity.class);
                        it.putExtra("name", name);
                        editImage.launch(it);
                    } else if (w == 1) {
                        moveImage(spanStart, -1);
                    } else if (w == 2) {
                        moveImage(spanStart, 1);
                    } else {
                        deleteImage(spanStart);
                    }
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

    // ---------- 长按菜单：图片 / 文件附件（剪切、复制、大图小图、删除） ----------

    @Override
    public void onAttachmentLongPress(ImageSpan span, int spanStart) {
        if (span == null) return;
        final String name = span.getSource();
        if (name == null || name.isEmpty()) return;
        final boolean isBig = !(span instanceof NoteImageSpan) || ((NoteImageSpan) span).big;
        String[] items = {"剪切", "复制", "小图模式", "大图模式", "删除"};
        new AlertDialog.Builder(this)
                .setTitle("图片")
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        clipKind = "image";
                        clipValue = name;
                        clipLabel = name;
                        deleteImage(spanStart);
                        pushHistoryNow();
                        toast("已剪切图片，可在右上角「⋮」→「粘贴」");
                    } else if (w == 1) {
                        clipKind = "image";
                        clipValue = name;
                        clipLabel = name;
                        toast("已复制图片，可在右上角「⋮」→「粘贴」");
                    } else if (w == 2) {
                        toggleImageSize(spanStart, false);
                    } else if (w == 3) {
                        toggleImageSize(spanStart, true);
                    } else {
                        deleteImage(spanStart);
                        pushHistoryNow();
                        toast("已删除图片");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void toggleImageSize(int pos, boolean big) {
        Editable ed = etBody.getText();
        ImageSpan cur = imageSpanAt(ed, pos);
        if (cur == null) return;
        String name = cur.getSource();
        if (name == null || name.isEmpty()) return;
        NoteImageSpan ns = makeImageSpan(name, big);
        if (ns == null) return;
        ed.removeSpan(cur);
        if (pos < ed.length() && ed.charAt(pos) == '\uFFFC') {
            ed.setSpan(ns, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            return;
        }
        dirty = true;
        tvState.setText("正在编辑…");
        pushHistoryNow();
        toast(big ? "已切换大图模式" : "已切换小图模式");
    }

    @Override
    public void onItemLongPress(NoteRichEdit.ItemSpan span) {
        if (span == null) return;
        final Editable ed = etBody.getText();
        if (ed == null) return;
        final int a = ed.getSpanStart(span), b = ed.getSpanEnd(span);
        if (a < 0 || b <= a) return;
        final String label = ed.subSequence(a, b).toString();
        if ("file".equals(span.kind)) {
            String[] items = {"剪切", "复制", "大图模式", "删除"};
            new AlertDialog.Builder(this)
                    .setTitle("文件")
                    .setItems(items, (d, w) -> {
                        if (w == 0) {
                            clipKind = "file";
                            clipValue = span.value;
                            clipLabel = label;
                            removeItemSpan(span);
                            toast("已剪切文件，可在右上角「⋮」→「粘贴」");
                        } else if (w == 1) {
                            clipKind = "file";
                            clipValue = span.value;
                            clipLabel = label;
                            toast("已复制文件，可在右上角「⋮」→「粘贴」");
                        } else if (w == 2) {
                            openFile(span.value);
                        } else {
                            removeItemSpan(span);
                            toast("已删除文件");
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } else if ("audio".equals(span.kind)) {
            String[] items = {"剪切", "复制", "删除"};
            new AlertDialog.Builder(this)
                    .setTitle("录音")
                    .setItems(items, (d, w) -> {
                        if (w == 0) {
                            clipKind = "audio";
                            clipValue = span.value;
                            clipLabel = label;
                            removeItemSpan(span);
                            toast("已剪切录音，可在右上角「⋮」→「粘贴」");
                        } else if (w == 1) {
                            clipKind = "audio";
                            clipValue = span.value;
                            clipLabel = label;
                            toast("已复制录音，可在右上角「⋮」→「粘贴」");
                        } else {
                            removeItemSpan(span);
                            toast("已删除录音");
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } else if ("loc".equals(span.kind)) {
            new AlertDialog.Builder(this)
                    .setItems(new String[]{"复制坐标", "删除"}, (d, w) -> {
                        if (w == 0) {
                            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("loc", span.value));
                            toast("已复制坐标");
                        } else {
                            removeItemSpan(span);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } else if ("link".equals(span.kind)) {
            new AlertDialog.Builder(this)
                    .setItems(new String[]{"复制链接", "删除"}, (d, w) -> {
                        if (w == 0) {
                            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("link", span.value));
                            toast("已复制链接");
                        } else {
                            removeItemSpan(span);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        }
    }

    private void removeItemSpan(NoteRichEdit.ItemSpan span) {
        Editable ed = etBody.getText();
        if (ed == null) return;
        int a = ed.getSpanStart(span), b = ed.getSpanEnd(span);
        if (a < 0 || b <= a) return;
        if (b < ed.length() && ed.charAt(b) == '\n') b++;
        else if (a > 0 && ed.charAt(a - 1) == '\n') a--;
        ed.removeSpan(span);
        ed.delete(a, b);
        dirty = true;
        tvState.setText("正在编辑…");
        pushHistoryNow();
    }

    private void pasteClip() {
        if (clipKind == null || clipValue == null) {
            toast("剪贴板里没有内容");
            return;
        }
        if ("image".equals(clipKind)) {
            insertImageAtCursor(clipValue);
            pushHistoryNow();
            toast("已粘贴图片");
        } else if ("file".equals(clipKind) || "audio".equals(clipKind)) {
            String label = clipLabel == null || clipLabel.isEmpty()
                    ? ("file".equals(clipKind) ? "📎 文件（点击打开）" : "🎤 录音（点击播放）")
                    : clipLabel;
            insertItem(clipKind, clipValue, label);
            pushHistoryNow();
            toast("已粘贴" + ("file".equals(clipKind) ? "文件" : "录音"));
        }
    }
}