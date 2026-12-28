package com.afeng.jizhang;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** 员工名册：逐人姓名/国籍/月底薪/是否出勤。中国底薪元、老挝底薪基普。 */
public class EmployeeDbHelper extends SQLiteOpenHelper {

    public static class Emp {
        public long id;
        public String name;
        public int country; // 0中国 1老挝
        public double salary;
        public boolean onduty;
    }

    public EmployeeDbHelper(Context c) {
        super(c, "employees.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE emp(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, country INTEGER, salary REAL, onduty INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    private Emp read(Cursor c) {
        Emp e = new Emp();
        e.id = c.getLong(0);
        e.name = c.getString(1);
        e.country = c.getInt(2);
        e.salary = c.getDouble(3);
        e.onduty = c.getInt(4) == 1;
        return e;
    }

    public List<Emp> queryAll() {
        List<Emp> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,country,salary,onduty FROM emp ORDER BY country, id", null);
        while (c.moveToNext()) list.add(read(c));
        c.close();
        return list;
    }

    public List<Emp> queryOnduty() {
        List<Emp> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,country,salary,onduty FROM emp WHERE onduty=1 ORDER BY country, id", null);
        while (c.moveToNext()) list.add(read(c));
        c.close();
        return list;
    }

    public long insert(String name, int country, double salary, boolean onduty) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("country", country);
        v.put("salary", salary);
        v.put("onduty", onduty ? 1 : 0);
        return getWritableDatabase().insert("emp", null, v);
    }

    public int update(long id, String name, int country, double salary, boolean onduty) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("country", country);
        v.put("salary", salary);
        v.put("onduty", onduty ? 1 : 0);
        return getWritableDatabase().update("emp", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int setOnduty(long id, boolean onduty) {
        ContentValues v = new ContentValues();
        v.put("onduty", onduty ? 1 : 0);
        return getWritableDatabase().update("emp", v, "id=?", new String[]{String.valueOf(id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete("emp", "id=?", new String[]{String.valueOf(id)});
    }
}
