package com.afeng.jizhang;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

public class Entry {
    public long id;
    public String date;    // yyyy-MM-dd
    public int type;       // 0=支出 1=收入
    public double amount;
    public String content;
    public String photo;   // 发票：旧版=单文件名；v1.6=JSON数组字符串（null=无）
    public int cur;        // v3.1 币种：0=人民币(元) 1=老挝基普(老币)
    public String base;    // v3.17 基地标签，可空

    public Entry(long id, String date, int type, double amount, String content, String photo) {
        this(id, date, type, amount, content, photo, 0, "");
    }

    public Entry(long id, String date, int type, double amount, String content, String photo, int cur) {
        this(id, date, type, amount, content, photo, cur, "");
    }

    public Entry(long id, String date, int type, double amount, String content, String photo, int cur, String base) {
        this.id = id;
        this.date = date;
        this.type = type;
        this.amount = amount;
        this.content = content;
        this.photo = photo;
        this.cur = cur;
        this.base = base == null ? "" : base;
    }

    /** 兼容旧单图与新多图，返回文件名列表。 */
    public List<String> photoList() {
        List<String> out = new ArrayList<>();
        if (photo == null || photo.isEmpty()) return out;
        if (photo.startsWith("[")) {
            try {
                JSONArray a = new JSONArray(photo);
                for (int i = 0; i < a.length(); i++) {
                    String s = a.optString(i, "");
                    if (!s.isEmpty()) out.add(s);
                }
            } catch (Exception ignored) {
            }
        } else {
            out.add(photo);
        }
        return out;
    }

    /** 列表打包为存储字符串；空列表返回 null。 */
    public static String pack(List<String> names) {
        if (names == null || names.isEmpty()) return null;
        JSONArray a = new JSONArray();
        for (String s : names) a.put(s);
        return a.toString();
    }
}
