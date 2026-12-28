package com.afeng.jizhang;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 每日待办事项：按日期管理，勾选完成，长按删除。
 */
public class TodoActivity extends AppCompatActivity {

    private TodoDbHelper db;
    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
    private Button btnDate;
    private LinearLayout llItems;
    private EditText etTodo;
    private TextView tvEmpty;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_todo);
        db = new TodoDbHelper(this);
        llItems = findViewById(R.id.ll_items);
        etTodo = findViewById(R.id.et_todo);
        tvEmpty = findViewById(R.id.tv_empty);
        btnDate = findViewById(R.id.btn_t_date);
        btnDate.setText("日期：" + sdf.format(cal.getTime()));
        btnDate.setOnClickListener(v -> new DatePickerDialog(this,
                (dp, y, m, d) -> {
                    cal.set(y, m, d);
                    btnDate.setText("日期：" + sdf.format(cal.getTime()));
                    reload();
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show());
        findViewById(R.id.btn_t_add).setOnClickListener(v -> addTodo());
        reload();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void addTodo() {
        String text = etTodo.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            toast("先写待办内容");
            return;
        }
        db.insert(sdf.format(cal.getTime()), text);
        etTodo.setText("");
        reload();
    }

    private void reload() {
        llItems.removeAllViews();
        List<TodoDbHelper.Todo> list = db.queryByDate(sdf.format(cal.getTime()));
        tvEmpty.setVisibility(list.isEmpty() ? TextView.VISIBLE : TextView.GONE);
        int pad = (int) (getResources().getDisplayMetrics().density * 8);
        for (final TodoDbHelper.Todo t : list) {
            CheckBox cb = new CheckBox(this);
            cb.setText(t.text);
            cb.setTextSize(16);
            cb.setPadding(pad, pad, pad, pad);
            cb.setChecked(t.done);
            applyStrike(cb, t.done);
            cb.setOnCheckedChangeListener((btn, checked) -> {
                db.setDone(t.id, checked);
                applyStrike(cb, checked);
            });
            cb.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setTitle("删除这条待办？")
                        .setMessage(t.text)
                        .setPositiveButton("删除", (d, w) -> {
                            db.delete(t.id);
                            reload();
                        })
                        .setNegativeButton("取消", null)
                        .show();
                return true;
            });
            llItems.addView(cb);
        }
    }

    private static void applyStrike(CheckBox cb, boolean done) {
        if (done) {
            cb.setPaintFlags(cb.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            cb.setTextColor(0xFF999999);
        } else {
            cb.setPaintFlags(cb.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
            cb.setTextColor(0xFF222222);
        }
    }
}
