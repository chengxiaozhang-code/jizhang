package com.afeng.jizhang;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class TodoDbHelper extends SQLiteOpenHelper {

    public static class Todo {
        public long id;
        public String date;
        public String text;
        public boolean done;
    }

    public TodoDbHelper(Context c) {
        super(c, "todo.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE todo(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, text TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public long insert(String date, String text) {
        ContentValues v = new ContentValues();
        v.put("date", date);
        v.put("text", text);
        v.put("done", 0);
        return getWritableDatabase().insert("todo", null, v);
    }

    public void setDone(long id, boolean done) {
        ContentValues v = new ContentValues();
        v.put("done", done ? 1 : 0);
        getWritableDatabase().update("todo", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete("todo", "id=?", new String[]{String.valueOf(id)});
    }

    public int deleteDone(String date) {
        return getWritableDatabase().delete("todo", "date=? AND done=1", new String[]{date});
    }

    public List<Todo> queryByDate(String date) {
        List<Todo> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,date,text,done FROM todo WHERE date=? ORDER BY done ASC, id ASC",
                new String[]{date});
        while (c.moveToNext()) {
            Todo t = new Todo();
            t.id = c.getLong(0);
            t.date = c.getString(1);
            t.text = c.getString(2);
            t.done = c.getInt(3) == 1;
            list.add(t);
        }
        c.close();
        return list;
    }

    public int countUndone(String date) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM todo WHERE date=? AND done=0", new String[]{date});
        int n = 0;
        if (c.moveToFirst()) n = c.getInt(0);
        c.close();
        return n;
    }
}
