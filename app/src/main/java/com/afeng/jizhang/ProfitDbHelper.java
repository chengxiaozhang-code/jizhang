package com.afeng.jizhang;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class ProfitDbHelper extends SQLiteOpenHelper {

    public static class PRec {
        public long id;
        public String date;
        public double mu, revenue, fixed, variable, profit;
        public String input;
        public String result;
    }

    public ProfitDbHelper(Context c) {
        super(c, "profit.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE profit(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, mu REAL NOT NULL, revenue REAL NOT NULL, fixed REAL NOT NULL, variable REAL NOT NULL, profit REAL NOT NULL, input TEXT NOT NULL, result TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public long insert(String date, double mu, double revenue, double fixed, double variable,
                       double profit, String input, String result) {
        ContentValues v = new ContentValues();
        v.put("date", date);
        v.put("mu", mu);
        v.put("revenue", revenue);
        v.put("fixed", fixed);
        v.put("variable", variable);
        v.put("profit", profit);
        v.put("input", input);
        v.put("result", result);
        return getWritableDatabase().insert("profit", null, v);
    }

    public int delete(long id) {
        return getWritableDatabase().delete("profit", "id=?", new String[]{String.valueOf(id)});
    }

    public List<PRec> queryAll() {
        List<PRec> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,date,mu,revenue,fixed,variable,profit,input,result FROM profit ORDER BY date DESC, id DESC", null);
        while (c.moveToNext()) {
            PRec r = new PRec();
            r.id = c.getLong(0);
            r.date = c.getString(1);
            r.mu = c.getDouble(2);
            r.revenue = c.getDouble(3);
            r.fixed = c.getDouble(4);
            r.variable = c.getDouble(5);
            r.profit = c.getDouble(6);
            r.input = c.getString(7);
            r.result = c.getString(8);
            list.add(r);
        }
        c.close();
        return list;
    }
}
