package com.afeng.jizhang;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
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
    private TextView tvSummary;
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        db = new DbHelper(this);
        tvSummary = findViewById(R.id.tv_summary);
        RecyclerView rv = findViewById(R.id.rv_list);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new EntryAdapter(data, this);
        rv.setAdapter(adapter);
        findViewById(R.id.btn_add).setOnClickListener(v -> showEntryDialog(null));
        findViewById(R.id.btn_export).setOnClickListener(v -> exportCsv());
        findViewById(R.id.btn_profit).setOnClickListener(v ->
                startActivity(new Intent(this, ProfitActivity.class)));
        reload();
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
        tvSummary.setText(String.format(Locale.CHINA,
                "本月收入 %.2f    本月支出 %.2f    结余 %.2f", in, out, in - out));
    }

    private void showEntryDialog(final Entry old) {
        View view = getLayoutInflater().inflate(R.layout.dialog_entry, null);
        final Button btnDate = view.findViewById(R.id.btn_date);
        final RadioGroup rg = view.findViewById(R.id.rg_type);
        final EditText etAmount = view.findViewById(R.id.et_amount);
        final EditText etContent = view.findViewById(R.id.et_content);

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

        new AlertDialog.Builder(this)
                .setTitle(old == null ? "记一笔" : "修改记录")
                .setView(view)
                .setPositiveButton("保存", (dialog, which) -> {
                    String amountStr = etAmount.getText().toString().trim();
                    String content = etContent.getText().toString().trim();
                    if (TextUtils.isEmpty(amountStr) || TextUtils.isEmpty(content)) {
                        Toast.makeText(this, "金额和内容都要填", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    double amount;
                    try {
                        amount = Double.parseDouble(amountStr);
                    } catch (Exception ex) {
                        Toast.makeText(this, "金额格式不对", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (amount <= 0) {
                        Toast.makeText(this, "金额要大于0", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int type = rg.getCheckedRadioButtonId() == R.id.rb_income ? 1 : 0;
                    String date = sdf.format(cal.getTime());
                    if (old == null) db.insert(date, type, amount, content);
                    else db.update(old.id, date, type, amount, content);
                    reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onClick(Entry e) {
        showEntryDialog(e);
    }

    @Override
    public void onLongClick(Entry e) {
        new AlertDialog.Builder(this)
                .setTitle("删除这条记录？")
                .setMessage(e.date + "  " + e.content)
                .setPositiveButton("删除", (d, w) -> {
                    db.delete(e.id);
                    reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String csvCell(String s) {
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private void exportCsv() {
        if (data.isEmpty()) {
            Toast.makeText(this, "还没有记录，先记一笔", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            File dir = new File(getCacheDir(), "export");
            if (!dir.exists()) dir.mkdirs();
            String name = "记账本_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".csv";
            File file = new File(dir, name);
            OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8);
            w.write('\uFEFF');
            w.write("日期,类型,金额,内容\n");
            double in = 0, out = 0;
            for (Entry e : data) {
                w.write(csvCell(e.date) + "," + (e.type == 1 ? "收入" : "支出") + ","
                        + String.format(Locale.CHINA, "%.2f", e.amount) + "," + csvCell(e.content) + "\n");
                if (e.type == 1) in += e.amount;
                else out += e.amount;
            }
            w.write("合计,收入," + String.format(Locale.CHINA, "%.2f", in) + ",\n");
            w.write("合计,支出," + String.format(Locale.CHINA, "%.2f", out) + ",\n");
            w.write("合计,结余," + String.format(Locale.CHINA, "%.2f", in - out) + ",\n");
            w.close();

            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/csv");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, name);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(send, 0)) {
                grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(send, "导出记账表格（可存到文档/WPS/微信）"));
        } catch (Exception ex) {
            Toast.makeText(this, "导出失败：" + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
