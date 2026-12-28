package com.afeng.jizhang;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 飞防单次作业真实利润核算（最终版规则 + v2.0）
 * 单次真实利润 = 客户营收 - 当天固定成本 - 当天变动成本
 * v1.9：员工逐人姓名/国籍/月底薪/出勤，底薪=出勤者月薪合计÷30；
 * 电池固定 65升=1循环（打一桶水一循环），用水量必填；不再手填循环数。
 * v2.0：提成改为员工名册里逐人填写（元/亩）；当天提成 = 作业亩数 × 出勤员工提成之和。
 * 飞机46.58元/架/天；老挝底薪按当日锁定汇率折人民币。
 * 金额逐项保留两位小数后求和，与锁定基准示例一致（本地测试 39/39）。
 */
public class ProfitActivity extends AppCompatActivity {

    private ProfitDbHelper db;
    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
    private Button btnDate;
    private TextView tvResult;
    private TextView tvEmpSummary;
    private JSONObject lastInput;
    private JSONObject lastResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profit);
        db = new ProfitDbHelper(this);
        tvResult = findViewById(R.id.tv_result);
        tvEmpSummary = findViewById(R.id.tv_emp_summary);
        btnDate = findViewById(R.id.btn_p_date);
        btnDate.setText("日期：" + sdf.format(cal.getTime()));
        btnDate.setOnClickListener(v -> new DatePickerDialog(this,
                (dp, y, m, d) -> {
                    cal.set(y, m, d);
                    btnDate.setText("日期：" + sdf.format(cal.getTime()));
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show());
        findViewById(R.id.btn_calc).setOnClickListener(v -> compute(true));
        findViewById(R.id.btn_save).setOnClickListener(v -> save());
        findViewById(R.id.btn_history).setOnClickListener(v -> history());
        findViewById(R.id.btn_p_export).setOnClickListener(v -> exportExcel());
        findViewById(R.id.btn_emp).setOnClickListener(v ->
                startActivity(new Intent(this, EmployeeActivity.class)));

        SharedPreferences sp = getSharedPreferences("profit", MODE_PRIVATE);
        String last = sp.getString("lastInput", null);
        if (last != null) {
            try {
                applyInput(new JSONObject(last), false);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateEmpSummary();
    }

    private void updateEmpSummary() {
        EmployeeDbHelper edb = new EmployeeDbHelper(this);
        List<EmployeeDbHelper.Emp> on = edb.queryOnduty();
        edb.close();
        int cn = 0, lao = 0;
        double cnM = 0, laoK = 0, cnC = 0, laoC = 0;
        for (EmployeeDbHelper.Emp e : on) {
            if (e.country == 0) {
                cn++;
                cnM += e.salary;
                cnC += e.comm;
            } else {
                lao++;
                laoK += e.salary;
                laoC += e.comm;
            }
        }
        if (on.isEmpty()) {
            tvEmpSummary.setText("当前无出勤员工：底薪/提成按0算。点「员工管理」添加人员、底薪与提成。");
        } else {
            tvEmpSummary.setText("今日出勤：中国 " + cn + " 人（月底薪合计 " + f(cnM) + " 元，提成合计 " + f(cnC)
                    + " 元/亩），老挝 " + lao + " 人（月底薪合计 " + f(laoK) + " 基普，提成合计 " + f(laoC) + " 元/亩）");
        }
    }

    private EditText et(int id) {
        return findViewById(id);
    }

    private double num(int id) {
        try {
            return Double.parseDouble(et(id).getText().toString().trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private boolean compute(boolean show) {
        double mu = num(R.id.et_mu);
        if (mu <= 0) {
            toast("请填写作业亩数");
            return false;
        }
        RadioGroup rg = findViewById(R.id.rg_mode);
        boolean byMu = rg.getCheckedRadioButtonId() == R.id.rb_mu;
        double priceMu = num(R.id.et_price_mu);
        double liters = num(R.id.et_liters);
        double priceLiter = num(R.id.et_price_liter);
        if (liters <= 0) {
            toast("请填写当天用水量（电池按65升=1循环折算）");
            return false;
        }
        double revenue = ProfitCalc.r2(byMu ? mu * priceMu : liters * priceLiter);
        if (revenue <= 0) {
            toast(byMu ? "请填写每亩收费单价" : "请填写每升收费单价");
            return false;
        }
        double rate = num(R.id.et_rate);
        if (rate <= 0) {
            toast("汇率要大于0（基普/元）");
            return false;
        }
        EmployeeDbHelper edb = new EmployeeDbHelper(this);
        List<EmployeeDbHelper.Emp> on = edb.queryOnduty();
        edb.close();
        List<Double> cnList = new ArrayList<>();
        List<Double> laoList = new ArrayList<>();
        List<Double> commList = new ArrayList<>();
        double cnM = 0, laoK = 0;
        for (EmployeeDbHelper.Emp e : on) {
            if (e.country == 0) {
                cnList.add(e.salary);
                cnM += e.salary;
            } else {
                laoList.add(e.salary);
                laoK += e.salary;
            }
            commList.add(e.comm);
        }
        double[] cnArr = new double[cnList.size()];
        for (int i = 0; i < cnArr.length; i++) cnArr[i] = cnList.get(i);
        double[] laoArr = new double[laoList.size()];
        for (int i = 0; i < laoArr.length; i++) laoArr[i] = laoList.get(i);
        double[] commArr = new double[commList.size()];
        for (int i = 0; i < commArr.length; i++) commArr[i] = commList.get(i);
        double planes = num(R.id.et_planes);
        double travel = num(R.id.et_travel);
        double fuel = num(R.id.et_fuel);
        double toll = num(R.id.et_toll);
        double fine = num(R.id.et_fine);
        double other = num(R.id.et_other);

        ProfitCalc.R r;
        try {
            r = ProfitCalc.calc(mu, byMu, priceMu, liters, priceLiter, rate, cnArr, laoArr, commArr, planes,
                    travel, fuel, toll, fine, other);
        } catch (IllegalArgumentException ex) {
            toast(ex.getMessage());
            return false;
        }

        try {
            lastInput = new JSONObject();
            lastInput.put("date", sdf.format(cal.getTime()));
            lastInput.put("mu", mu);
            lastInput.put("byMu", byMu);
            lastInput.put("priceMu", priceMu);
            lastInput.put("liters", liters);
            lastInput.put("priceLiter", priceLiter);
            lastInput.put("rate", rate);
            lastInput.put("planes", planes);
            lastInput.put("cnCount", r.cnCount);
            lastInput.put("laoCount", r.laoCount);
            lastInput.put("cnMonthly", cnM);
            lastInput.put("laoKipMonthly", laoK);
            lastInput.put("commRate", r.commRate);
            lastInput.put("travel", r.travel);
            lastInput.put("fuel", r.fuel);
            lastInput.put("toll", r.toll);
            lastInput.put("fine", r.fine);
            lastInput.put("other", r.other);

            lastResult = new JSONObject();
            lastResult.put("revenue", r.revenue);
            lastResult.put("cnBase", r.cnBase);
            lastResult.put("laoBase", r.laoBase);
            lastResult.put("commission", r.commission);
            lastResult.put("planeDep", r.planeDep);
            lastResult.put("batteryDep", r.batteryDep);
            lastResult.put("cyclesUsed", r.cyclesUsed);
            lastResult.put("fixed", r.fixed);
            lastResult.put("travel", r.travel);
            lastResult.put("fuel", r.fuel);
            lastResult.put("toll", r.toll);
            lastResult.put("fine", r.fine);
            lastResult.put("other", r.other);
            lastResult.put("variable", r.variable);
            lastResult.put("profit", r.profit);
            lastResult.put("perMu", r.perMu);
            lastResult.put("margin", r.margin);

            getSharedPreferences("profit", MODE_PRIVATE).edit()
                    .putString("lastInput", lastInput.toString()).apply();
        } catch (Exception e) {
            toast("内部错误：" + e.getMessage());
            return false;
        }
        if (show) tvResult.setText(detailText(lastInput, lastResult));
        return true;
    }

    private static String f(double v) {
        return String.format(Locale.CHINA, "%.2f", v);
    }

    private String detailText(JSONObject in, JSONObject r) {
        StringBuilder s = new StringBuilder();
        s.append("日期：").append(in.optString("date")).append("\n");
        s.append("作业亩数：").append(f(in.optDouble("mu", 0))).append(" 亩\n");
        s.append("今日出勤：中国 ").append((int) in.optDouble("cnCount", 0))
                .append(" 人，老挝 ").append((int) in.optDouble("laoCount", 0)).append(" 人\n");
        boolean byMu = in.optBoolean("byMu", true);
        if (byMu) {
            s.append("营收（按亩）：").append(f(in.optDouble("mu", 0))).append("亩 × ")
                    .append(f(in.optDouble("priceMu", 0))).append("元 = ").append(f(r.optDouble("revenue", 0))).append(" 元\n");
        } else {
            s.append("营收（按水量）：").append(f(in.optDouble("liters", 0))).append("升 × ")
                    .append(f(in.optDouble("priceLiter", 0))).append("元 = ").append(f(r.optDouble("revenue", 0))).append(" 元\n");
        }
        s.append("\n── 固定成本 ──\n");
        s.append("中国员工底薪：").append(f(r.optDouble("cnBase", 0))).append(" 元\n");
        s.append("老挝员工底薪：").append(f(r.optDouble("laoBase", 0))).append(" 元（汇率 ")
                .append(f(in.optDouble("rate", 0))).append(" 基普/元）\n");
        s.append("员工提成：").append(f(r.optDouble("commission", 0))).append(" 元");
        if (in.has("commRate")) {
            s.append("（出勤员工提成合计 ").append(numStr(in.optDouble("commRate", 0))).append(" 元/亩 × ")
                    .append(f(in.optDouble("mu", 0))).append(" 亩）");
        }
        s.append("\n");
        s.append("飞机折旧：").append(f(r.optDouble("planeDep", 0))).append(" 元\n");
        s.append("电池折旧：").append(f(r.optDouble("batteryDep", 0)));
        if (r.has("cyclesUsed")) {
            s.append(" 元（用水量÷65 ≈ ").append(f(r.optDouble("cyclesUsed", 0))).append(" 循环）\n");
        } else {
            s.append(in.optDouble("cycles", 0) > 0 ? " 元（按实际循环）\n" : " 元（按亩数÷6估算）\n");
        }
        s.append("固定成本合计：").append(f(r.optDouble("fixed", 0))).append(" 元\n");
        s.append("\n── 变动成本 ──\n");
        s.append("差旅 ").append(f(r.optDouble("travel", 0)));
        s.append("  油费 ").append(f(r.optDouble("fuel", 0)));
        s.append("  过路 ").append(f(r.optDouble("toll", 0))).append("\n");
        s.append("罚款 ").append(f(r.optDouble("fine", 0)));
        s.append("  其他 ").append(f(r.optDouble("other", 0))).append("\n");
        s.append("变动成本合计：").append(f(r.optDouble("variable", 0))).append(" 元\n");
        s.append("\n── 结果 ──\n");
        s.append("真实利润：").append(f(r.optDouble("profit", 0))).append(" 元\n");
        s.append("每亩利润：").append(f(r.optDouble("perMu", 0))).append(" 元/亩\n");
        s.append("利润率：").append(f(r.optDouble("margin", 0))).append(" %\n");
        s.append("\n注：未含税费/平台抽成/保险/维修保养/房租管理/车辆折旧等公共费用");
        return s.toString();
    }

    private void save() {
        if (!compute(true)) return;
        try {
            db.insert(lastInput.getString("date"), lastInput.getDouble("mu"),
                    lastResult.getDouble("revenue"), lastResult.getDouble("fixed"),
                    lastResult.getDouble("variable"), lastResult.getDouble("profit"),
                    lastInput.toString(), lastResult.toString());
            toast("已保存到核算历史");
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    private void history() {
        final List<ProfitDbHelper.PRec> list = db.queryAll();
        if (list.isEmpty()) {
            toast("还没有保存过核算记录");
            return;
        }
        double totalProfit = 0, totalMu = 0;
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            ProfitDbHelper.PRec p = list.get(i);
            totalProfit += p.profit;
            totalMu += p.mu;
            items[i] = p.date + "　利润 " + f(p.profit) + " 元　" + f(p.mu) + " 亩";
        }
        new AlertDialog.Builder(this)
                .setTitle("核算历史　累计利润 " + f(totalProfit) + " 元 / " + f(totalMu) + " 亩")
                .setItems(items, (d, which) -> showRecord(list.get(which)))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showRecord(final ProfitDbHelper.PRec p) {
        try {
            final JSONObject in = new JSONObject(p.input);
            JSONObject r = new JSONObject(p.result);
            new AlertDialog.Builder(this)
                    .setTitle("核算详情")
                    .setMessage(detailText(in, r))
                    .setPositiveButton("载入表单", (d, w) -> loadInput(in))
                    .setNeutralButton("删除", (d, w) -> {
                        db.delete(p.id);
                        toast("已删除");
                    })
                    .setNegativeButton("关闭", null)
                    .show();
        } catch (Exception e) {
            toast("记录损坏：" + e.getMessage());
        }
    }

    private static String numStr(double v) {
        if (v == Math.rint(v) && !Double.isInfinite(v)) return String.valueOf((long) v);
        return String.format(Locale.CHINA, "%.2f", v);
    }

    private void loadInput(JSONObject in) {
        applyInput(in, true);
        compute(true);
        toast("已载入（员工底薪按当前出勤名册汇总）");
    }

    private void applyInput(JSONObject in, boolean withDate) {
        if (withDate) {
            try {
                cal.setTime(sdf.parse(in.optString("date", sdf.format(new Date()))));
            } catch (Exception ignored) {
            }
            btnDate.setText("日期：" + sdf.format(cal.getTime()));
        }
        RadioGroup rg = findViewById(R.id.rg_mode);
        rg.check(in.optBoolean("byMu", true) ? R.id.rb_mu : R.id.rb_water);
        et(R.id.et_mu).setText(numStr(in.optDouble("mu", 0)));
        et(R.id.et_price_mu).setText(numStr(in.optDouble("priceMu", 0)));
        et(R.id.et_liters).setText(numStr(in.optDouble("liters", 0)));
        et(R.id.et_price_liter).setText(numStr(in.optDouble("priceLiter", 0)));
        et(R.id.et_rate).setText(numStr(in.optDouble("rate", 3400)));
        et(R.id.et_planes).setText(numStr(in.optDouble("planes", 0)));
        et(R.id.et_travel).setText(numStr(in.optDouble("travel", 0)));
        et(R.id.et_fuel).setText(numStr(in.optDouble("fuel", 0)));
        et(R.id.et_toll).setText(numStr(in.optDouble("toll", 0)));
        et(R.id.et_fine).setText(numStr(in.optDouble("fine", 0)));
        et(R.id.et_other).setText(numStr(in.optDouble("other", 0)));
    }

    private void exportExcel() {
        List<ProfitDbHelper.PRec> list = db.queryAll();
        if (list.isEmpty()) {
            toast("还没有保存过核算记录");
            return;
        }
        try {
            File dir = new File(getCacheDir(), "export");
            if (!dir.exists()) dir.mkdirs();
            String name = "飞防利润核算_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".xlsx";
            File file = new File(dir, name);
            List<Object[]> rows = new ArrayList<>();
            rows.add(new Object[]{"日期", "收费方式", "作业亩数", "营收", "中国员工底薪", "老挝员工底薪",
                    "员工提成", "飞机折旧", "电池折旧", "固定成本合计", "差旅费", "油费", "过路费", "罚款",
                    "其他直接费用", "变动成本合计", "真实利润", "每亩利润", "利润率%"});
            for (ProfitDbHelper.PRec p : list) {
                JSONObject in = new JSONObject(p.input);
                JSONObject r = new JSONObject(p.result);
                rows.add(new Object[]{
                        p.date,
                        in.optBoolean("byMu", true) ? "按亩" : "按水量",
                        p.mu,
                        p.revenue,
                        r.optDouble("cnBase", 0),
                        r.optDouble("laoBase", 0),
                        r.optDouble("commission", 0),
                        r.optDouble("planeDep", 0),
                        r.optDouble("batteryDep", 0),
                        p.fixed,
                        r.optDouble("travel", 0),
                        r.optDouble("fuel", 0),
                        r.optDouble("toll", 0),
                        r.optDouble("fine", 0),
                        r.optDouble("other", 0),
                        p.variable,
                        p.profit,
                        r.optDouble("perMu", 0),
                        r.optDouble("margin", 0)});
            }
            XlsxWriter.write(file, "利润核算", rows);

            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, name);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(send, 0)) {
                grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(send, "导出利润核算Excel（可存到文档/WPS/微信）"));
        } catch (Exception ex) {
            toast("导出失败：" + ex.getMessage());
        }
    }
}
