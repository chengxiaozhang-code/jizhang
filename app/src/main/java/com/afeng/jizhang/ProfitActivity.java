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

import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * 飞防单次作业真实利润核算（v3.0）
 * 单次真实利润 = 客户营收 - 当天固定成本 - 当天变动成本
 * - 每个输入项下面都有填写提示；按收费方式动态提示“必填/不用填”。
 * - 进入页面、改日期、点“重新从记账本带入”时，自动把记账本当天（同一天）的支出按内容关键词填入变动成本：
 *   含“油”→油费；含“过路/高速/路费/收费站”→过路费；含“罚”→罚款；含“差旅/出差”→差旅费；其余→其他直接费用。
 *   收入不进变动成本（营收按亩数×每亩单价 或 水量×每升单价算）。
 * - 电池：65 升=1循环，1循环 4 元（用水量必填）。
 * - 员工名册：底薪=出勤者月薪合计÷30；提成=亩数×每个出勤员工自己的提成（元/亩）相加。
 */
public class ProfitActivity extends AppCompatActivity {

    private ProfitDbHelper db;
    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
    private Button btnDate;
    private TextView tvResult;
    private TextView tvEmpSummary;
    private TextView tvBookSummary;
    private JSONObject lastInput;
    private JSONObject lastResult;
    private boolean suppressRateRefill = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profit);
        db = new ProfitDbHelper(this);
        tvResult = findViewById(R.id.tv_result);
        tvEmpSummary = findViewById(R.id.tv_emp_summary);
        tvBookSummary = findViewById(R.id.tv_book_summary);
        btnDate = findViewById(R.id.btn_p_date);
        btnDate.setText("日期：" + sdf.format(cal.getTime()));
        btnDate.setOnClickListener(v -> new DatePickerDialog(this,
                (dp, y, m, d) -> {
                    cal.set(y, m, d);
                    btnDate.setText("日期：" + sdf.format(cal.getTime()));
                    autoFillFromBook();
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show());
        RadioGroup rgMode = findViewById(R.id.rg_mode);
        rgMode.setOnCheckedChangeListener((g, id) -> updateModeHints());
        // v3.1：改了汇率（老币→人民币）就按新汇率重新折算记账本里的老币支出
        et(R.id.et_rate).addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (!suppressRateRefill) { if (fillStart != null && fillEnd != null) autoFillRange(fillStart, fillEnd); else autoFillFromBook(); }
            }
        });
        findViewById(R.id.btn_book_reload).setOnClickListener(v -> showRangePicker());
        findViewById(R.id.btn_calc).setOnClickListener(v -> compute(true));
        findViewById(R.id.btn_save).setOnClickListener(v -> save());
        findViewById(R.id.btn_history).setOnClickListener(v -> history());
        findViewById(R.id.btn_p_summary).setOnClickListener(v -> showSummary());
        findViewById(R.id.btn_p_export).setOnClickListener(v -> exportExcel());
        findViewById(R.id.btn_emp).setOnClickListener(v ->
                startActivity(new Intent(this, EmployeeActivity.class)));

        updateModeHints();
        TextView hRate = findViewById(R.id.tv_hint_rate);
        hRate.setText("老挝员工底薪、以及记账本里的老币（基普）支出，都按这个汇率折成人民币（基普÷汇率）。没有老挝员工也没记老币时不用改，保持 3400 就行；改这个数会自动重算变动成本；不能填 0。");

        SharedPreferences sp = getSharedPreferences("profit", MODE_PRIVATE);
        String last = sp.getString("lastInput", null);
        if (last != null) {
            try {
                applyInput(new JSONObject(last), false);
            } catch (Exception ignored) {
            }
        }
        // 进入页面：自动把记账本当天每一笔支出填进变动成本
        autoFillFromBook();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateEmpSummary();
    }

    /** 按收费方式动态更新提示：哪个必填、哪个不用填。 */
    private void updateModeHints() {
        RadioGroup rg = findViewById(R.id.rg_mode);
        boolean byMu = rg.getCheckedRadioButtonId() != R.id.rb_water;
        TextView hMode = findViewById(R.id.tv_hint_mode);
        TextView hPriceMu = findViewById(R.id.tv_hint_price_mu);
        TextView hLiters = findViewById(R.id.tv_hint_liters);
        TextView hPriceLiter = findViewById(R.id.tv_hint_price_liter);
        if (byMu) {
            hMode.setText("已选「按亩收费」：下面「每亩收费单价」必填；「每升收费单价」不用填（留空就行）。");
            hPriceMu.setText("必填：一亩收客户多少钱（元/亩），例如 12。");
            hPriceLiter.setText("不用填：现在是按亩收费，这一栏留空就行。");
            hLiters.setText("必填：当天实际用了多少升水（打一桶算一桶）。电池按 65 升=1 循环、1 循环 4 元自动算，哪种收费方式都要填。");
        } else {
            hMode.setText("已选「按水量收费」：下面「每升收费单价」必填；「每亩收费单价」不用填（留空就行）。");
            hPriceMu.setText("不用填：现在是按水量收费，这一栏留空就行。");
            hPriceLiter.setText("必填：一升水收客户多少钱（元/升），例如 12。");
            hLiters.setText("必填：当天实际用了多少升水（打一桶算一桶）。既用来算营收，也按 65 升=1 循环、1 循环 4 元算电池折旧。");
        }
    }

    /**
     * 记账本内容分类：0差旅 1油费 2过路 3罚款 4其他。
     */
    static int classifyBookContent(String content) {
        String s = content == null ? "" : content;
        if (s.contains("油")) return 1;
        if (s.contains("过路") || s.contains("高速") || s.contains("路费") || s.contains("收费站")) return 2;
        if (s.contains("罚")) return 3;
        if (s.contains("差旅") || s.contains("出差")) return 0;
        return 4;
    }

    private String fillStart, fillEnd;

    /** v3.12：点「重新从记账本带入」先选 起始日期～结束日期，范围内每一笔支出按内容分类带入。 */
    private void showRangePicker() {
        final String def = sdf.format(cal.getTime());
        final String[] range = {fillStart != null ? fillStart : def, fillEnd != null ? fillEnd : (fillStart != null ? fillStart : def)};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (getResources().getDisplayMetrics().density * 20);
        box.setPadding(pad, pad / 2, pad, 0);
        final TextView tvStart = new TextView(this);
        final TextView tvEnd = new TextView(this);
        tvStart.setTextSize(16);
        tvEnd.setTextSize(16);
        tvStart.setPadding(0, pad / 2, 0, pad / 2);
        tvEnd.setPadding(0, pad / 2, 0, pad / 2);
        tvStart.setBackgroundResource(R.drawable.bg_note_box);
        tvEnd.setBackgroundResource(R.drawable.bg_note_box);
        final Runnable refresh = () -> {
            tvStart.setText("起始日期：" + range[0]);
            tvEnd.setText("结束日期：" + range[1]);
        };
        refresh.run();
        tvStart.setOnClickListener(v -> openDatePicker(range[0], d -> { range[0] = d; refresh.run(); }));
        tvEnd.setOnClickListener(v -> openDatePicker(range[1], d -> { range[1] = d; refresh.run(); }));
        box.addView(tvStart);
        box.addView(tvEnd);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("选择带入记账本的日期范围")
                .setView(box)
                .setPositiveButton("带入", null)
                .setNegativeButton("取消", null)
                .create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (range[0].compareTo(range[1]) > 0) {
                toast("起始日期不能晚于结束日期");
                return;
            }
            dlg.dismiss();
            fillStart = range[0];
            fillEnd = range[1];
            autoFillRange(fillStart, fillEnd);
            toast(range[0].equals(range[1]) ? ("已按 " + range[0] + " 的记账本带入变动成本")
                    : ("已按 " + range[0] + " 至 " + range[1] + " 的记账本带入变动成本"));
        });
    }

    private interface DateCb {
        void onPick(String date);
    }

    private void openDatePicker(String init, DateCb cb) {
        Calendar c = Calendar.getInstance();
        try {
            c.setTime(sdf.parse(init));
        } catch (Exception ignored) {
        }
        new DatePickerDialog(this, (dp, y, m, d) -> {
            Calendar picked = Calendar.getInstance();
            picked.set(y, m, d);
            cb.onPick(sdf.format(picked.getTime()));
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    /** 把记账本当天（当前所选日期）的每一笔支出按内容分类，自动填进变动成本 5 项。 */
    private void autoFillFromBook() {
        String date = sdf.format(cal.getTime());
        fillStart = date;
        fillEnd = date;
        autoFillRange(date, date);
    }

    /** v3.12：把记账本 start～end（含首尾）的每一笔支出按内容分类，填入变动成本 5 项。老币支出按汇率折人民币。 */
    private void autoFillRange(String start, String end) {
        String date = start.equals(end) ? start : (start + " 至 " + end);
        double rate = num(R.id.et_rate);
        if (rate <= 0) rate = 3400;
        DbHelper h = new DbHelper(this);
        List<Entry> list = h.queryByDateRange(start, end);
        h.close();
        // 0差旅 1油费 2过路 3罚款 4其他
        double[] yuan = new double[5];
        double[] lakOrig = new double[5];
        int[] lakCnt = new int[5];
        int expCnt = 0, incCnt = 0;
        for (Entry e : list) {
            if (e.type == 1) {
                incCnt++;
                continue;
            }
            expCnt++;
            int c = classifyBookContent(e.content);
            if (e.cur == 1) {
                yuan[c] += e.amount / rate;
                lakOrig[c] += e.amount;
                lakCnt[c]++;
            } else {
                yuan[c] += e.amount;
            }
        }
        for (int i = 0; i < 5; i++) yuan[i] = ProfitCalc.r2(yuan[i]);
        double travel = yuan[0], fuel = yuan[1], toll = yuan[2], fine = yuan[3], other = yuan[4];
        et(R.id.et_travel).setText(numStr(travel));
        et(R.id.et_fuel).setText(numStr(fuel));
        et(R.id.et_toll).setText(numStr(toll));
        et(R.id.et_fine).setText(numStr(fine));
        et(R.id.et_other).setText(numStr(other));

        StringBuilder sb = new StringBuilder();
        if (list.isEmpty()) {
            sb.append("记账本 ").append(date).append(" 还没有记账：变动成本 5 项先都按 0，可以直接手填。");
        } else {
            int lakTotal = 0;
            double lakTotalAmt = 0;
            for (int i = 0; i < 5; i++) {
                lakTotal += lakCnt[i];
                lakTotalAmt += lakOrig[i];
            }
            double total = ProfitCalc.r2(travel + fuel + toll + fine + other);
            sb.append("已从记账本带入 ").append(date).append(" 的支出 ").append(expCnt).append(" 笔，折人民币共 ")
                    .append(numStr(total)).append(" 元");
            if (lakTotal > 0) {
                sb.append("（其中老币 ").append(lakTotal).append(" 笔共 ").append(numStr(ProfitCalc.r2(lakTotalAmt)))
                        .append(" 基普，按汇率 ").append(numStr(rate)).append(" 折成人民币）");
            }
            sb.append("：差旅 ").append(numStr(travel)).append("、油费 ").append(numStr(fuel))
                    .append("、过路 ").append(numStr(toll)).append("、罚款 ").append(numStr(fine))
                    .append("、其他 ").append(numStr(other)).append("。\n");
            sb.append("分类规则（按记账内容里的字自动认）：带“油”→油费；带“过路/高速/路费/收费站”→过路费；带“罚”→罚款；带“差旅/出差”→差旅费；其余→其他。自动带入后可以手改。");
            if (incCnt > 0) {
                sb.append("\n另有 ").append(incCnt).append(" 笔收入不计入变动成本（营收按上面的亩数/水量单价算）。");
            }
        }
        tvBookSummary.setText(sb.toString());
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

    private void setFieldError(int etId, String msg) {
        View p = (View) et(etId).getParent();
        if (p instanceof TextInputLayout) ((TextInputLayout) p).setError(msg);
    }

    private void clearFieldErrors() {
        int[] ids = {R.id.et_mu, R.id.et_price_mu, R.id.et_liters, R.id.et_price_liter,
                R.id.et_rate, R.id.et_planes, R.id.et_travel, R.id.et_fuel, R.id.et_toll,
                R.id.et_fine, R.id.et_other};
        for (int id : ids) setFieldError(id, null);
    }

    private boolean compute(boolean show) {
        clearFieldErrors();
        double mu = num(R.id.et_mu);
        if (mu <= 0) {
            setFieldError(R.id.et_mu, "请填当天作业亩数，例如 559");
            toast("请填写作业亩数");
            return false;
        }
        RadioGroup rg = findViewById(R.id.rg_mode);
        boolean byMu = rg.getCheckedRadioButtonId() == R.id.rb_mu;
        double priceMu = num(R.id.et_price_mu);
        double liters = num(R.id.et_liters);
        double priceLiter = num(R.id.et_price_liter);
        if (byMu) {
            if (priceMu <= 0) {
                setFieldError(R.id.et_price_mu, "按亩收费必填：每亩收多少钱");
                toast("请填写每亩收费单价");
                return false;
            }
        } else {
            if (priceLiter <= 0) {
                setFieldError(R.id.et_price_liter, "按水量收费必填：每升收多少钱");
                toast("请填写每升收费单价");
                return false;
            }
        }
        if (liters <= 0) {
            setFieldError(R.id.et_liters, "必填：当天用水升数（电池按65升=1循环）");
            toast("请填写当天用水量（电池按65升=1循环）");
            return false;
        }
        double rate = num(R.id.et_rate);
        if (rate <= 0) {
            setFieldError(R.id.et_rate, "汇率要大于0（基普/元）");
            toast("汇率要大于0（基普/元）");
            return false;
        }
        double planes = num(R.id.et_planes);
        if (planes < 0) {
            setFieldError(R.id.et_planes, "飞机架数不能为负");
            toast("飞机架数不能为负");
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
            lastInput.put("base", et(R.id.et_base).getText().toString().trim());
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
        if (!in.optString("base", "").isEmpty()) s.append("基地：").append(in.optString("base")).append("\n");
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
        double totalCost = r.optDouble("fixed", 0) + r.optDouble("variable", 0);
        double muVal = in.optDouble("mu", 0);
        s.append("总成本合计：").append(f(totalCost)).append(" 元（固定成本 ").append(f(r.optDouble("fixed", 0))).append(" + 变动成本 ").append(f(r.optDouble("variable", 0))).append("）\n");
        s.append("每亩成本：").append(muVal > 0 ? f(totalCost / muVal) : "0.00").append(" 元/亩（总成本 ÷ ").append(f(muVal)).append(" 亩）\n");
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

    // ---------- 基地汇总：按基地统计亩数、营收、总成本、利润 ----------

    private static String recBase(String inputJson) {
        try {
            return new JSONObject(inputJson).optString("base", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private void showSummary() {
        final List<ProfitDbHelper.PRec> list = db.queryAll();
        if (list.isEmpty()) {
            toast("还没有保存过核算记录");
            return;
        }
        TreeSet<String> months = new TreeSet<>();
        for (ProfitDbHelper.PRec p : list) {
            if (p.date != null && p.date.length() >= 7) months.add(p.date.substring(0, 7));
        }
        final String[] opts = new String[months.size() + 1];
        opts[0] = "全部记录";
        int idx = 1;
        for (String m : months) opts[idx++] = m + "（按这个月汇总）";
        new AlertDialog.Builder(this)
                .setTitle("基地汇总：先选统计范围")
                .setItems(opts, (d, which) -> showBaseSummary(list, which == 0 ? null : opts[which].substring(0, 7)))
                .setNegativeButton("取消", null)
                .show();
    }

    private void showBaseSummary(List<ProfitDbHelper.PRec> all, String month) {
        // base -> [次数, 亩数, 营收, 总成本, 利润]
        java.util.LinkedHashMap<String, double[]> map = new java.util.LinkedHashMap<>();
        for (ProfitDbHelper.PRec p : all) {
            if (month != null && (p.date == null || !p.date.startsWith(month))) continue;
            String b = recBase(p.input);
            if (b.isEmpty()) b = "未填基地";
            double[] v = map.get(b);
            if (v == null) {
                v = new double[5];
                map.put(b, v);
            }
            v[0]++;
            v[1] += p.mu;
            v[2] += p.revenue;
            v[3] += p.fixed + p.variable;
            v[4] += p.profit;
        }
        if (map.isEmpty()) {
            toast("这个范围没有核算记录");
            return;
        }
        List<java.util.Map.Entry<String, double[]>> entries = new ArrayList<>(map.entrySet());
        java.util.Collections.sort(entries, (a, b) -> Double.compare(b.getValue()[4], a.getValue()[4]));
        StringBuilder sb = new StringBuilder();
        sb.append("统计范围：").append(month == null ? "全部记录" : month).append("\n\n");
        double tCnt = 0, tMu = 0, tRev = 0, tCost = 0, tProfit = 0;
        for (java.util.Map.Entry<String, double[]> en : entries) {
            double[] v = en.getValue();
            tCnt += v[0];
            tMu += v[1];
            tRev += v[2];
            tCost += v[3];
            tProfit += v[4];
            sb.append("【").append(en.getKey()).append("】\n")
                    .append("核算 ").append((int) v[0]).append(" 次　总亩数 ").append(f(v[1])).append(" 亩\n")
                    .append("营收 ").append(f(v[2])).append(" 元　总成本 ").append(f(v[3])).append(" 元\n")
                    .append("利润 ").append(f(v[4])).append(" 元　每亩利润 ")
                    .append(v[1] > 0 ? f(v[4] / v[1]) : "0.00").append(" 元/亩\n\n");
        }
        sb.append("━━ 合计 ━━\n")
                .append("核算 ").append((int) tCnt).append(" 次　总亩数 ").append(f(tMu)).append(" 亩\n")
                .append("营收 ").append(f(tRev)).append(" 元　总成本 ").append(f(tCost)).append(" 元\n")
                .append("利润 ").append(f(tProfit)).append(" 元　每亩利润 ")
                .append(tMu > 0 ? f(tProfit / tMu) : "0.00").append(" 元/亩");
        new AlertDialog.Builder(this)
                .setTitle("基地汇总")
                .setMessage(sb.toString())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void history() {
        final List<ProfitDbHelper.PRec> list = db.queryAll();
        if (list.isEmpty()) {
            toast("还没有保存过核算记录");
            return;
        }
        TreeSet<String> bases = new TreeSet<>();
        TreeSet<String> months = new TreeSet<>();
        for (ProfitDbHelper.PRec p : list) {
            String b = recBase(p.input);
            if (!b.isEmpty()) bases.add(b);
            if (p.date != null && p.date.length() >= 7) months.add(p.date.substring(0, 7));
        }
        final String[] opts = {"全部记录", "按基地筛选", "按月份筛选"};
        new AlertDialog.Builder(this)
                .setTitle("核算历史：选择查看范围")
                .setItems(opts, (d, which) -> {
                    if (which == 0) showHistoryList(list, "全部记录");
                    else if (which == 1) {
                        if (bases.isEmpty()) { toast("还没有填过基地名字的记录"); return; }
                        final String[] ba = bases.toArray(new String[0]);
                        new AlertDialog.Builder(this).setTitle("选基地").setItems(ba, (dd, w) -> {
                            List<ProfitDbHelper.PRec> fl = new ArrayList<>();
                            for (ProfitDbHelper.PRec p : list) if (ba[w].equals(recBase(p.input))) fl.add(p);
                            showHistoryList(fl, "基地：" + ba[w]);
                        }).setNegativeButton("取消", null).show();
                    } else {
                        final String[] ma = months.toArray(new String[0]);
                        new AlertDialog.Builder(this).setTitle("选月份").setItems(ma, (dd, w) -> {
                            List<ProfitDbHelper.PRec> fl = new ArrayList<>();
                            for (ProfitDbHelper.PRec p : list) if (p.date != null && p.date.startsWith(ma[w])) fl.add(p);
                            showHistoryList(fl, "月份：" + ma[w]);
                        }).setNegativeButton("取消", null).show();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showHistoryList(List<ProfitDbHelper.PRec> list, String label) {
        double totalProfit = 0, totalMu = 0;
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            ProfitDbHelper.PRec p = list.get(i);
            totalProfit += p.profit;
            totalMu += p.mu;
            String baseName = recBase(p.input);
            items[i] = (baseName.isEmpty() ? "" : baseName + "　") + p.date + "　利润 " + f(p.profit) + " 元　" + f(p.mu) + " 亩";
        }
        new AlertDialog.Builder(this)
                .setTitle(label + "　累计利润 " + f(totalProfit) + " 元 / " + f(totalMu) + " 亩")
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
        tvBookSummary.setText("已载入历史记录：变动成本按当时保存的数，不覆盖。点「重新从记账本带入」可选择起始日期～结束日期，按范围恢复变动成本。");
        toast("已载入（员工底薪按当前出勤名册汇总）");
    }

    private void applyInput(JSONObject in, boolean withDate) {
        suppressRateRefill = true;
        if (withDate) {
            try {
                cal.setTime(sdf.parse(in.optString("date", sdf.format(new Date()))));
            } catch (Exception ignored) {
            }
            btnDate.setText("日期：" + sdf.format(cal.getTime()));
        }
        RadioGroup rg = findViewById(R.id.rg_mode);
        rg.check(in.optBoolean("byMu", true) ? R.id.rb_mu : R.id.rb_water);
        et(R.id.et_base).setText(in.optString("base", ""));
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
        suppressRateRefill = false;
        updateModeHints();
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
            rows.add(new Object[]{"基地", "日期", "收费方式", "作业亩数", "营收", "中国员工底薪", "老挝员工底薪",
                    "员工提成", "飞机折旧", "电池折旧", "固定成本合计", "差旅费", "油费", "过路费", "罚款",
                    "其他直接费用", "变动成本合计", "真实利润", "每亩利润", "利润率%"});
            for (ProfitDbHelper.PRec p : list) {
                JSONObject in = new JSONObject(p.input);
                JSONObject r = new JSONObject(p.result);
                rows.add(new Object[]{
                        in.optString("base", ""),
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
