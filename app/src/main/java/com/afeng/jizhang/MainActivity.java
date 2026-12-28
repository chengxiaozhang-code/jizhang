package com.afeng.jizhang;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity implements EntryAdapter.Listener {

    private DbHelper db;
    private final List<Entry> data = new ArrayList<>();
    private EntryAdapter adapter;
    private TextView tvMonth;
    private TextView tvIn;
    private TextView tvOut;
    private TextView tvBalance;
    private Button btnTodo;
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);

    private ActivityResultLauncher<String> pickPhoto;
    private String dlgPhoto;      // 当前对话框选中的照片文件名
    private String dlgOrigPhoto;  // 打开对话框时原有照片
    private Button dlgPhotoBtn;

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
        findViewById(R.id.btn_export).setOnClickListener(v -> exportExcel());
        findViewById(R.id.btn_profit).setOnClickListener(v ->
                startActivity(new Intent(this, ProfitActivity.class)));
        btnTodo = findViewById(R.id.btn_todo);
        btnTodo.setOnClickListener(v -> startActivity(new Intent(this, TodoActivity.class)));
        pickPhoto = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) onPhotoPicked(uri);
        });
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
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
            if (dlgPhoto != null && !dlgPhoto.equals(dlgOrigPhoto)) deletePhoto(dlgPhoto);
            dlgPhoto = f.getName();
            updatePhotoBtn();
            toast("发票照片已添加，保存后生效");
        } catch (Exception ex) {
            toast("加照片失败：" + ex.getMessage());
        }
    }

    private void updatePhotoBtn() {
        if (dlgPhotoBtn != null) {
            dlgPhotoBtn.setText(dlgPhoto == null ? "添加发票照片" : "发票照片：已添加（点我查看/更换/移除）");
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

    private void cleanupTempPhoto() {
        if (dlgPhoto != null && !dlgPhoto.equals(dlgOrigPhoto)) deletePhoto(dlgPhoto);
    }

    private void reload() {
        data.clear();
        data.addAll(db.queryAll());
        adapter.notifyDataSetChanged();
        updateSummary();
    }

    private void updateSummary() {
        String month = new SimpleDateFormat("yyyy-MM", Locale.CHINA).format(new Date());
        double in = 0, out = 0;
        for (Entry e : data) {
            if (e.date.startsWith(month)) {
                if (e.type == 1) in += e.amount;
                else out += e.amount;
            }
        }
        tvMonth.setText(new SimpleDateFormat("yyyy年M月", Locale.CHINA).format(new Date()) + " · 结余");
        tvBalance.setText(String.format(Locale.CHINA, "%.2f", in - out));
        tvIn.setText(String.format(Locale.CHINA, "%.2f", in));
        tvOut.setText(String.format(Locale.CHINA, "%.2f", out));
    }

    private void showEntryDialog(final Entry old) {
        View view = getLayoutInflater().inflate(R.layout.dialog_entry, null);
        final Button btnDate = view.findViewById(R.id.btn_date);
        final RadioGroup rg = view.findViewById(R.id.rg_type);
        final EditText etAmount = view.findViewById(R.id.et_amount);
        final EditText etContent = view.findViewById(R.id.et_content);

        dlgPhoto = old == null ? null : old.photo;
        dlgOrigPhoto = dlgPhoto;
        dlgPhotoBtn = view.findViewById(R.id.btn_photo);
        updatePhotoBtn();
        dlgPhotoBtn.setOnClickListener(v -> {
            if (dlgPhoto == null) {
                pickPhoto.launch("image/*");
            } else {
                new AlertDialog.Builder(this)
                        .setTitle("发票照片")
                        .setPositiveButton("查看", (d, w) -> viewPhoto(dlgPhoto))
                        .setNeutralButton("更换", (d, w) -> pickPhoto.launch("image/*"))
                        .setNegativeButton("移除", (d, w) -> {
                            if (!dlgPhoto.equals(dlgOrigPhoto)) deletePhoto(dlgPhoto);
                            dlgPhoto = null;
                            updatePhotoBtn();
                        })
                        .show();
            }
        });

        final Calendar cal = Calendar.getInstance();
        if (old != null) {
            try {
                cal.setTime(sdf.parse(old.date));
            } catch (Exception ignored) {
            }
            rg.check(old.type == 1 ? R.id.rb_income : R.id.rb_expense);
            etAmount.setText(String.format(Locale.CHINA, "%.2f", old.amount));
            etContent.setText(old.content);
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
                        cleanupTempPhoto();
                        return;
                    }
                    double amount;
                    try {
                        amount = Double.parseDouble(amountStr);
                    } catch (Exception ex) {
                        toast("金额格式不对");
                        cleanupTempPhoto();
                        return;
                    }
                    if (amount <= 0) {
                        toast("金额要大于0");
                        cleanupTempPhoto();
                        return;
                    }
                    int type = rg.getCheckedRadioButtonId() == R.id.rb_income ? 1 : 0;
                    String date = sdf.format(cal.getTime());
                    if (old == null) {
                        db.insert(date, type, amount, content, dlgPhoto);
                    } else {
                        db.update(old.id, date, type, amount, content, dlgPhoto);
                        if (old.photo != null && !old.photo.equals(dlgPhoto)) deletePhoto(old.photo);
                    }
                    reload();
                })
                .setNegativeButton("取消", (d, w) -> cleanupTempPhoto())
                .show();
        ad.setOnCancelListener(d -> cleanupTempPhoto());
    }

    @Override
    public void onClick(Entry e) {
        showEntryDialog(e);
    }

    @Override
    public void onLongClick(Entry e) {
        new AlertDialog.Builder(this)
                .setTitle("删除这条记录？")
                .setMessage(e.date + "  " + e.content + (e.photo != null ? "\n（发票照片会一起删除）" : ""))
                .setPositiveButton("删除", (d, w) -> {
                    db.delete(e.id);
                    deletePhoto(e.photo);
                    reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void exportExcel() {
        if (data.isEmpty()) {
            toast("还没有记录，先记一笔");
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
            rows.add(new Object[]{"日期", "类型", "金额", "内容", "发票"});
            List<XlsxWriter.Img> imgs = new ArrayList<>();
            double in = 0, out = 0;
            int r = 1;
            for (Entry e : data) {
                String mark = "无";
                if (e.photo != null) {
                    File pf = new File(invoiceDir(), e.photo);
                    if (pf.exists()) {
                        mark = "有";
                        try {
                            BitmapFactory.Options bo = new BitmapFactory.Options();
                            bo.inJustDecodeBounds = true;
                            BitmapFactory.decodeFile(pf.getAbsolutePath(), bo);
                            if (bo.outWidth > 0 && bo.outHeight > 0) {
                                int sample = 1;
                                while (bo.outWidth / (sample * 2) >= 640 || bo.outHeight / (sample * 2) >= 640) sample *= 2;
                                BitmapFactory.Options bo2 = new BitmapFactory.Options();
                                bo2.inSampleSize = sample;
                                Bitmap bm = BitmapFactory.decodeFile(pf.getAbsolutePath(), bo2);
                                if (bm != null) {
                                    File tmp = new File(dir, "tmp_inv_" + r + ".jpg");
                                    FileOutputStream fo = new FileOutputStream(tmp);
                                    bm.compress(Bitmap.CompressFormat.JPEG, 80, fo);
                                    fo.close();
                                    XlsxWriter.Img im = new XlsxWriter.Img();
                                    im.row = r;
                                    im.col = 4;
                                    im.file = tmp;
                                    double sc = Math.min(150.0 / bm.getWidth(), 110.0 / bm.getHeight());
                                    im.w = Math.max(1, (int) (bm.getWidth() * sc));
                                    im.h = Math.max(1, (int) (bm.getHeight() * sc));
                                    imgs.add(im);
                                    bm.recycle();
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    } else {
                        mark = "有(照片缺失)";
                    }
                }
                rows.add(new Object[]{e.date, e.type == 1 ? "收入" : "支出", e.amount, e.content, mark});
                if (e.type == 1) in += e.amount;
                else out += e.amount;
                r++;
            }
            rows.add(new Object[]{"合计", "收入", in, "", ""});
            rows.add(new Object[]{"合计", "支出", out, "", ""});
            rows.add(new Object[]{"合计", "结余", in - out, "", ""});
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
            startActivity(Intent.createChooser(send, "导出记账Excel（含发票照片，可存到文档/WPS/微信）"));
        } catch (Exception ex) {
            toast("导出失败：" + ex.getMessage());
        }
    }
}
