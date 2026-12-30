package com.afeng.jizhang;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Locale;

public class EntryAdapter extends RecyclerView.Adapter<EntryAdapter.VH> {

    public interface Listener {
        void onClick(Entry e);
        void onLongClick(Entry e);
    }

    private final List<Entry> data;
    private final Listener listener;

    public EntryAdapter(List<Entry> data, Listener l) {
        this.data = data;
        this.listener = l;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_entry, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Entry e = data.get(position);
        h.date.setText(e.date);
        h.content.setText(e.base != null && !e.base.isEmpty() ? e.content + "\n基地：" + e.base : e.content);
        List<String> ps = e.photoList();
        h.photo.setVisibility(ps.isEmpty() ? View.GONE : View.VISIBLE);
        h.photo.setText(ps.size() > 1 ? "📷 发票×" + ps.size() : "📷 发票");
        if (e.type == 1) {
            h.icon.setText("收");
            h.icon.setBackgroundResource(R.drawable.bg_icon_in);
            h.icon.setTextColor(Color.parseColor("#178A5B"));
            h.amount.setText(e.cur == 1
                    ? "+" + String.format(Locale.CHINA, "%,.0f", e.amount) + " 基普"
                    : String.format(Locale.CHINA, "+%.2f", e.amount));
            h.amount.setTextColor(Color.parseColor("#178A5B"));
        } else {
            h.icon.setText("支");
            h.icon.setBackgroundResource(R.drawable.bg_icon_out);
            h.icon.setTextColor(Color.parseColor("#D64545"));
            h.amount.setText(e.cur == 1
                    ? "-" + String.format(Locale.CHINA, "%,.0f", e.amount) + " 基普"
                    : String.format(Locale.CHINA, "-%.2f", e.amount));
            h.amount.setTextColor(Color.parseColor("#D64545"));
        }
        h.itemView.setOnClickListener(v -> listener.onClick(e));
        h.itemView.setOnLongClickListener(v -> {
            listener.onLongClick(e);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView date;
        final TextView content;
        final TextView amount;
        final TextView icon;
        final TextView photo;

        VH(View v) {
            super(v);
            date = v.findViewById(R.id.tv_date);
            content = v.findViewById(R.id.tv_content);
            amount = v.findViewById(R.id.tv_amount);
            icon = v.findViewById(R.id.tv_icon);
            photo = v.findViewById(R.id.tv_photo);
        }
    }
}
