package com.afeng.jizhang;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 笔记独立数据库 notes.db（v2）
 * 表 note(id, title, updated, content, pinned, tags)
 * - content 旧版(v1)：JSON 数组 [{t:"text",v:文字},{t:"img",v:文件名}]
 * - content 新版(v2)：JSON 对象 {"v":2,"text":正文,"spans":[...],"imgs":[{n,p}]}
 * 与账本 jizhang.db 完全分开，不共用表、不互相引用。
 */
public class NoteDbHelper extends SQLiteOpenHelper {

    public static class Note {
        public long id;
        public String title;
        public String updated;
        public String content;
        public int pinned;
        public String tags;
    }

    public NoteDbHelper(Context c) {
        super(c, "notes.db", null, 2);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE note(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, updated TEXT, content TEXT, pinned INTEGER NOT NULL DEFAULT 0, tags TEXT DEFAULT '')");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE note ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE note ADD COLUMN tags TEXT DEFAULT ''");
        }
    }

    /** 列表用：置顶在前，再按更新时间倒序。 */
    public List<Note> queryAll() {
        List<Note> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,title,updated,content,pinned,tags FROM note ORDER BY pinned DESC, updated DESC, id DESC", null);
        while (c.moveToNext()) {
            Note n = new Note();
            n.id = c.getLong(0);
            n.title = c.getString(1);
            n.updated = c.getString(2);
            n.content = c.getString(3);
            n.pinned = c.getInt(4);
            n.tags = c.getString(5);
            list.add(n);
        }
        c.close();
        return list;
    }

    public Note get(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,title,updated,content,pinned,tags FROM note WHERE id=?", new String[]{String.valueOf(id)});
        Note n = null;
        if (c.moveToFirst()) {
            n = new Note();
            n.id = c.getLong(0);
            n.title = c.getString(1);
            n.updated = c.getString(2);
            n.content = c.getString(3);
            n.pinned = c.getInt(4);
            n.tags = c.getString(5);
        }
        c.close();
        return n;
    }

    public long insert(String title, String updated, String content) {
        return insert(title, updated, content, 0, "");
    }

    public long insert(String title, String updated, String content, int pinned, String tags) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("updated", updated);
        v.put("content", content);
        v.put("pinned", pinned);
        v.put("tags", tags == null ? "" : tags);
        return getWritableDatabase().insert("note", null, v);
    }

    public int update(long id, String title, String updated, String content) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("updated", updated);
        v.put("content", content);
        return getWritableDatabase().update("note", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int setPinned(long id, int pinned) {
        ContentValues v = new ContentValues();
        v.put("pinned", pinned);
        return getWritableDatabase().update("note", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int setTags(long id, String tags) {
        ContentValues v = new ContentValues();
        v.put("tags", tags == null ? "" : tags);
        return getWritableDatabase().update("note", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete("note", "id=?", new String[]{String.valueOf(id)});
    }
}
