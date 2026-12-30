package com.afeng.jizhang;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class MainActivity extends AppCompatActivity implements EntryAdapter.Listener {

    private DbHelper db;
    private final List<Entry> data = new ArrayList<>();
    private EntryAdapter adapter;
    private TextView tvMonth;
    private TextView tvIn;
    private TextView tvOut;
    private TextView tvBalance;
    private Button btnTodo;
    private Button btnMonth;
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);

    private String keyword = "";
    private String filterMonth = null;

    private ActivityResultLauncher<String> pickPhoto;
    private ActivityResultLauncher<String> pickBackup;
    private ActivityResultLauncher<String> pickImport;
    private final List<String> dlgPhotos = new ArrayList<>();
    private List<String> dlgOrigPhotos = new ArrayList<>();
    private LinearLayout dlgPhotoBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        db = new DbHelper(this);
        tvMonth = findViewById(R.id.tv_month);
        tvIn = findViewById(R.id.tv_in);
        tvOut = findViewById(R.id.tv_out);
        tvBalance = findViewById(R.id.tv_balance);
        RecyclerView rv = findViewById(R.id.rv_list);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new EntryAdapter(data, this);
        rv.setAdapter(adapter);
        findViewById(R.id.btn_add).setOnClickListener(v -> showEntryDialog(null));
        findViewById(R.id.btn_export).setOnClickListener(v -> showExportMenu());
        findViewById(R.id.btn_profit).setOnClickListener(v ->
                startActivity(new Intent(this, ProfitActivity.class)));
        btnTodo = findViewById(R.id.btn_todo);
        btnTodo.setOnClickListener(v -> startActivity(new Intent(this, TodoActivity.class)));
        findViewById(R.id.btn_backup).setOnClickListener(v -> backupData());
        findViewById(R.id.btn_restore).setOnClickListener(v -> pickBackup.launch("*/*"));
        findViewById(R.id.btn_import).setOnClickListener(v -> pickImport.launch("*/*"));
        findViewById(R.id.btn_notes).setOnClickListener(v ->
                startActivity(new Intent(this, NotesActivity.class)));

        EditText etSearch = findViewById(R.id.et_search);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                keyword = s.toString().trim();
                reload();
            }
        });
        btnMonth = findViewById(R.id.btn_month);
        btnMonth.setOnClickListener(v -> pickMonth());

        pickPhoto = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) onPhotoPicked(uri);
        });
        pickBackup = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) restoreBackup(uri);
        });
        pickImport = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) importExcel(uri);
        });
        reload();
        try {
            // Firebase 使用统计：记录一次首页打开（不收集账目内容）
            com.google.firebase.analytics.FirebaseAnalytics fa =
                    com.google.firebase.analytics.FirebaseAnalytics.getInstance(this);
            Bundle fb = new Bundle();
            fb.putString("app_version", "3.17");
            fa.logEvent("app_open", fb);
            com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().log("MainActivity opened, v3.17");
        } catch (Exception ignored) {
        }
        checkUpdate();
    }

    // ---------- 检查更新（打开首页时后台查一次，有新版才弹提示；失败静默，不影响记账） ----------

    private void checkUpdate() {
        new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL("https://raw.githubusercontent.com/chengxiaozhang-code/jizhang/main/app/build.gradle");
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("User-Agent", "jizhang-android");
                conn.setRequestProperty("Cache-Control", "no-cache");
                if (conn.getResponseCode() != 200) return;
                InputStream in = conn.getInputStream();
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
                String text = bos.toString("UTF-8");
                java.util.regex.Matcher mc = java.util.regex.Pattern.compile("versionCode\\s+(\\d+)").matcher(text);
                java.util.regex.Matcher mn = java.util.regex.Pattern.compile("versionName\\s+\"([^\"]+)\"").matcher(text);
                if (!mc.find() || !mn.find()) return;
                final int remoteCode = Integer.parseInt(mc.group(1));
                final String remoteName = mn.group(1);
                int curCode;
                String curName;
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                    curCode = (int) pi.getLongVersionCode();
                    curName = pi.versionName;
                } else {
                    android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                    //noinspection deprecation
                    curCode = pi.versionCode;
                    curName = pi.versionName;
                }
                if (remoteCode <= curCode) return;
                final String cur = curName;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("发现新版本 v" + remoteName)
                            .setMessage("当前版本 v" + cur + "，最新版本 v" + remoteName + "。\n\n本次更新已准备好，点「立即更新」自动下载并安装，不用打开网页。")
                            .setPositiveButton("立即更新", (d, w) -> downloadAndInstallUpdate(remoteName))
                            .setNegativeButton("以后再说", null)
                            .show();
                });
            } catch (Exception ignored) {
                // 没网、被墙、超时等都静默，不打扰记账
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "update-check").start();
    }

    // ---------- 应用内更新：下载 APK 后直接拉起系统安装 ----------

    private volatile boolean updateCancel = false;
    private boolean updateDownloading = false;
    private File pendingApk = null;
    private AlertDialog updateDlg;
    private android.widget.ProgressBar updatePb;
    private TextView updatePctTv;

    private void downloadAndInstallUpdate(final String remoteName) {
        if (updateDownloading) return;
        updateDownloading = true;
        updateCancel = false;
        final File dir = new File(getCacheDir(), "update");
        if (!dir.exists()) dir.mkdirs();
        final File apk = new File(dir, "jizhang_update.apk");
        if (apk.exists()) apk.delete();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (getResources().getDisplayMetrics().density * 22);
        box.setPadding(pad, pad, pad, pad / 2);
        TextView tip = new TextView(this);
        tip.setText("正在下载新版本 v" + remoteName + "，下载完会自动弹出安装。");
        tip.setTextSize(15);
        box.addView(tip);
        updatePb = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        updatePb.setMax(100);
        updatePb.setProgress(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = pad / 2;
        box.addView(updatePb, lp);
        updatePctTv = new TextView(this);
        updatePctTv.setText("0%　已下载 0.0 MB");
        updatePctTv.setTextSize(13);
        updatePctTv.setPadding(0, pad / 4, 0, 0);
        box.addView(updatePctTv);

        updateDlg = new AlertDialog.Builder(this)
                .setTitle("正在更新")
                .setView(box)
                .setNegativeButton("取消", (d, w) -> updateCancel = true)
                .setCancelable(false)
                .create();
        updateDlg.show();

        new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            InputStream in = null;
            FileOutputStream out = null;
            try {
                java.net.URL url = new java.net.URL("https://github.com/chengxiaozhang-code/jizhang/releases/download/latest/jizhang.apk");
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "jizhang-android");
                conn.setRequestProperty("Accept", "application/octet-stream");
                int code = conn.getResponseCode();
                // GitHub 偶发 302 跳到对象存储，手动再跟几次
                int hops = 0;
                while ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && hops < 5) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null) break;
                    conn.disconnect();
                    conn = (java.net.HttpURLConnection) new java.net.URL(loc).openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setRequestProperty("User-Agent", "jizhang-android");
                    code = conn.getResponseCode();
                    hops++;
                }
                if (code != 200) throw new Exception("下载地址返回 " + code);
                long total = conn.getContentLengthLong();
                in = conn.getInputStream();
                out = new FileOutputStream(apk);
                byte[] buf = new byte[16384];
                long done = 0;
                int n;
                long lastUi = 0;
                while ((n = in.read(buf)) > 0) {
                    if (updateCancel) throw new Exception("已取消");
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUi > 120) {
                        lastUi = now;
                        final int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        final String mb = String.format(Locale.CHINA, "%.1f MB", done / 1048576.0)
                                + (total > 0 ? " / " + String.format(Locale.CHINA, "%.1f MB", total / 1048576.0) : "");
                        runOnUiThread(() -> {
                            if (updateDlg == null || !updateDlg.isShowing()) return;
                            if (pct >= 0) {
                                updatePb.setIndeterminate(false);
                                updatePb.setProgress(pct);
                                updatePctTv.setText(pct + "%　已下载 " + mb);
                            } else {
                                updatePb.setIndeterminate(true);
                                updatePctTv.setText("已下载 " + mb);
                            }
                        });
                    }
                }
                out.flush();
                out.close();
                out = null;
                in.close();
                in = null;
                if (apk.length() < 1024 * 1024) throw new Exception("安装包不完整");
                runOnUiThread(() -> {
                    updateDownloading = false;
                    if (updateDlg != null && updateDlg.isShowing()) updateDlg.dismiss();
                    toast("下载完成，正在打开安装");
                    installApk(apk);
                });
            } catch (final Exception ex) {
                if (out != null) try { out.close(); } catch (Exception ignored) {}
                if (in != null) try { in.close(); } catch (Exception ignored) {}
                if (apk.exists()) apk.delete();
                runOnUiThread(() -> {
                    updateDownloading = false;
                    if (updateDlg != null && updateDlg.isShowing()) updateDlg.dismiss();
                    toast(updateCancel ? "已取消更新" : ("更新失败：" + ex.getMessage()));
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "update-download").start();
    }

    private void installApk(final File apk) {
        if (android.os.Build.VERSION.SDK_INT >= 26
                && !getPackageManager().canRequestPackageInstalls()) {
            pendingApk = apk;
            new AlertDialog.Builder(this)
                    .setTitle("开启安装权限")
                    .setMessage("第一次自动更新，需要允许本应用安装安装包。点「去开启」后把「允许来自此来源的应用」打开，返回就会自动继续安装。")
                    .setPositiveButton("去开启", (d, w) -> {
                        try {
                            Intent it = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName()));
                            startActivity(it);
                        } catch (Exception ex) {
                            toast("打不开设置，请手动允许安装未知应用");
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apk);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setDataAndType(uri, "application/vnd.android.package-archive");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
        } catch (Exception ex) {
            toast("无法打开安装界面：" + ex.getMessage());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateTodoBadge();
        if (pendingApk != null && android.os.Build.VERSION.SDK_INT >= 26
                && getPackageManager().canRequestPackageInstalls()) {
            File apk = pendingApk;
            pendingApk = null;
            installApk(apk);
        }
    }

    private void updateTodoBadge() {
        TodoDbHelper tdb = new TodoDbHelper(this);
        int n = tdb.countUndone(sdf.format(new Date()));
        tdb.close();
        btnTodo.setText(n > 0 ? "今日待办（" + n + "件未完成）" : "今日待办");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private File invoiceDir() {
        File dir = new File(getFilesDir(), "invoices");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    // ---------- 多发票照片 ----------

    private void onPhotoPicked(Uri uri) {
        try {
            String mime = getContentResolver().getType(uri);
            String ext = "jpg";
            if (mime != null) {
                if (mime.contains("png")) ext = "png";
                else if (mime.contains("webp")) ext = "webp";
                else if (mime.contains("gif")) ext = "gif";
            }
            File f = new File(invoiceDir(),
                    System.currentTimeMillis() + "_" + (int) (Math.random() * 10000) + "." + ext);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                toast("读不到照片");
                return;
            }
            FileOutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            out.close();
            dlgPhotos.add(f.getName());
            refreshPhotoBox();
            toast("已添加第 " + dlgPhotos.size() + " 张，保存后生效");
        } catch (Exception ex) {
            toast("加照片失败：" + ex.getMessage());
        }
    }

    private Bitmap thumb(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= 128 || o.outHeight / (s * 2) >= 128) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
    }

    private void refreshPhotoBox() {
        if (dlgPhotoBox == null) return;
        dlgPhotoBox.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        for (final String name : new ArrayList<>(dlgPhotos)) {
            File f = new File(invoiceDir(), name);
            if (!f.exists()) continue;
            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (64 * d), (int) (64 * d));
            lp.setMarginEnd((int) (6 * d));
            iv.setLayoutParams(lp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setPadding((int) (2 * d), (int) (2 * d), (int) (2 * d), (int) (2 * d));
            iv.setBackgroundResource(R.drawable.bg_badge);
            iv.setImageBitmap(thumb(f));
            iv.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("发票图片")
                    .setPositiveButton("查看大图", (d2, w) -> viewPhoto(name))
                    .setNegativeButton("删除这张", (d2, w) -> {
                        dlgPhotos.remove(name);
                        if (!dlgOrigPhotos.contains(name)) deletePhoto(name);
                        refreshPhotoBox();
                    })
                    .setNeutralButton("取消", null)
                    .show());
            dlgPhotoBox.addView(iv);
        }
    }

    private void deletePhoto(String name) {
        if (name == null) return;
        //noinspection ResultOfMethodCallIgnored
        new File(invoiceDir(), name).delete();
    }

    private void viewPhoto(String name) {
        File f = new File(invoiceDir(), name);
        if (!f.exists()) {
            toast("照片文件不存在");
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

    private void cleanupTempPhotos() {
        for (String name : dlgPhotos) {
            if (!dlgOrigPhotos.contains(name)) deletePhoto(name);
        }
    }

    // ---------- 列表 / 搜索 / 月份 ----------

    private void reload() {
        List<Entry> all = db.queryAll();
        data.clear();
        for (Entry e : all) {
            if (filterMonth != null && !e.date.startsWith(filterMonth)) continue;
            if (!keyword.isEmpty() && !((e.content == null ? "" : e.content) + " " + (e.base == null ? "" : e.base)).contains(keyword)) continue;
            data.add(e);
        }
        adapter.notifyDataSetChanged();
        updateSummary(all);
    }

    /** 当前使用的老币→人民币汇率（优先取飞防核算里最近一次锁定的汇率，没有就按 3400）。 */
    private double rateLak() {
        try {
            String li = getSharedPreferences("profit", MODE_PRIVATE).getString("lastInput", null);
            if (li != null) {
                double r = new org.json.JSONObject(li).optDouble("rate", 0);
                if (r > 0) return r;
            }
        } catch (Exception ignored) {
        }
        return 3400;
    }

    private void updateSummary(List<Entry> all) {
        String month = new SimpleDateFormat("yyyy-MM", Locale.CHINA).format(new Date());
        double rate = rateLak();
        double in = 0, out = 0;
        int lakCnt = 0;
        for (Entry e : all) {
            if (e.date.startsWith(month)) {
                if (e.cur == 1) lakCnt++;
                double yuan = e.cur == 1 ? e.amount / rate : e.amount;
                if (e.type == 1) in += yuan;
                else out += yuan;
            }
        }
        String title = new SimpleDateFormat("yyyy年M月", Locale.CHINA).format(new Date()) + " · 结余";
        if (lakCnt > 0) {
            title += "（老币按 " + (rate == Math.rint(rate) ? String.valueOf((long) rate) : String.format(Locale.CHINA, "%.2f", rate)) + " 折元）";
        }
        tvMonth.setText(title);
        tvBalance.setText(String.format(Locale.CHINA, "%.2f", in - out));
        tvIn.setText(String.format(Locale.CHINA, "%.2f", in));
        tvOut.setText(String.format(Locale.CHINA, "%.2f", out));
    }

    private void pickMonth() {
        TreeSet<String> months = new TreeSet<>();
        for (Entry e : db.queryAll()) {
            if (e.date.length() >= 7) months.add(e.date.substring(0, 7));
        }
        final List<String> opts = new ArrayList<>();
        opts.add("全部月份");
        List<String> desc = new ArrayList<>(months);
        Collections.reverse(desc);
        opts.addAll(desc);
        new AlertDialog.Builder(this)
                .setTitle("按月份查看")
                .setItems(opts.toArray(new String[0]), (d, which) -> {
                    filterMonth = which == 0 ? null : opts.get(which);
                    btnMonth.setText(which == 0 ? "全部月份" : filterMonth);
                    reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 记一笔 / 修改 ----------

    private void showEntryDialog(final Entry old) {
        View view = getLayoutInflater().inflate(R.layout.dialog_entry, null);
        final Button btnDate = view.findViewById(R.id.btn_date);
        final RadioGroup rg = view.findViewById(R.id.rg_type);
        final RadioGroup rgCur = view.findViewById(R.id.rg_cur);
        final TextInputLayout tilAmount = view.findViewById(R.id.til_amount);
        final EditText etAmount = view.findViewById(R.id.et_amount);
        final EditText etContent = view.findViewById(R.id.et_content);
        final EditText etBase = view.findViewById(R.id.et_base);

        rgCur.setOnCheckedChangeListener((g, id) ->
                tilAmount.setHint(id == R.id.rb_cur_lak ? "金额（老币·基普）" : "金额（人民币·元）"));
        tilAmount.setHint("金额（人民币·元）");

        dlgPhotos.clear();
        if (old != null) dlgPhotos.addAll(old.photoList());
        dlgOrigPhotos = new ArrayList<>(dlgPhotos);
        dlgPhotoBox = view.findViewById(R.id.ll_photos);
        refreshPhotoBox();
        view.findViewById(R.id.btn_photo).setOnClickListener(v -> pickPhoto.launch("image/*"));

        final Calendar cal = Calendar.getInstance();
        if (old != null) {
            try {
                cal.setTime(sdf.parse(old.date));
            } catch (Exception ignored) {
            }
            rg.check(old.type == 1 ? R.id.rb_income : R.id.rb_expense);
            rgCur.check(old.cur == 1 ? R.id.rb_cur_lak : R.id.rb_cur_cny);
            tilAmount.setHint(old.cur == 1 ? "金额（老币·基普）" : "金额（人民币·元）");
            etAmount.setText(String.format(Locale.CHINA, "%.2f", old.amount));
            etContent.setText(old.content);
            etBase.setText(old.base == null ? "" : old.base);
        }
        btnDate.setText("日期：" + sdf.format(cal.getTime()));
        btnDate.setOnClickListener(v -> new DatePickerDialog(this,
                (dp, y, m, d) -> {
                    cal.set(y, m, d);
                    btnDate.setText("日期：" + sdf.format(cal.getTime()));
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show());

        AlertDialog ad = new AlertDialog.Builder(this)
                .setTitle(old == null ? "记一笔" : "修改记录")
                .setView(view)
                .setPositiveButton("保存", (dialog, which) -> {
                    String amountStr = etAmount.getText().toString().trim();
                    String content = etContent.getText().toString().trim();
                    if (TextUtils.isEmpty(amountStr) || TextUtils.isEmpty(content)) {
                        toast("金额和内容都要填");
                        cleanupTempPhotos();
                        return;
                    }
                    double amount;
                    try {
                        amount = Double.parseDouble(amountStr);
                    } catch (Exception ex) {
                        toast("金额格式不对");
                        cleanupTempPhotos();
                        return;
                    }
                    if (amount <= 0) {
                        toast("金额要大于0");
                        cleanupTempPhotos();
                        return;
                    }
                    int type = rg.getCheckedRadioButtonId() == R.id.rb_income ? 1 : 0;
                    int cur = rgCur.getCheckedRadioButtonId() == R.id.rb_cur_lak ? 1 : 0;
                    String date = sdf.format(cal.getTime());
                    String base = etBase.getText().toString().trim();
                    String packed = Entry.pack(dlgPhotos);
                    if (old == null) {
                        db.insert(date, type, amount, content, packed, cur, base);
                    } else {
                        db.update(old.id, date, type, amount, content, packed, cur, base);
                        for (String p : old.photoList()) {
                            if (!dlgPhotos.contains(p)) deletePhoto(p);
                        }
                    }
                    reload();
                })
                .setNegativeButton("取消", (d, w) -> cleanupTempPhotos())
                .show();
        ad.setOnCancelListener(d -> cleanupTempPhotos());
    }

    @Override
    public void onClick(Entry e) {
        showEntryDialog(e);
    }

    @Override
    public void onLongClick(Entry e) {
        final List<String> ps = e.photoList();
        new AlertDialog.Builder(this)
                .setTitle("删除这条记录？")
                .setMessage(e.date + "  " + e.content + (ps.isEmpty() ? "" : "\n（" + ps.size() + " 张发票照片会一起删除）"))
                .setPositiveButton("删除", (d, w) -> {
                    db.delete(e.id);
                    for (String p : ps) deletePhoto(p);
                    reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 导出 Excel（可选范围：当前筛选 / 全部 / 指定月份 / 日期区间） ----------

    /** 点「导出表格」后先选导出范围。 */
    private void showExportMenu() {
        final List<Entry> all = db.queryAll();
        if (all.isEmpty()) {
            toast("还没有任何记录，先记一笔吧");
            return;
        }
        String curLabel = "当前筛选结果（" + data.size() + " 条）";
        String allLabel = "全部记录（" + all.size() + " 条）";
        String[] items = {curLabel, allLabel, "逐条勾选记录导出…", "按月份选择导出…", "按日期范围选择导出…"};
        new AlertDialog.Builder(this)
                .setTitle("选择导出范围")
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        if (data.isEmpty()) {
                            toast("当前筛选下没有记录");
                            return;
                        }
                        exportExcel(new ArrayList<>(data), "当前筛选结果");
                    } else if (w == 1) {
                        exportExcel(all, "全部记录");
                    } else if (w == 2) {
                        pickExportItems(all);
                    } else if (w == 3) {
                        pickExportMonth(all);
                    } else {
                        pickExportRange(all);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 逐条勾选要导出的记录（可多选，常用项可直接全选/清空）。 */
    private void pickExportItems(final List<Entry> all) {
        final String[] labels = new String[all.size()];
        final boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Entry e = all.get(i);
            String money = String.format(Locale.CHINA, "%.2f", e.amount);
            String unit = e.cur == 1 ? "基普" : "元";
            String photo = e.photoList().isEmpty() ? "" : " · 发票" + e.photoList().size() + "张";
            labels[i] = e.date + (e.base != null && !e.base.isEmpty() ? " · " + e.base : "")
                    + " · " + (e.type == 1 ? "收入" : "支出") + " " + money + unit
                    + " · " + (e.content == null ? "" : e.content) + photo;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("勾选要导出的记录（共 " + all.size() + " 条）");
        b.setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked);
        b.setPositiveButton("导出所选", (d, w) -> {
            List<Entry> sel = new ArrayList<>();
            for (int i = 0; i < all.size(); i++) if (checked[i]) sel.add(all.get(i));
            if (sel.isEmpty()) {
                toast("一条都没勾选，先勾上要导出的记录");
                return;
            }
            exportExcel(sel, "勾选 " + sel.size() + " 条");
        });
        b.setNeutralButton("全选", null);
        b.setNegativeButton("取消", null);
        final AlertDialog dlg = b.create();
        dlg.show();
        // 全选做个开关：全选/清空，点完不关弹窗
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            boolean allChecked = true;
            for (boolean c : checked) if (!c) { allChecked = false; break; }
            boolean target = !allChecked;
            for (int i = 0; i < checked.length; i++) {
                checked[i] = target;
                dlg.getListView().setItemChecked(i, target);
            }
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setText(target ? "清空" : "全选");
        });
    }

    private void pickExportMonth(final List<Entry> all) {
        final TreeSet<String> months = new TreeSet<>();
        for (Entry e : all) {
            if (e.date != null && e.date.length() >= 7) months.add(e.date.substring(0, 7));
        }
        if (months.isEmpty()) {
            toast("没有可选的月份");
            return;
        }
        final List<String> desc = new ArrayList<>(months);
        Collections.reverse(desc);
        String[] opts = new String[desc.size()];
        for (int i = 0; i < desc.size(); i++) {
            String m = desc.get(i);
            int cnt = 0;
            for (Entry e : all) if (e.date != null && e.date.startsWith(m)) cnt++;
            opts[i] = m + "（" + cnt + " 条）";
        }
        new AlertDialog.Builder(this)
                .setTitle("选择要导出的月份")
                .setItems(opts, (d, which) -> {
                    String m = desc.get(which);
                    List<Entry> list = new ArrayList<>();
                    for (Entry e : all) if (e.date != null && e.date.startsWith(m)) list.add(e);
                    if (list.isEmpty()) {
                        toast("这个月没有记录");
                        return;
                    }
                    exportExcel(list, m);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickExportRange(final List<Entry> all) {
        final Calendar c1 = Calendar.getInstance();
        // 默认起始日：最早一条记录那天；默认结束日：今天
        String minDate = null;
        for (Entry e : all) {
            if (e.date != null && e.date.length() >= 10 && (minDate == null || e.date.compareTo(minDate) < 0)) minDate = e.date;
        }
        if (minDate != null) {
            try {
                c1.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(minDate));
            } catch (Exception ignored) {
            }
        }
        new DatePickerDialog(this, (view, y1, m1, d1) -> {
            final Calendar c2 = Calendar.getInstance();
            final String startRaw = String.format(Locale.CHINA, "%04d-%02d-%02d", y1, m1 + 1, d1);
            new DatePickerDialog(this, (view2, y2, m2, d2) -> {
                String end = String.format(Locale.CHINA, "%04d-%02d-%02d", y2, m2 + 1, d2);
                String s1 = startRaw;
                String e1 = end;
                if (e1.compareTo(s1) < 0) {
                    // 起止填反了自动对调
                    String t = s1;
                    s1 = e1;
                    e1 = t;
                }
                List<Entry> list = new ArrayList<>();
                for (Entry e : all) {
                    if (e.date != null && e.date.length() >= 10 && e.date.compareTo(s1) >= 0 && e.date.compareTo(e1) <= 0) {
                        list.add(e);
                    }
                }
                if (list.isEmpty()) {
                    toast("这段时间没有记录");
                    return;
                }
                exportExcel(list, s1 + " 至 " + e1);
            }, c2.get(Calendar.YEAR), c2.get(Calendar.MONTH), c2.get(Calendar.DAY_OF_MONTH)).show();
        }, c1.get(Calendar.YEAR), c1.get(Calendar.MONTH), c1.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void exportExcel(List<Entry> list, String scopeLabel) {
        if (list == null || list.isEmpty()) {
            toast("没有可导出的记录");
            return;
        }
        try {
            File dir = new File(getCacheDir(), "export");
            if (!dir.exists()) dir.mkdirs();
            File[] olds = dir.listFiles();
            if (olds != null) {
                for (File o : olds) {
                    if (o.getName().startsWith("tmp_inv_")) //noinspection ResultOfMethodCallIgnored
                        o.delete();
                }
            }
            String name = "记账本_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".xlsx";
            File file = new File(dir, name);
            List<Object[]> rows = new ArrayList<>();
            rows.add(new Object[]{"日期", "类型", "金额", "内容", "发票", "币种", "基地"});
            List<XlsxWriter.Img> imgs = new ArrayList<>();
            double rate = rateLak();
            double in = 0, out = 0;
            int r = 1;
            for (Entry e : list) {
                List<String> ps = e.photoList();
                List<XlsxWriter.Img> rowImgs = new ArrayList<>();
                int k = 0;
                for (String p : ps) {
                    File pf = new File(invoiceDir(), p);
                    if (!pf.exists()) continue;
                    try {
                        BitmapFactory.Options bo = new BitmapFactory.Options();
                        bo.inJustDecodeBounds = true;
                        BitmapFactory.decodeFile(pf.getAbsolutePath(), bo);
                        if (bo.outWidth <= 0 || bo.outHeight <= 0) continue;
                        int sample = 1;
                        while (bo.outWidth / (sample * 2) >= 640 || bo.outHeight / (sample * 2) >= 640) sample *= 2;
                        BitmapFactory.Options bo2 = new BitmapFactory.Options();
                        bo2.inSampleSize = sample;
                        Bitmap bm = BitmapFactory.decodeFile(pf.getAbsolutePath(), bo2);
                        if (bm == null) continue;
                        File tmp = new File(dir, "tmp_inv_" + r + "_" + k + ".jpg");
                        FileOutputStream fo = new FileOutputStream(tmp);
                        bm.compress(Bitmap.CompressFormat.JPEG, 80, fo);
                        fo.close();
                        XlsxWriter.Img im = new XlsxWriter.Img();
                        im.row = r;
                        im.col = 4;
                        im.file = tmp;
                        im.offY = k * 82L * 12700;
                        double sc = Math.min(150.0 / bm.getWidth(), 110.0 / bm.getHeight());
                        im.w = Math.max(1, (int) (bm.getWidth() * sc));
                        im.h = Math.max(1, (int) (bm.getHeight() * sc));
                        rowImgs.add(im);
                        bm.recycle();
                        k++;
                    } catch (Exception ignored) {
                    }
                }
                for (XlsxWriter.Img im : rowImgs) im.rowHt = rowImgs.size() * 82;
                imgs.addAll(rowImgs);
                String mark = ps.isEmpty() ? "无" : ps.size() + "张";
                rows.add(new Object[]{e.date, e.type == 1 ? "收入" : "支出", e.amount, e.content, mark, e.cur == 1 ? "老币" : "人民币", e.base == null ? "" : e.base});
                double yuan = e.cur == 1 ? e.amount / rate : e.amount;
                if (e.type == 1) in += yuan;
                else out += yuan;
                r++;
            }
            rows.add(new Object[]{"合计（折人民币）", "收入", in, "老币按 " + rate + " 折元", "", ""});
            rows.add(new Object[]{"合计（折人民币）", "支出", out, "老币按 " + rate + " 折元", "", ""});
            rows.add(new Object[]{"合计（折人民币）", "结余", in - out, "老币按 " + rate + " 折元", "", ""});
            XlsxWriter.write(file, "记账", rows, imgs);

            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, name);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(send, 0)) {
                grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(send, "导出记账Excel（" + scopeLabel + "，含发票照片）"));
        } catch (Exception ex) {
            toast("导出失败：" + ex.getMessage());
        }
    }

    // ---------- 导入 Excel（恢复账目+发票） ----------

    @SuppressWarnings("unchecked")
    private void importExcel(Uri uri) {
        try {
            File tmp = new File(getCacheDir(), "import_tmp.xlsx");
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                toast("读不到文件");
                return;
            }
            FileOutputStream out = new FileOutputStream(tmp);
            copyStream(in, out);
            in.close();
            out.close();
            final XlsxReader.Book book = XlsxReader.read(tmp);
            if (book.rows.isEmpty()) {
                toast("空表格");
                return;
            }
            String[] head = book.rows.get(0);
            boolean ok = head.length >= 4 && "日期".equals(head[0]) && "类型".equals(head[1])
                    && "金额".equals(head[2]) && "内容".equals(head[3]);
            if (!ok) {
                toast("不是本App导出的记账表");
                return;
            }
            final List<Object[]> pending = new ArrayList<>();
            int photoCount = 0;
            for (int i = 1; i < book.rows.size(); i++) {
                String[] r = book.rows.get(i);
                if (r.length < 4 || "合计".equals(r[0]) || r[0].length() != 10) continue;
                double amt;
                try {
                    amt = Double.parseDouble(r[2]);
                } catch (Exception e) {
                    continue;
                }
                List<XlsxReader.ImgRef> refs = new ArrayList<>();
                for (XlsxReader.ImgRef ir : book.imgs) {
                    if (ir.row == i && ir.col == 4) refs.add(ir);
                }
                Collections.sort(refs, (x, y) -> Long.compare(x.offY, y.offY));
                int cur = r.length >= 6 && "老币".equals(r[5]) ? 1 : 0;
                String base = r.length >= 7 && r[6] != null ? r[6].trim() : "";
                pending.add(new Object[]{r[0], "收入".equals(r[1]) ? 1 : 0, amt, r[3], refs, cur, base});
                photoCount += refs.size();
            }
            if (pending.isEmpty()) {
                toast("没识别到可导入的账目");
                return;
            }
            final int pc = photoCount;
            final int nc = pending.size();
            new AlertDialog.Builder(this)
                    .setTitle("导入账目？")
                    .setMessage("识别到 " + nc + " 笔账、" + pc + " 张发票照片。将追加到当前账本（不删现有记录）。继续？")
                    .setPositiveButton("导入", (d, w) -> {
                        int done = 0, photos = 0;
                        for (Object[] p : pending) {
                            List<String> names = new ArrayList<>();
                            for (XlsxReader.ImgRef ir : (List<XlsxReader.ImgRef>) p[4]) {
                                byte[] bytes = book.media.get(ir.media);
                                if (bytes == null) continue;
                                String ext = ir.media.endsWith(".png") ? "png" : "jpg";
                                File f = new File(invoiceDir(),
                                        System.currentTimeMillis() + "_" + (int) (Math.random() * 100000) + "." + ext);
                                try {
                                    FileOutputStream fo = new FileOutputStream(f);
                                    fo.write(bytes);
                                    fo.close();
                                    names.add(f.getName());
                                    photos++;
                                } catch (Exception ignored) {
                                }
                            }
                            db.insert((String) p[0], (Integer) p[1], (Double) p[2], (String) p[3], Entry.pack(names), (Integer) p[5], (String) p[6]);
                            done++;
                        }
                        reload();
                        toast("已导入 " + done + " 笔账、" + photos + " 张发票");
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Exception ex) {
            toast("导入失败：" + ex.getMessage());
        }
    }

    // ---------- 备份 / 恢复（v3.2：笔记完全独立，不参与账本备份恢复） ----------

    private static void zipFile(ZipOutputStream z, String entry, File f) throws Exception {
        if (f == null || !f.exists()) return;
        z.putNextEntry(new ZipEntry(entry));
        FileInputStream in = new FileInputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
        in.close();
        z.closeEntry();
    }

    private static void copyStream(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private static void deleteDir(File d) {
        if (d == null || !d.exists()) return;
        File[] fs = d.listFiles();
        if (fs != null) {
            for (File f : fs) {
                if (f.isDirectory()) deleteDir(f);
                else //noinspection ResultOfMethodCallIgnored
                    f.delete();
            }
        }
        //noinspection ResultOfMethodCallIgnored
        d.delete();
    }

    private void backupData() {
        try {
            File dir = new File(getCacheDir(), "export");
            if (!dir.exists()) dir.mkdirs();
            String name = "记账本备份_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".zip";
            File file = new File(dir, name);
            db.close();
            new ProfitDbHelper(this).close();
            new TodoDbHelper(this).close();
            new EmployeeDbHelper(this).close();
            ZipOutputStream z = new ZipOutputStream(new FileOutputStream(file));
            for (String base : new String[]{"jizhang.db", "profit.db", "todo.db", "employees.db"}) {
                for (String suf : new String[]{"", "-wal", "-shm", "-journal"}) {
                    zipFile(z, base + suf, getDatabasePath(base + suf));
                }
            }
            File[] inv = invoiceDir().listFiles();
            if (inv != null) {
                for (File f : inv) {
                    if (f.isFile()) zipFile(z, "invoices/" + f.getName(), f);
                }
            }
            z.putNextEntry(new ZipEntry("manifest.json"));
            z.write(("{\"app\":\"jizhang\",\"version\":10,\"time\":\"" + sdf.format(new Date()) + "\"}").getBytes("UTF-8"));
            z.closeEntry();
            z.close();
            db = new DbHelper(this);
            reload();

            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/zip");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, name);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(send, 0)) {
                grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(send, "备份包（存到网盘/微信/电脑，换机可恢复）"));
        } catch (Exception ex) {
            db = new DbHelper(this);
            toast("备份失败：" + ex.getMessage());
        }
    }

    private void restoreBackup(Uri uri) {
        File tmp = new File(getCacheDir(), "restore_tmp");
        try {
            deleteDir(tmp);
            tmp.mkdirs();
            InputStream src = getContentResolver().openInputStream(uri);
            if (src == null) {
                toast("读不到文件");
                return;
            }
            ZipInputStream zin = new ZipInputStream(src);
            ZipEntry e;
            boolean hasMain = false;
            while ((e = zin.getNextEntry()) != null) {
                String n = e.getName();
                if (n.contains("..") || n.startsWith("/")) continue;
                File out;
                if (n.matches("(jizhang|profit|todo|employees)\\.db(-wal|-shm|-journal)?")) {
                    out = new File(tmp, n);
                } else if (n.startsWith("invoices/") && n.indexOf('/', 9) < 0 && n.length() > 9) {
                    out = new File(tmp, n);
                } else {
                    continue;
                }
                //noinspection ResultOfMethodCallIgnored
                out.getParentFile().mkdirs();
                FileOutputStream fo = new FileOutputStream(out);
                copyStream(zin, fo);
                fo.close();
                if (n.equals("jizhang.db")) hasMain = true;
            }
            zin.close();
            if (!hasMain) {
                deleteDir(tmp);
                toast("不是记账本备份包（缺少账目数据库）");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("恢复备份？")
                    .setMessage("将用备份包覆盖当前全部账目、核算、待办、员工名册和发票照片（笔记独立，不会被恢复影响）。当前数据会被替换，确认继续？")
                    .setPositiveButton("覆盖恢复", (d, w) -> doRestore(tmp))
                    .setNegativeButton("取消", (d, w) -> deleteDir(tmp))
                    .show();
        } catch (Exception ex) {
            deleteDir(tmp);
            toast("恢复失败：" + ex.getMessage());
        }
    }

    private void doRestore(File tmp) {
        try {
            db.close();
            new ProfitDbHelper(this).close();
            new TodoDbHelper(this).close();
            new EmployeeDbHelper(this).close();
            for (String base : new String[]{"jizhang.db", "profit.db", "todo.db", "employees.db"}) {
                for (String suf : new String[]{"", "-wal", "-shm", "-journal"}) {
                    File cur = getDatabasePath(base + suf);
                    //noinspection ResultOfMethodCallIgnored
                    cur.delete();
                    File src = new File(tmp, base + suf);
                    if (src.exists()) {
                        FileInputStream in = new FileInputStream(src);
                        FileOutputStream out = new FileOutputStream(cur);
                        copyStream(in, out);
                        in.close();
                        out.close();
                    }
                }
            }
            for (String sub : new String[]{"invoices"}) {
                File invSrc = new File(tmp, sub);
                File[] fs = invSrc.listFiles();
                if (fs != null) {
                    File dstDir = new File(getFilesDir(), sub);
                    if (!dstDir.exists()) dstDir.mkdirs();
                    for (File f : fs) {
                        if (!f.isFile()) continue;
                        FileInputStream in = new FileInputStream(f);
                        FileOutputStream out = new FileOutputStream(new File(dstDir, f.getName()));
                        copyStream(in, out);
                        in.close();
                        out.close();
                    }
                }
            }
            deleteDir(tmp);
            db = new DbHelper(this);
            keyword = "";
            filterMonth = null;
            btnMonth.setText("全部月份");
            ((EditText) findViewById(R.id.et_search)).setText("");
            reload();
            updateTodoBadge();
            toast("恢复完成");
        } catch (Exception ex) {
            db = new DbHelper(this);
            toast("恢复失败：" + ex.getMessage());
        }
    }
}
