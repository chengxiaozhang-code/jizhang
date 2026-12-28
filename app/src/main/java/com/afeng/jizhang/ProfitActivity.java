package com.afeng.jizhang;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 飞防利润核算 v1.9：
 * 中国/老挝员工可逐人添加，各自填写姓名与月底薪；提成仍为中国1元/亩、老挝0.5元/亩。
 * 电池固定65升=1循环、3.87元/循环，按当天用水量自动计算，不再手填循环。
 * 旧核算历史、旧记住参数自动转成逐人员工格式。
 */
public class ProfitActivity extends AppCompatActivity {

    private ProfitDbHelper db;
    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
    private Button btnDate;
    private TextView tvResult;
    private LinearLayout llCnStaff;
    private LinearLayout llLaoStaff;
    private JSONObject lastInput;
    private JSONObject lastResult;

    private static class StaffData {
        JSONArray arr = new JSONArray();
        List<Double> values = new ArrayList<>();

        double[] salaries() {
            double[] a = new double[values.size()];
            for (int i = 0; i < values.size(); i++) a[i] = values.get(i);
            return a;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profit);
        db = new ProfitDbHelper(this);
        tvResult = findViewById(R.id.tv_result);
        llCnStaff = findViewById(R.id.ll_cn_staff);
        llLaoStaff = findViewById(R.id.ll_lao_staff);
        btnDate = findViewById(R.id.btn_p_date);
        btnDate.setText("日期：" + sdf.format(cal.getTime()));
        btnDate.setOnClickListener(v -> new DatePickerDialog(this,
                (dp, y, m, d) -> {
                    cal.set(y, m, d);
                    btnDate.setText("日期：" + sdf.format(cal.getTime()));
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show());
        findViewById(R.id.btn_add_cn).setOnClickListener(v -> addStaff(false, "", 0));
        findViewById(R.id.btn_add_lao).setOnClickListener(v -> addStaff(true, "", 0));
        findViewById(R.id.btn_calc).setOnClickListener(v -> compute(true));
        findViewById(R.id.btn_save).setOnClickListener(v -> save());
        findViewById(R.id.btn_history).setOnClickListener(v -> history());
        findViewById(R.id.btn_p_export).setOnClickListener(v -> exportExcel());

        SharedPreferences sp = getSharedPreferences("profit", MODE_PRIVATE);
        String last = sp.getString("lastInput", null);
        if (last != null) {
            try {
                applyInput(new JSONObject(last), false);
            } catch (Exception ignored) {
            }
        }
        if (llCnStaff.getChildCount() == 0) addStaff(false, "", 0);
        if (llLaoStaff.getChildCount() == 0) addStaff(true, "", 0);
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

    private void addStaff(boolean lao, String name, double salary) {
        final LinearLayout box = lao ? llLaoStaff : llCnStaff;
        View row = getLayoutInflater().inflate(R.layout.item_staff, box, false);
        EditText etName = row.findViewById(R.id.et_staff_name);
        EditText etSalary = row.findViewById(R.id.et_staff_salary);
        etName.setText(name);
        etSalary.setHint(lao ? "月底薪（基普）" : "月底薪（元）");
        if (salary > 0) etSalary.setText(numStr(salary));
        row.findViewById(R.id.btn_staff_delete).setOnClickListener(v -> box.removeView(row));
        box.addView(row);
    }

    private StaffData collectStaff(boolean lao) throws Exception {
        LinearLayout box = lao ? llLaoStaff : llCnStaff;
        StaffData data = new StaffData();
        for (int i = 0; i < box.getChildCount(); i++) {
            View row = box.getChildAt(i);
            String name = ((EditText) row.findViewById(R.id.et_staff_name)).getText().toString().trim();
            String salaryText = ((EditText) row.findViewById(R.id.et_staff_salary)).getText().toString().trim();
            if (name.isEmpty() && salaryText.isEmpty()) continue;
            double salary;
            try {
                salary = salaryText.isEmpty() ? 0 : Double.parseDouble(salaryText);
            } catch (Exception e) {
                throw new Exception((lao ? "老挝" : "中国") + "员工第" + (i + 1) + "行底薪格式不对");
            }
            if (salary < 0) throw new Exception("员工底薪不能小于0");
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("salary", salary);
            data.arr.put(o);
            data.values.add(salary);
        }
        return data;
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
        double revenue = ProfitCalc.r2(byMu ? mu * priceMu : liters * priceLiter);
        if (revenue <= 0) {
            toast(byMu ? "请填写每亩收费单价" : "请填写实际用水量和每升单价");
            return false;
        }
        if (liters <= 0) {
            toast("电池固定65升=1循环，请填写当天实际用水量");
            return false;
        }
        double rate = num(R.id.et_rate);
        if (rate <= 0) {
            toast("汇率要大于0（基普/元）");
            return false;
        }
        final StaffData cn;
        final StaffData lao;
        try {
            cn = collectStaff(false);
            lao = collectStaff(true);
        } catch (Exception e) {
            toast(e.getMessage());
            return false;
        }
        double planes = num(R.id.et_planes);
        ProfitCalc.R rr = ProfitCalc.calc(mu, byMu, priceMu, liters, priceLiter, rate,
                cn.salaries(), lao.salaries(), planes,
                num(R.id.et_travel), num(R.id.et_fuel), num(R.id.et_toll),
                num(R.id.et_fine), num(R.id.et_other));
        try {
            lastInput = new JSONObject();
            lastInput.put("date", sdf.format(cal.getTime()));
            lastInput.put("mu", mu);
            lastInput.put("byMu", byMu);
            lastInput.put("priceMu", priceMu);
            lastInput.put("liters", liters);
            lastInput.put("priceLiter", priceLiter);
            lastInput.put("staffCn", cn.arr);
            lastInput.put("staffLao", lao.arr);
            lastInput.put("cnCount", rr.cnCount);
            lastInput.put("laoCount", rr.laoCount);
            lastInput.put("rate", rate);
            lastInput.put("planes", planes);
            lastInput.put("cycles", rr.cyclesUsed);
            lastInput.put("travel", rr.travel);
            lastInput.put("fuel", rr.fuel);
            lastInput.put("toll", rr.toll);
            lastInput.put("fine", rr.fine);
            lastInput.put("other", rr.other);

            lastResult = new JSONObject();
            lastResult.put("revenue", rr.revenue);
            lastResult.put("cnBase", rr.cnBase);
            lastResult.put("laoBase", rr.laoBase);
            lastResult.put("commission", rr.commission);
            lastResult.put("planeDep", rr.planeDep);
            lastResult.put("batteryDep", rr.batteryDep);
            lastResult.put("batteryBasis", "water65");
            lastResult.put("fixed", rr.fixed);
            lastResult.put("travel", rr.travel);
            lastResult.put("fuel", rr.fuel);
            lastResult.put("toll", rr.toll);
            lastResult.put("fine", rr.fine);
            lastResult.put("other", rr.other);
            lastResult.put("variable", rr.variable);
            lastResult.put("profit", rr.profit);
            lastResult.put("perMu", rr.perMu);
            lastResult.put("margin", rr.margin);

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

    private static String staffLines(JSONObject in, String key, boolean lao) {
        StringBuilder s = new StringBuilder();
        JSONArray arr = in.optJSONArray(key);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "");
                if (name.isEmpty()) name = (lao ? "老挝员工" : "中国员工") + (i + 1);
                s.append("　").append(name).append("：月底薪 ")
                        .append(numStr(o.optDouble("salary", 0)))
                        .append(lao ? " 基普\n" : " 元\n");
            }
        }
        return s.toString();
    }

    private String detailText(JSONObject in, JSONObject r) {
        StringBuilder s = new StringBuilder();
        s.append("日期：").append(in.optString("date")).append("\n");
        s.append("作业亩数：").append(f(in.optDouble("mu", 0))).append(" 亩\n");
        boolean byMu = in.optBoolean("byMu", true);
        if (byMu) {
            s.append("营收（按亩）：").append(f(in.optDouble("mu", 0))).append("亩 × ")
                    .append(f(in.optDouble("priceMu", 0))).append("元 = ").append(f(r.optDouble("revenue", 0))).append(" 元\n");
        } else {
            s.append("营收（按水量）：").append(f(in.optDouble("liters", 0))).append("升 × ")
                    .append(f(in.optDouble("priceLiter", 0))).append("元 = ").append(f(r.optDouble("revenue", 0))).append(" 元\n");
        }
        s.append("\n── 固定成本 ──\n");
        s.append("中国员工（").append(in.optInt("cnCount", 0)).append("人）\n");
        if (in.optJSONArray("staffCn") != null) s.append(staffLines(in, "staffCn", false));
        else s.append("　每人月底薪 ").append(numStr(in.optDouble("cnSalary", 0))).append(" 元\n");
        s.append("中国员工底薪：").append(f(r.optDouble("cnBase", 0))).append(" 元\n");
        s.append("老挝员工（").append(in.optInt("laoCount", 0)).append("人）\n");
        if (in.optJSONArray("staffLao") != null) s.append(staffLines(in, "staffLao", true));
        else s.append("　每人月底薪 ").append(numStr(in.optDouble("laoKip", 0))).append(" 基普\n");
        s.append("老挝员工底薪：").append(f(r.optDouble("laoBase", 0))).append(" 元（汇率 ")
                .append(f(in.optDouble("rate", 0))).append(" 基普/元）\n");
        s.append("员工提成：").append(f(r.optDouble("commission", 0))).append(" 元\n");
        s.append("飞机折旧：").append(f(r.optDouble("planeDep", 0))).append(" 元\n");
        s.append("电池折旧：").append(f(r.optDouble("batteryDep", 0))).append(" 元");
        if ("water65".equals(r.optString("batteryBasis", ""))) {
            s.append("（").append(f(in.optDouble("cycles", 0))).append("循环 = ")
                    .append(f(in.optDouble("liters", 0))).append("升÷65）\n");
        } else {
            s.append(in.optDouble("cycles", 0) > 0 ? "（旧记录：按实际循环）\n" : "（旧记录：按亩数估算）\n");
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
        toast("已载入，可修改后重新计算");
    }

    private void applyStaffArray(JSONObject in, String key, boolean lao) {
        JSONArray arr = in.optJSONArray(key);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) addStaff(lao, o.optString("name", ""), o.optDouble("salary", 0));
            }
            return;
        }
        int count = (int) Math.round(in.optDouble(lao ? "laoCount" : "cnCount", 0));
        double salary = in.optDouble(lao ? "laoKip" : "cnSalary", 0);
        for (int i = 0; i < count; i++) addStaff(lao, "", salary);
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
        llCnStaff.removeAllViews();
        llLaoStaff.removeAllViews();
        applyStaffArray(in, "staffCn", false);
        applyStaffArray(in, "staffLao", true);
        if (llCnStaff.getChildCount() == 0) addStaff(false, "", 0);
        if (llLaoStaff.getChildCount() == 0) addStaff(true, "", 0);
        et(R.id.et_rate).setText(numStr(in.optDouble("rate", 3400)));
        et(R.id.et_planes).setText(numStr(in.optDouble("planes", 0)));
        et(R.id.et_travel).setText(numStr(in.optDouble("travel", 0)));
        et(R.id.et_fuel).setText(numStr(in.optDouble("fuel", 0)));
        et(R.id.et_toll).setText(numStr(in.optDouble("toll", 0)));
        et(R.id.et_fine).setText(numStr(in.optDouble("fine", 0)));
        et(R.id.et_other).setText(numStr(in.optDouble("other", 0)));
    }

