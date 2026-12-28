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
        super(c, "jizhang.db", null, 2);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, type INTEGER NOT NULL, amount REAL NOT NULL, content TEXT NOT NULL, photo TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE entries ADD COLUMN photo TEXT");
        }
    }

    public long insert(String date, int type, double amount, String content, String photo) {
        ContentValues v = new ContentValues();
        v.put("date", date);
        v.put("type", type);
        v.put("amount", amount);
        v.put("content", content);
        v.put("photo", photo);
        return getWritableDatabase().insert("entries", null, v);
    }

    public int update(long id, String date, int type, double amount, String content, String photo) {
        ContentValues v = new ContentValues();
        v.put("date", date);
        v.put("type", type);
        v.put("amount", amount);
        v.put("content", content);
        v.put("photo", photo);
        return getWritableDatabase().update("entries", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete("entries", "id=?", new String[]{String.valueOf(id)});
    }

    public List<Entry> queryAll() {
        List<Entry> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,date,type,amount,content,photo FROM entries ORDER BY date DESC, id DESC", null);
        while (c.moveToNext()) {
            list.add(new Entry(c.getLong(0), c.getString(1), c.getInt(2), c.getDouble(3), c.getString(4), c.getString(5)));
        }
        c.close();
        return list;
    }
}
