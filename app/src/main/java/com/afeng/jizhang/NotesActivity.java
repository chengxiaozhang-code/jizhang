package com.afeng.jizhang;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.List;

/** 笔记列表：微信收藏笔记式，点击编辑、长按删除。 */
public class NotesActivity extends AppCompatActivity {

    private NoteDbHelper db;
    private LinearLayout llNotes;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notes);
        db = new NoteDbHelper(this);
        llNotes = findViewById(R.id.ll_notes);
        findViewById(R.id.btn_new_note).setOnClickListener(v ->
                startActivity(new Intent(this, NoteEditActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        db.close();
        super.onDestroy();
    }

    private File noteDir() {
        File dir = new File(getFilesDir(), "noteimgs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void reload() {
        llNotes.removeAllViews();
        List<NoteDbHelper.Note> ns = db.queryAll();
        if (ns.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("还没有笔记。点下面「写笔记」，可以加文字、加图片；长按图片能扫一扫识别二维码。");
            tv.setTextColor(getColor(R.color.text_sub));
            tv.setTextSize(14);
            llNotes.addView(tv);
            return;
        }
        for (final NoteDbHelper.Note n : ns) {
            View v = getLayoutInflater().inflate(R.layout.item_note, llNotes, false);
            TextView t = v.findViewById(R.id.tv_note_title);
            TextView m = v.findViewById(R.id.tv_note_meta);
            TextView s = v.findViewById(R.id.tv_note_snippet);
            t.setText(n.title == null || n.title.isEmpty() ? "无标题" : n.title);
            m.setText(n.updated);
            String snippet = "";
            int imgs = 0;
            try {
                JSONArray arr = new JSONArray(n.content);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if ("img".equals(o.optString("t"))) imgs++;
                    else if (snippet.isEmpty()) snippet = o.optString("v").replace('\n', ' ');
                }
            } catch (Exception ignored) {
            }
            if (snippet.length() > 40) snippet = snippet.substring(0, 40) + "…";
            s.setText(snippet + (imgs > 0 ? "　[图×" + imgs + "]" : ""));
            v.setOnClickListener(x -> {
                Intent it = new Intent(this, NoteEditActivity.class);
                it.putExtra("id", n.id);
                startActivity(it);
            });
            v.setOnLongClickListener(x -> {
                new AlertDialog.Builder(this)
                        .setTitle("删除这条笔记？")
                        .setMessage(n.title + "\n（里面的图片会一起删除）")
                        .setPositiveButton("删除", (d, w) -> {
                            try {
                                JSONArray arr = new JSONArray(n.content);
                                for (int i = 0; i < arr.length(); i++) {
                                    JSONObject o = arr.getJSONObject(i);
                                    if ("img".equals(o.optString("t")))
                                        //noinspection ResultOfMethodCallIgnored
                                        new File(noteDir(), o.optString("v")).delete();
                                }
                            } catch (Exception ignored) {
                            }
                            db.delete(n.id);
                            reload();
                        })
                        .setNegativeButton("取消", null)
                        .show();
                return true;
            });
            llNotes.addView(v);
        }
    }
}