    private static String staffCell(JSONObject in, String key, boolean lao) {
        JSONArray arr = in.optJSONArray(key);
        if (arr == null) {
            int count = (int) Math.round(in.optDouble(lao ? "laoCount" : "cnCount", 0));
            double salary = in.optDouble(lao ? "laoKip" : "cnSalary", 0);
            return count + "人×" + numStr(salary) + (lao ? "基普" : "元");
        }
        if (arr.length() == 0) return "无";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (s.length() > 0) s.append("；");
            String name = o.optString("name", "");
            if (name.isEmpty()) name = (lao ? "老挝" : "中国") + (i + 1);
            s.append(name).append("(").append(numStr(o.optDouble("salary", 0)))
                    .append(lao ? "基普)" : "元)");
        }
        return s.toString();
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
            rows.add(new Object[]{"日期", "收费方式", "作业亩数", "中国员工（姓名/月薪）", "老挝员工（姓名/月薪）",
                    "营收", "中国员工底薪", "老挝员工底薪", "员工提成", "飞机折旧", "电池折旧", "固定成本合计",
                    "差旅费", "油费", "过路费", "罚款", "其他直接费用", "变动成本合计", "真实利润", "每亩利润", "利润率%"});
            for (ProfitDbHelper.PRec p : list) {
                JSONObject in = new JSONObject(p.input);
                JSONObject r = new JSONObject(p.result);
                rows.add(new Object[]{
                        p.date,
                        in.optBoolean("byMu", true) ? "按亩" : "按水量",
                        p.mu,
                        staffCell(in, "staffCn", false),
                        staffCell(in, "staffLao", true),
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
            startActivity(Intent.createChooser(send, "导出利润核算Excel（含逐人员工明细）"));
        } catch (Exception ex) {
            toast("导出失败：" + ex.getMessage());
        }
    }
}
