package com.afeng.jizhang;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** 笔记库：content 为 JSON 数组 [{t:text,v:文字},{t:img,v:文件名}]，图文混排。 */
public class NoteDbHelper extends SQLiteOpenHelper {

    public static class Note {
        public long id;
        public String title;
        public String updated;
        public String content;
    }

    public NoteDbHelper(Context c) {
        super(c, "notes.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE note(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, updated TEXT, content TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public List<Note> queryAll() {
        List<Note> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,title,updated,content FROM note ORDER BY updated DESC, id DESC", null);
        while (c.moveToNext()) {
            Note n = new Note();
            n.id = c.getLong(0);
            n.title = c.getString(1);
            n.updated = c.getString(2);
            n.content = c.getString(3);
            list.add(n);
        }
        c.close();
        return list;
    }

    public Note get(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,title,updated,content FROM note WHERE id=?", new String[]{String.valueOf(id)});
        Note n = null;
        if (c.moveToFirst()) {
            n = new Note();
            n.id = c.getLong(0);
            n.title = c.getString(1);
            n.updated = c.getString(2);
            n.content = c.getString(3);
        }
        c.close();
        return n;
    }

    public long insert(String title, String updated, String content) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("updated", updated);
        v.put("content", content);
        return getWritableDatabase().insert("note", null, v);
    }

    public int update(long id, String title, String updated, String content) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("updated", updated);
        v.put("content", content);
        return getWritableDatabase().update("note", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete("note", "id=?", new String[]{String.valueOf(id)});
    }
}
