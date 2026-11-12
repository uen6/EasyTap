package com.example.easytap.ui.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.easytap.R;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 事件列表适配器：序号 + 类型描述。 */
public final class EventAdapter extends RecyclerView.Adapter<EventAdapter.VH> {

    public interface Listener {
        void onItemClick(GestureEvent event);
    }

    private final List<GestureEvent> items = new ArrayList<>();
    private final Listener listener;

    public EventAdapter(Listener l) {
        this.listener = l;
    }

    public void submitList(List<GestureEvent> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public List<GestureEvent> getItems() {
        return items;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_event, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        GestureEvent ev = items.get(position);
        h.index.setText(String.valueOf(position + 1));
        h.desc.setText(describe(h.itemView, ev));
        h.itemView.setOnClickListener(v -> listener.onItemClick(ev));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private String describe(View itemView, GestureEvent ev) {
        Context ctx = itemView.getContext();
        if (ev.type == GestureType.WAIT) {
            String sec = String.format(Locale.getDefault(), "%.1f", ev.durationMs / 1000f);
            return ctx.getString(R.string.event_desc_wait, sec);
        }
        if (ev.type == GestureType.SWIPE && ev.points.size() >= 2) {
            GesturePoint a = ev.points.get(0);
            GesturePoint b = ev.points.get(ev.points.size() - 1);
            return ctx.getString(R.string.event_desc_swipe,
                    Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y), ev.durationMs);
        }
        GesturePoint p = ev.points.isEmpty() ? new GesturePoint(0, 0, 0) : ev.points.get(0);
        return ctx.getString(R.string.event_desc_click,
                Math.round(p.x), Math.round(p.y), ev.durationMs);
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView index;
        final TextView desc;

        VH(@NonNull View itemView) {
            super(itemView);
            index = itemView.findViewById(R.id.eventIndex);
            desc = itemView.findViewById(R.id.eventDesc);
        }
    }
}
