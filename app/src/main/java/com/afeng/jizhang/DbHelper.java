package com.afeng.jizhang;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class DbHelper extends SQLiteOpenHelper {

    public DbHelper(Context c) {
        super(c, "jizhang.db", null, 4);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, type INTEGER NOT NULL, amount REAL NOT NULL, content TEXT NOT NULL, photo TEXT, cur INTEGER NOT NULL DEFAULT 0, base TEXT NOT NULL DEFAULT '')");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE entries ADD COLUMN photo TEXT");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE entries ADD COLUMN cur INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE entries ADD COLUMN base TEXT NOT NULL DEFAULT ''");
        }
    }

    public long insert(String date, int type, double amount, String content, String photo) {
        return insert(date, type, amount, content, photo, 0, "");
    }

    public long insert(String date, int type, double amount, String content, String photo, int cur) {
        return insert(date, type, amount, content, photo, cur, "");
    }

    public long insert(String date, int type, double amount, String content, String photo, int cur, String base) {
        ContentValues v = new ContentValues();
        v.put("date", date);
        v.put("type", type);
        v.put("amount", amount);
        v.put("content", content);
        v.put("photo", photo);
        v.put("cur", cur);
        v.put("base", base == null ? "" : base);
        return getWritableDatabase().insert("entries", null, v);
    }

    public int update(long id, String date, int type, double amount, String content, String photo) {
        return update(id, date, type, amount, content, photo, 0, "");
    }

    public int update(long id, String date, int type, double amount, String content, String photo, int cur) {
        return update(id, date, type, amount, content, photo, cur, "");
    }

    public int update(long id, String date, int type, double amount, String content, String photo, int cur, String base) {
        ContentValues v = new ContentValues();
        v.put("date", date);
        v.put("type", type);
        v.put("amount", amount);
        v.put("content", content);
        v.put("photo", photo);
        v.put("cur", cur);
        v.put("base", base == null ? "" : base);
        return getWritableDatabase().update("entries", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete("entries", "id=?", new String[]{String.valueOf(id)});
    }

    private static Entry read(Cursor c) {
        return new Entry(c.getLong(0), c.getString(1), c.getInt(2), c.getDouble(3), c.getString(4),
                c.getString(5), c.getInt(6), c.isNull(7) ? "" : c.getString(7));
    }

    /** v3.0：按日期查当天的每一笔（用于飞防核算变动成本自动带入），按录入先后排序。 */
    public List<Entry> queryByDate(String date) {
        List<Entry> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,date,type,amount,content,photo,cur,base FROM entries WHERE date=? ORDER BY id ASC",
                new String[]{date});
        while (c.moveToNext()) list.add(read(c));
        c.close();
        return list;
    }

    /** v3.12：按日期区间查每一笔（含首尾两天，日期格式 yyyy-MM-dd）。 */
    public List<Entry> queryByDateRange(String start, String end) {
        List<Entry> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,date,type,amount,content,photo,cur,base FROM entries WHERE date>=? AND date<=? ORDER BY date ASC, id ASC",
                new String[]{start, end});
        while (c.moveToNext()) list.add(read(c));
        c.close();
        return list;
    }

    public List<Entry> queryAll() {
        List<Entry> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,date,type,amount,content,photo,cur,base FROM entries ORDER BY date DESC, id DESC", null);
        while (c.moveToNext()) list.add(read(c));
        c.close();
        return list;
    }
}
