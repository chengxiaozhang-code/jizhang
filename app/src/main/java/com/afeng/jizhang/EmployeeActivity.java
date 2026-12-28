package com.afeng.jizhang;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputLayout;

import java.util.List;
import java.util.Locale;

/** 员工管理：添加人员（姓名/中国或老挝/每人月底薪/每人提成），勾选出勤；点击修改、长按删除。 */
public class EmployeeActivity extends AppCompatActivity {

    private EmployeeDbHelper db;
    private LinearLayout llEmps;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_employee);
        db = new EmployeeDbHelper(this);
        llEmps = findViewById(R.id.ll_emps);
        findViewById(R.id.btn_add_emp).setOnClickListener(v -> dialog(null));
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

    private static String money(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.format(Locale.CHINA, "%.2f", v);
    }

    private void reload() {
        llEmps.removeAllViews();
        List<EmployeeDbHelper.Emp> list = db.queryAll();
        if (list.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("还没有员工。点下面「添加员工」，填姓名、中国/老挝、每人月底薪、每人提成；勾「出勤」的人才会算进当天底薪和提成。");
            tv.setTextColor(getColor(R.color.text_sub));
            tv.setTextSize(14);
            llEmps.addView(tv);
            return;
        }
        for (final EmployeeDbHelper.Emp e : list) {
            View v = getLayoutInflater().inflate(R.layout.item_employee, llEmps, false);
            TextView name = v.findViewById(R.id.tv_emp_name);
            TextView info = v.findViewById(R.id.tv_emp_info);
            CheckBox cb = v.findViewById(R.id.cb_emp_onduty);
            name.setText(e.name);
            info.setText(e.country == 0
                    ? "中国 · 月底薪 " + money(e.salary) + " 元 · 提成 " + money(e.comm) + " 元/亩"
                    : "老挝 · 月底薪 " + money(e.salary) + " 基普 · 提成 " + money(e.comm) + " 元/亩");
            cb.setChecked(e.onduty);
            cb.setOnCheckedChangeListener((b, checked) -> db.setOnduty(e.id, checked));
            v.setOnClickListener(x -> dialog(e));
            v.setOnLongClickListener(x -> {
                new AlertDialog.Builder(this)
                        .setTitle("删除员工？")
                        .setMessage(e.name + "（历史核算记录不受影响）")
                        .setPositiveButton("删除", (d, w) -> {
                            db.delete(e.id);
                            reload();
                        })
                        .setNegativeButton("取消", null)
                        .show();
                return true;
            });
            llEmps.addView(v);
        }
    }

    private void dialog(final EmployeeDbHelper.Emp old) {
        View view = getLayoutInflater().inflate(R.layout.dialog_employee, null);
        final EditText etName = view.findViewById(R.id.et_emp_name);
        final RadioGroup rg = view.findViewById(R.id.rg_emp_country);
        final TextInputLayout tilSalary = view.findViewById(R.id.til_emp_salary);
        final EditText etSalary = view.findViewById(R.id.et_emp_salary);
        final EditText etComm = view.findViewById(R.id.et_emp_comm);
        final CheckBox cb = view.findViewById(R.id.cb_emp_new_onduty);
        final double[] lastDefault = {EmployeeDbHelper.DEFAULT_COMM_CN};
        if (old != null) {
            etName.setText(old.name);
            rg.check(old.country == 0 ? R.id.rb_emp_cn : R.id.rb_emp_lao);
            etSalary.setText(money(old.salary));
            etComm.setText(money(old.comm));
            cb.setChecked(old.onduty);
            lastDefault[0] = old.country == 0 ? EmployeeDbHelper.DEFAULT_COMM_CN : EmployeeDbHelper.DEFAULT_COMM_LAO;
        } else {
            etComm.setText(money(EmployeeDbHelper.DEFAULT_COMM_CN));
        }
        rg.setOnCheckedChangeListener((g, id) -> {
            boolean cn = id == R.id.rb_emp_cn;
            tilSalary.setHint(cn ? "每人月底薪（元）" : "每人月底薪（基普）");
            double def = cn ? EmployeeDbHelper.DEFAULT_COMM_CN : EmployeeDbHelper.DEFAULT_COMM_LAO;
            String cur = etComm.getText().toString().trim();
            double curVal = -1;
            try {
                curVal = Double.parseDouble(cur);
            } catch (Exception ignored) {
            }
            if (cur.isEmpty() || Math.abs(curVal - lastDefault[0]) < 1e-9) {
                etComm.setText(money(def));
            }
            lastDefault[0] = def;
        });
        tilSalary.setHint(rg.getCheckedRadioButtonId() == R.id.rb_emp_cn || rg.getCheckedRadioButtonId() == -1
                ? "每人月底薪（元）" : "每人月底薪（基普）");
        new AlertDialog.Builder(this)
                .setTitle(old == null ? "添加员工" : "修改员工")
                .setView(view)
                .setPositiveButton("保存", (d, w) -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast("请填写姓名");
                        return;
                    }
                    double salary;
                    try {
                        salary = Double.parseDouble(etSalary.getText().toString().trim());
                    } catch (Exception ex) {
                        toast("底薪格式不对");
                        return;
                    }
                    if (salary < 0) {
                        toast("底薪不能为负");
                        return;
                    }
                    double comm;
                    try {
                        comm = Double.parseDouble(etComm.getText().toString().trim());
                    } catch (Exception ex) {
                        toast("提成格式不对（填数字，如 1 或 0.5）");
                        return;
                    }
                    if (comm < 0) {
                        toast("提成不能为负");
                        return;
                    }
                    int country = rg.getCheckedRadioButtonId() == R.id.rb_emp_lao ? 1 : 0;
                    if (old == null) db.insert(name, country, salary, cb.isChecked(), comm);
                    else db.update(old.id, name, country, salary, cb.isChecked(), comm);
                    reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
