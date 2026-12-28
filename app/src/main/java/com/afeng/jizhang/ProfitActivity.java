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
 * 飞防单次作业真实利润核算（最终版规则）
 * 单次真实利润 = 客户营收 - 当天固定成本 - 当天变动成本
 * 常量：飞机 34000/2年/365天=46.58元/架/天；电池 5800/1500循环=3.87元/循环，6亩/循环；
 * 提成：中国员工1元/亩、老挝员工0.5元/亩；底薪按月30天折算；老挝底薪按当日锁定汇率折人民币。
 * 金额逐项保留两位小数后求和，与规则示例一致。
 * v1.6：自动记住上次参数；历史标题显示累计利润/累计亩数。
 */
public class ProfitActivity extends AppCompatActivity {

    private static final double PLANE_DAY = 46.58;
    private static final double BATTERY_CYCLE = 3.87;
    private static final double MU_PER_CYCLE = 6.0;

    private ProfitDbHelper db;
    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
    private Button btnDate;
    private TextView tvResult;
    private JSONObject lastInput;
    private JSONObject lastResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profit);
        db = new ProfitDbHelper(this);
        tvResult = findViewById(R.id.tv_result);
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

        SharedPreferences sp = getSharedPreferences("profit", MODE_PRIVATE);
        String last = sp.getString("lastInput", null);
        if (last != null) {
            try {
                applyInput(new JSONObject(last), false);
            } catch (Exception ignored) {
            }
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

    private static double r2(double x) {
        return Math.round(x * 100.0) / 100.0;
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
        double revenue = r2(byMu ? mu * priceMu : liters * priceLiter);
        if (revenue <= 0) {
            toast(byMu ? "请填写每亩收费单价" : "请填写实际用水量和每升单价");
            return false;
        }
        double rate = num(R.id.et_rate);
        if (rate <= 0) {
            toast("汇率要大于0（基普/元）");
            return false;
        }
        double cnCount = num(R.id.et_cn_count);
        double cnSalary = num(R.id.et_cn_salary);
        double laoCount = num(R.id.et_lao_count);
        double laoKip = num(R.id.et_lao_salary);
        double planes = num(R.id.et_planes);
        double cycles = num(R.id.et_cycles);

        double cnBase = r2(cnCount * cnSalary / 30.0);
        double laoBase = r2(laoCount * (laoKip / rate) / 30.0);
        double commission = r2(mu * cnCount * 1.0 + mu * laoCount * 0.5);
        double planeDep = r2(planes * PLANE_DAY);
        boolean cyclesByMu = cycles <= 0;
        double batteryDep = r2((cyclesByMu ? mu / MU_PER_CYCLE : cycles) * BATTERY_CYCLE);
        double fixed = r2(cnBase + laoBase + commission + planeDep + batteryDep);

        double travel = r2(num(R.id.et_travel));
        double fuel = r2(num(R.id.et_fuel));
        double toll = r2(num(R.id.et_toll));
        double fine = r2(num(R.id.et_fine));
        double other = r2(num(R.id.et_other));
        double variable = r2(travel + fuel + toll + fine + other);

        double profit = r2(revenue - fixed - variable);
        double perMu = r2(profit / mu);
        double margin = r2(profit / revenue * 100.0);

        try {
            lastInput = new JSONObject();
            lastInput.put("date", sdf.format(cal.getTime()));
            lastInput.put("mu", mu);
            lastInput.put("byMu", byMu);
            lastInput.put("priceMu", priceMu);
            lastInput.put("liters", liters);
            lastInput.put("priceLiter", priceLiter);
            lastInput.put("cnCount", cnCount);
            lastInput.put("cnSalary", cnSalary);
            lastInput.put("laoCount", laoCount);
            lastInput.put("laoKip", laoKip);
            lastInput.put("rate", rate);
            lastInput.put("planes", planes);
            lastInput.put("cycles", cycles);
            lastInput.put("travel", travel);
            lastInput.put("fuel", fuel);
            lastInput.put("toll", toll);
            lastInput.put("fine", fine);
            lastInput.put("other", other);

            lastResult = new JSONObject();
            lastResult.put("revenue", revenue);
            lastResult.put("cnBase", cnBase);
            lastResult.put("laoBase", laoBase);
            lastResult.put("commission", commission);
            lastResult.put("planeDep", planeDep);
            lastResult.put("batteryDep", batteryDep);
            lastResult.put("fixed", fixed);
            lastResult.put("travel", travel);
            lastResult.put("fuel", fuel);
            lastResult.put("toll", toll);
            lastResult.put("fine", fine);
            lastResult.put("other", other);
            lastResult.put("variable", variable);
            lastResult.put("profit", profit);
            lastResult.put("perMu", perMu);
            lastResult.put("margin", margin);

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
        s.append("员工提成：").append(f(r.optDouble("commission", 0))).append(" 元\n");
        s.append("飞机折旧：").append(f(r.optDouble("planeDep", 0))).append(" 元\n");
        s.append("电池折旧：").append(f(r.optDouble("batteryDep", 0)));
        s.append(in.optDouble("cycles", 0) > 0 ? " 元（按实际循环）\n" : " 元（按亩数÷6估算）\n");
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
        et(R.id.et_cn_count).setText(numStr(in.optDouble("cnCount", 0)));
        et(R.id.et_cn_salary).setText(numStr(in.optDouble("cnSalary", 0)));
        et(R.id.et_lao_count).setText(numStr(in.optDouble("laoCount", 0)));
        et(R.id.et_lao_salary).setText(numStr(in.optDouble("laoKip", 0)));
        et(R.id.et_rate).setText(numStr(in.optDouble("rate", 3400)));
        et(R.id.et_planes).setText(numStr(in.optDouble("planes", 0)));
        et(R.id.et_cycles).setText(numStr(in.optDouble("cycles", 0)));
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
