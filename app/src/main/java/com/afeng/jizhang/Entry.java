package com.afeng.jizhang;

public class Entry {
    public long id;
    public String date;    // yyyy-MM-dd
    public int type;       // 0=支出 1=收入
    public double amount;
    public String content;
    public String photo;   // 发票照片文件名（null=无）

    public Entry(long id, String date, int type, double amount, String content, String photo) {
        this.id = id;
        this.date = date;
        this.type = type;
        this.amount = amount;
        this.content = content;
        this.photo = photo;
    }
}
