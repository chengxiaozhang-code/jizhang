package com.afeng.jizhang;

/**
 * 飞防利润核算纯公式（无 Android 依赖，可本地测试）。
 * v1.9：员工逐人底薪数组；电池固定 65升=1循环，不再接受手填循环数或亩数估算。
 * v2.0：提成改为逐人提成数组（元/亩，出勤员工各自填写），提成合计 = 亩数 × 出勤员工提成之和。
 * v2.1：电池折旧固定 0.7元/亩（不再按循环算）；循环数只按 用水量÷65 显示参考。
 * 底薪按全体月薪合计÷30后保留两位（与锁定基准示例一致）；金额逐项两位后求和。
 */
public class ProfitCalc {

    public static final double PLANE_DAY = 46.58;
    public static final double BATTERY_PER_MU = 0.7; // v2.1：电池固定 0.7 元/亩
    public static final double LITERS_PER_CYCLE = 65.0;

    public static class R {
        public double revenue, cnBase, laoBase, commission, planeDep, batteryDep, fixed;
        public double travel, fuel, toll, fine, other, variable;
        public double profit, perMu, margin;
        public double cyclesUsed;
        public double commRate; // 出勤员工提成单价之和（元/亩）
        public int cnCount, laoCount;
    }

    public static double r2(double x) {
        return Math.round(x * 100.0) / 100.0;
    }

    private static double sum(double[] a) {
        double s = 0;
        if (a != null) for (double v : a) s += v;
        return s;
    }

    public static R calc(double mu, boolean byMu, double priceMu, double liters, double priceLiter,
                         double rate, double[] cnSalaries, double[] laoSalariesKip,
                         double[] commissions,
                         double planes,
                         double travel, double fuel, double toll, double fine, double other) {
        if (!byMu && liters <= 0) throw new IllegalArgumentException("按水量收费必须填写当天用水量");
        if (liters < 0) throw new IllegalArgumentException("用水量不能为负");
        if (commissions != null) {
            for (double v : commissions) {
                if (v < 0) throw new IllegalArgumentException("提成不能为负");
            }
        }
        R r = new R();
        r.cnCount = cnSalaries == null ? 0 : cnSalaries.length;
        r.laoCount = laoSalariesKip == null ? 0 : laoSalariesKip.length;
        r.revenue = r2(byMu ? mu * priceMu : liters * priceLiter);
        r.cnBase = r2(sum(cnSalaries) / 30.0);
        r.laoBase = r2((sum(laoSalariesKip) / rate) / 30.0);
        r.commRate = sum(commissions);
        r.commission = r2(mu * r.commRate);
        r.planeDep = r2(planes * PLANE_DAY);
        r.cyclesUsed = liters > 0 ? liters / LITERS_PER_CYCLE : 0;
        r.batteryDep = r2(mu * BATTERY_PER_MU);
        r.fixed = r2(r.cnBase + r.laoBase + r.commission + r.planeDep + r.batteryDep);
        r.travel = r2(travel);
        r.fuel = r2(fuel);
        r.toll = r2(toll);
        r.fine = r2(fine);
        r.other = r2(other);
        r.variable = r2(r.travel + r.fuel + r.toll + r.fine + r.other);
        r.profit = r2(r.revenue - r.fixed - r.variable);
        r.perMu = r2(r.profit / mu);
        r.margin = r2(r.profit / r.revenue * 100.0);
        return r;
    }
}
