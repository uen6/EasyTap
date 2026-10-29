package com.example.easytap.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.easytap.R;
import com.example.easytap.data.model.Scheme;

import java.util.ArrayList;
import java.util.List;

/** 方案列表适配器。 */
public final class SchemeAdapter extends RecyclerView.Adapter<SchemeAdapter.VH> {

    public interface Listener {
        /** 点击列表项主体或「载入」：设为当前任务并进入详情页。 */
        void onOpen(Scheme s);

        void onDelete(Scheme s);
    }

    private final List<Scheme> items = new ArrayList<>();
    private final Listener listener;
    private long currentId = 0L;

    public SchemeAdapter(Listener l) {
        this.listener = l;
    }

    public void submitList(List<Scheme> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public void setCurrentId(long id) {
        this.currentId = id;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_scheme, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Scheme s = items.get(position);
        h.name.setText(s.name);
        h.subtitle.setText(h.itemView.getContext().getString(
                R.string.scheme_meta, s.repeatCount, s.events.size()));
        h.dot.setVisibility(s.id == currentId ? View.VISIBLE : View.GONE);

        h.btnLoad.setOnClickListener(v -> listener.onOpen(s));
        h.btnDelete.setOnClickListener(v -> listener.onDelete(s));
        h.itemView.setOnClickListener(v -> listener.onOpen(s));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView subtitle;
        final View dot;
        final View btnLoad;
        final View btnDelete;

        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.name);
            subtitle = itemView.findViewById(R.id.subtitle);
            dot = itemView.findViewById(R.id.dot);
            btnLoad = itemView.findViewById(R.id.btnLoad);
            btnDelete = itemView.findViewById(R.id.btnDelete);
        }
    }
}
